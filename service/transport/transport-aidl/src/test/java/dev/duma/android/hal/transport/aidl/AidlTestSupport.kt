package dev.duma.android.hal.transport.aidl

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.contract.IHalSession
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.TransportConfig
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A reply as the client saw it, with the body already read (the service closes payloads after the call). */
data class Reply(val requestId: Long, val ok: Boolean, val body: String?, val code: String?, val provider: String?, val message: String? = null, val sourceId: String? = null)

data class EventRecord(
    val name: String,
    val data: String?,
    val source: String,
    val sourceId: String? = null,
    val buildVersionCode: Long = 0L
)

/** What Binder does to a parcelable crossing processes: write, then create a copy (descriptors are dup'd). */
fun <T : android.os.Parcelable> viaParcel(value: T, creator: android.os.Parcelable.Creator<T>): T {
    val parcel = android.os.Parcel.obtain()
    try {
        value.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        return creator.createFromParcel(parcel)
    } finally {
        parcel.recycle()
    }
}

/**
 * Robolectric's pipe shadow is file-backed: a reader that gets there before the writer thread has
 * written sees EOF (and "only one instance of a descriptor can work at a time"). Real pipes block. So
 * tests give the asynchronous writer a moment before handing a streamed payload over.
 */
fun settle(payload: HalPayload?) {
    if (payload?.isStreamed == true) Thread.sleep(300)
}

/** Records everything the service pushes into one session. */
open class FakeCallback : IHalCallback.Stub() {
    val replies = LinkedBlockingQueue<Reply>()
    val allReplies = CopyOnWriteArrayList<Reply>()
    val events = LinkedBlockingQueue<EventRecord>()
    val invalidations = LinkedBlockingQueue<String>()

    override fun onResult(requestId: Long, response: HalResponse) {
        // Read inside the call, exactly like a real client reads its own unparcelled copy.
        settle(response.result)
        val received = viaParcel(response, HalResponse.CREATOR)
        response.close() // Robolectric: only one of the original and the copy can work; the service closes it again, harmlessly
        val body = received.result?.readUtf8()
        val r = Reply(requestId, response.ok, body, response.errorCode, response.provider, response.errorMessage, response.sourceId)
        allReplies.add(r)
        replies.add(r)
    }

    override fun onEvent(name: String, data: HalPayload, source: String, sourceId: String?, buildVersionCode: Long) {
        settle(data)
        val copy = viaParcel(data, HalPayload.CREATOR)
        data.close() // see onResult
        events.add(EventRecord(name, copy.readUtf8(), source, sourceId, buildVersionCode))
    }

    override fun onSessionInvalidated(reason: String) {
        invalidations.add(reason)
    }

    fun reply(timeoutMs: Long = 5_000): Reply =
        replies.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: error("No reply within ${timeoutMs}ms")

    fun replyFor(id: Long, timeoutMs: Long = 5_000): Reply {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            allReplies.firstOrNull { it.requestId == id }?.let { return it }
            Thread.sleep(5)
        }
        error("No reply for request $id")
    }

    fun event(timeoutMs: Long = 5_000): EventRecord =
        events.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: error("No event within ${timeoutMs}ms")

    fun invalidation(timeoutMs: Long = 5_000): String =
        invalidations.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: error("No invalidation within ${timeoutMs}ms")

    fun assertNoEvent(waitMs: Long = 200) {
        val e = events.poll(waitMs, TimeUnit.MILLISECONDS)
        check(e == null) { "Unexpected event $e" }
    }

    fun assertNoInvalidation(waitMs: Long = 200) {
        val e = invalidations.poll(waitMs, TimeUnit.MILLISECONDS)
        check(e == null) { "Unexpected invalidation $e" }
    }
}

/** Handler whose behaviour each test configures; tokens map token -> expires_at (null = permanent). */
class FakeHandler : CommandHandler {
    val tokens: MutableMap<String, Long?> = java.util.Collections.synchronizedMap(HashMap<String, Long?>())
    @Volatile var validateDelayMs = 0L
    /** Runs when a validation starts (tests: proof that a handler was still available). */
    @Volatile var onValidateStart: () -> Unit = {}
    /** Runs when the token-invalidation subscription is closed, i.e. at the start of a transport stop. */
    @Volatile var onSubscriptionClose: () -> Unit = {}
    @Volatile var execute: suspend (token: String, method: String, params: String) -> CommandResult =
        { token, method, params -> CommandResult.Success("""{"token":"$token","method":"$method","len":${params.length}}""") }
    @Volatile var subscribeResult: (token: String, events: String) -> CommandResult = { _, _ -> CommandResult.Success() }
    val subscribeCalls = CopyOnWriteArrayList<Pair<String, String>>()
    val contexts = CopyOnWriteArrayList<CallerContext>()
    private val listeners = CopyOnWriteArrayList<(String, String) -> Unit>()

    val listenerCount: Int get() = listeners.size

    fun fire(token: String, reason: String) = listeners.forEach { it(token, reason) }

    override suspend fun requestToken(request: String, callerContext: CallerContext): CommandResult {
        contexts.add(callerContext)
        return CommandResult.Success("""{"token":"issued","echo":${request.length}}""")
    }

    override suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext): CommandResult {
        contexts.add(callerContext)
        return execute.invoke(token, method, params)
    }

    override suspend fun subscribe(token: String, events: String, callerContext: CallerContext): CommandResult {
        subscribeCalls.add(token to events)
        return subscribeResult(token, events)
    }

    override suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success()

    override suspend fun validateToken(token: String, callerContext: CallerContext): CommandResult {
        onValidateStart()
        if (validateDelayMs > 0) kotlinx.coroutines.delay(validateDelayMs)
        if (!tokens.containsKey(token)) return CommandResult.unauthorized("Invalid token")
        return CommandResult.Success("""{"authenticated":true,"expires_at":${tokens[token] ?: "null"}}""")
    }

    override fun addTokenInvalidationListener(listener: (token: String, reason: String) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { onSubscriptionClose(); listeners.remove(listener) }
    }

    override fun getStatus() = "{}"
    override fun describeApi() = "{}"
}

/** A started transport with controllable calling uid and clock. */
internal class Harness(
    maxPayloadBytes: Long = 32L * 1024 * 1024,
    eventQueueCapacity: Int = 256,
    controlTimeoutMs: Long = 30_000,
    maxInFlight: Int = 32,
    maxSessionsPerUid: Int = 64
) {
    @Volatile var uid = 10_001
    @Volatile var now = 1_000_000L
    val handler = FakeHandler()
    val env = AidlEnvironment(
        callingUid = { uid },
        identify = { _, u -> CallerContext("aidl", packageName = "pkg.$u", certHash = "CERT$u", callingUid = u) },
        clock = { now },
        dispatcher = Dispatchers.IO,
        maxPayloadBytes = maxPayloadBytes,
        payloadTimeoutMs = 5_000,
        controlTimeoutMs = controlTimeoutMs,
        eventQueueCapacity = eventQueueCapacity,
        maxInFlightPerSession = maxInFlight,
        maxSessionsPerUid = maxSessionsPerUid
    )
    val transport = AidlTransport(env)
    val service: IHalService = transport.binder as IHalService

    init {
        val context: Context = ApplicationProvider.getApplicationContext()
        transport.start(handler, TransportConfig(context = context))
    }

    fun open(callback: FakeCallback = FakeCallback()): Pair<AidlSession, FakeCallback> =
        (service.openSession(callback) as AidlSession) to callback

    fun authenticated(token: String, callback: FakeCallback = FakeCallback(), expiresAt: Long? = null): Pair<AidlSession, FakeCallback> {
        handler.tokens[token] = expiresAt
        val (s, cb) = open(callback)
        s.authenticate(1, token)
        check(cb.replyFor(1).ok)
        return s to cb
    }
}

fun IHalSession.subscribeAndWait(cb: FakeCallback, id: Long, vararg events: String) {
    subscribe(id, arrayOf(*events))
    check(cb.replyFor(id).ok) { "subscribe failed" }
}

/** Sends [json] as a client would: parcel it, close the sender's copy, hand over the received copy. */
fun transferred(json: String): HalPayload {
    val sent = HalPayload.of(json)
    settle(sent)
    val received = viaParcel(sent, HalPayload.CREATOR)
    sent.close()
    return received
}
