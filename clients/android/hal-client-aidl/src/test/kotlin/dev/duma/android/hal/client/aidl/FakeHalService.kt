package dev.duma.android.hal.client.aidl

import android.os.IBinder
import android.os.RemoteException
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.contract.IHalSession
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// In-process stubs are called directly (no Parcel), so payload objects are handed over as they are. That is
// faithful enough for the ownership rules (the receiver closes what it got; the sender closes after the call),
// and parcelling itself, including streamed payloads, is covered by the contract module's tests. Robolectric can
// keep only one parcelled descriptor functional at a time, which makes a Parcel round trip here flaky.

/**
 * Robolectric's createPipe()/createReliablePipe() are backed by temp files, not real pipes: a reader that gets
 * ahead of the writer sees EOF instead of blocking. On a device the read simply blocks until the data arrives.
 * To keep tests deterministic, wait until the payload writer threads (see PayloadStreams) have finished.
 */
fun awaitStreamWriters() {
    Thread.sleep(30)
    val deadline = System.nanoTime() + 5_000_000_000L
    while (System.nanoTime() < deadline) {
        val busy = Thread.getAllStackTraces().keys.any {
            it.name.startsWith("hal-payload-writer") && it.state == Thread.State.RUNNABLE
        }
        if (!busy) return
        Thread.sleep(10)
    }
}

/** One recorded oneway call, e.g. `execute:3:printer.print`. */
class FakeHalSession(val callback: IHalCallback) : IHalSession.Stub() {
    val calls = CopyOnWriteArrayList<String>()
    val paramsSeen = CopyOnWriteArrayList<String?>()
    val ids = CopyOnWriteArrayList<Long>()

    /** Scriptable behaviour; the default answers every call at once. */
    var onExecute: (FakeHalSession, Long, String, String?) -> Unit = { s, id, method, params ->
        s.reply(id, HalResponse.success("""{"method":"$method","len":${params?.length ?: -1}}""", "prov", "src"))
    }
    var onAuthenticate: (FakeHalSession, Long, String) -> Unit = { s, id, _ ->
        s.reply(id, HalResponse.success("""{"authenticated":true,"expires_at":null}"""))
    }
    var onSubscribe: (FakeHalSession, Long, List<String>) -> Unit = { s, id, _ -> s.reply(id, HalResponse.success("{}")) }
    var onRequestToken: (FakeHalSession, Long, String?) -> Unit = { s, id, _ ->
        s.reply(id, HalResponse.success("""{"token":"tok","permissions":["*"],"expires_at":null}"""))
    }

    @Volatile var closed = false

    /** Sends [response]; the client owns (and closes) what it received. */
    fun reply(id: Long, response: HalResponse) {
        awaitStreamWriters()
        callback.onResult(id, response)
    }

    fun event(name: String, json: String, source: String? = "plug", sourceId: String? = null, buildVersionCode: Long = 0L) {
        val payload = HalPayload.of(json)
        awaitStreamWriters()
        callback.onEvent(name, payload, source, sourceId, buildVersionCode)
    }

    /** Read before the call returns: the sender closes its descriptor right after (a real Binder dups it). */
    private fun readParams(p: HalPayload?): String? {
        awaitStreamWriters()
        return p?.readUtf8()
    }

    override fun requestToken(requestId: Long, request: HalPayload?) {
        calls += "requestToken:$requestId"; ids += requestId
        onRequestToken(this, requestId, readParams(request))
    }

    override fun authenticate(requestId: Long, token: String?) {
        calls += "authenticate:$requestId:$token"; ids += requestId
        onAuthenticate(this, requestId, token!!)
    }

    override fun execute(requestId: Long, method: String?, params: HalPayload?) {
        calls += "execute:$requestId:$method"; ids += requestId
        val text = readParams(params)
        paramsSeen += text
        onExecute(this, requestId, method!!, text)
    }

    override fun subscribe(requestId: Long, events: Array<out String>?) {
        calls += "subscribe:$requestId:${events!!.joinToString(",")}"; ids += requestId
        onSubscribe(this, requestId, events.toList())
    }

    override fun unsubscribe(requestId: Long, events: Array<out String>?) {
        calls += "unsubscribe:$requestId:${events!!.joinToString(",")}"; ids += requestId
        reply(requestId, HalResponse.success("{}"))
    }

    override fun cancel(requestId: Long) {
        calls += "cancel:$requestId"
    }

    override fun close() {
        calls += "close"; closed = true
    }
}

class FakeHalService : IHalService.Stub() {
    @Volatile var version = 2
    @Volatile var openFailure: RemoteException? = null
    @Volatile var returnNullSession = false
    @Volatile var linkFailure: RemoteException? = null

    /** Runs inside openSession, i.e. while the client's handshake is in flight (to stage races). */
    @Volatile var duringOpen: () -> Unit = {}

    /** Sessions the service still holds (opened and not closed by the client). */
    val openSessions: Int get() = sessions.count { !it.closed }
    val sessions = CopyOnWriteArrayList<FakeHalSession>()
    val versionQueries = CopyOnWriteArrayList<Long>() // virtual-time stamps are filled by the test via [clock]
    val handshakes = AtomicInteger()
    @Volatile var clock: () -> Long = { 0L }
    @Volatile var deathRecipient: IBinder.DeathRecipient? = null
    var configure: (FakeHalSession) -> Unit = {}

    val last: FakeHalSession get() = sessions.last()

    override fun getProtocolVersion(): Int {
        handshakes.incrementAndGet()
        versionQueries += clock()
        return version
    }

    override fun openSession(callback: IHalCallback?): IHalSession? {
        openFailure?.let { throw it }
        if (returnNullSession) return null
        val session = FakeHalSession(callback!!).also { configure(it); sessions += it }
        duringOpen()
        return session
    }

    override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {
        linkFailure?.let { throw it }
        deathRecipient = recipient
    }

    override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean {
        if (deathRecipient === recipient) deathRecipient = null
        return true
    }
}
