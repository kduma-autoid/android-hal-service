package dev.duma.android.hal.client.aidl

import android.os.DeadObjectException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.util.Log
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalSession
import dev.duma.android.hal.client.contract.PayloadTimeoutException
import dev.duma.android.hal.client.core.HalErrors
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.HalTimeoutException
import dev.duma.android.hal.client.core.PayloadTooLargeException
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import dev.duma.android.hal.client.contract.PayloadTooLargeException as WirePayloadTooLarge

/**
 * Client side of one HAL session (one `IHalService.openSession`).
 *
 * ## Correlation
 * Every request gets a fresh id from an [AtomicLong]; a [CompletableDeferred] is registered in [pending]
 * *before* the oneway call is sent, so a reply can never overtake its registration. The service sends exactly
 * one `onResult` per id ([HalProtocol] error codes `cancelled`, `session_closed` included); a reply for an
 * unknown id (we cancelled, or the session is dead) is closed and dropped.
 *
 * ## Cancellation and timeouts
 * Timeouts are applied by the engine by cancelling the calling coroutine. A cancelled wait removes the pending
 * entry and sends `cancel(id)` so the service stops the work, unless the reply already arrived (then there is
 * nothing to cancel). A reply that was completed but never read is closed, so no descriptor leaks.
 *
 * ## Session death
 * [markLost] (binder death, unbind, service ended the session) fails every pending call with
 * [ServiceUnavailableException]. The outcome of such calls is **ambiguous** (the command may have run), so
 * the engine does not retry them. [close] does the same and additionally tells the service, best effort.
 *
 * ## Threading
 * Callbacks arrive on binder threads and only complete a deferred or enqueue an event (never block, never read
 * a stream). Payloads of results and events are read on [ioDispatcher]; events go through one bounded queue
 * with a single consumer, so they keep their order and a slow stream cannot stall the binder thread (the
 * oldest queued events are dropped on overflow and their descriptors closed).
 *
 * ## Error mapping (failure `HalResponse` -> exception)
 * `HalErrors.fromWire(errorCode, errorMessage, errorType)` (e.g. `unauthorized` -> HalUnauthorizedException),
 * except `session_closed`, which maps to [ServiceUnavailableException]. Local failures: `RemoteException`
 * on send -> [ServiceUnavailableException] (`TransactionTooLargeException` -> [PayloadTooLargeException]),
 * result stream too large -> [PayloadTooLargeException], result stream timeout -> [HalTimeoutException],
 * broken result stream -> [ServiceUnavailableException].
 */
internal class AidlRemoteSession(
    sessionFactory: (IHalCallback) -> IHalSession,
    private val eventSink: (HalEvent) -> Unit,
    private val onServiceEnded: (reason: String) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxPayloadBytes: Long = HalProtocol.DEFAULT_MAX_PAYLOAD_BYTES,
    private val payloadTimeoutMs: Long = HalProtocol.DEFAULT_STREAM_TIMEOUT_MS,
) : RemoteSession {

    private class EventItem(
        val name: String, val data: HalPayload, val source: String?, val sourceId: String?,
        val buildVersionCode: Long, val generation: Any,
    )

    // A streamed payload may finish reading after the session changed credentials.
    @Volatile private var eventGeneration = Any()

    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<HalResponse>>()
    private val dead = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val eventQueue = Channel<EventItem>(
        capacity = EVENT_QUEUE_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
        onUndeliveredElement = { it.data.close() },
    )

    private val _invalidations = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val invalidations: Flow<String> = _invalidations.asSharedFlow()

    private val callback = object : IHalCallback.Stub() {
        override fun onResult(requestId: Long, response: HalResponse?) {
            if (response == null) return
            val waiter = pending.remove(requestId)
            if (waiter == null || !waiter.complete(response)) response.close()
        }

        override fun onEvent(name: String?, data: HalPayload?, source: String?, sourceId: String?, buildVersionCode: Long) {
            val payload = data ?: HalPayload.EMPTY
            if (name == null || dead.get()) {
                payload.close()
                return
            }
            // DROP_OLDEST: never blocks; a closed queue (dead session) closes the payload via onUndeliveredElement.
            // A failed send (queue closed by terminate()) does not invoke onUndeliveredElement: close it here.
            if (eventQueue.trySend(EventItem(name, payload, source, sourceId, buildVersionCode, eventGeneration)).isFailure) payload.close()
        }

        override fun onSessionInvalidated(reason: String?) {
            if (reason != null) eventGeneration = Any()
            when (reason) {
                HalProtocol.INVALIDATED_SESSION_CLOSED, HalProtocol.INVALIDATED_SERVICE_STOPPING -> {
                    // The service ended this session: it is gone for good, the connection must open a new one.
                    markLost("Session ended by the service: $reason")
                    onServiceEnded(reason)
                }
                null -> Unit
                else -> _invalidations.tryEmit(reason) // token_revoked / token_expired / future token reasons
            }
        }
    }

    // Declared last: the callback must be fully initialised before the service can call it.
    private val session: IHalSession = sessionFactory(callback)

    init {
        scope.launch { for (item in eventQueue) deliver(item) }
    }

    val isDead: Boolean get() = dead.get()

    /** Requests in flight (tests: nothing may leak). */
    val pendingCount: Int get() = pending.size

    // --- RemoteSession ---

    override suspend fun requestToken(requestJson: String): String =
        bodyOf(roundTrip { id -> sendWithPayload(requestJson) { session.requestToken(id, it) } }) ?: "{}"

    override suspend fun authenticate(token: String): String {
        // The engine serializes authentication and only replays subscriptions after the reply.
        eventGeneration = Any()
        return try {
            bodyOf(roundTrip { id -> session.authenticate(id, token) }) ?: "{}"
        } finally {
            eventGeneration = Any()
        }
    }

    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        val response = roundTrip { id -> sendWithPayload(paramsJson) { session.execute(id, method, it) } }
        return try {
            val body = readBody(response)
            HalResult(body, response.provider, response.sourceId, executedLocally = false)
        } finally {
            response.close()
        }
    }

    override suspend fun subscribe(events: List<String>): String =
        bodyOf(roundTrip { id -> session.subscribe(id, events.toTypedArray()) }) ?: "{}"

    override suspend fun unsubscribe(events: List<String>) {
        bodyOf(roundTrip { id -> session.unsubscribe(id, events.toTypedArray()) })
    }

    /** Ends the session: tells the service (best effort, oneway) and fails pending calls. Idempotent. */
    override fun close() {
        if (!terminate(ServiceUnavailableException("The HAL session was closed"))) return
        try {
            session.close()
        } catch (e: Exception) {
            Log.d(TAG, "close() could not reach the service", e)
        }
    }

    /** The transport is gone (binder death, unbind) or the service ended the session; nothing is sent. */
    fun markLost(reason: String) {
        terminate(ServiceUnavailableException(reason))
    }

    // --- internals ---

    private fun terminate(cause: HalException): Boolean {
        if (!dead.compareAndSet(false, true)) return false
        // After `dead` is set no call can stay registered: roundTrip re-checks it after registering.
        for (id in pending.keys.toList()) pending.remove(id)?.completeExceptionally(cause)
        eventQueue.cancel() // closes the payloads of queued events
        scope.cancel()
        return true
    }

    /** Registers, sends and waits for the single reply of one request. The caller must close the response. */
    private suspend fun roundTrip(send: (requestId: Long) -> Unit): HalResponse {
        val id = nextId.getAndIncrement()
        val waiter = CompletableDeferred<HalResponse>()
        pending[id] = waiter
        try {
            if (dead.get()) throw ServiceUnavailableException("The HAL session is no longer connected")
            try {
                send(id)
            } catch (e: TransactionTooLargeException) {
                throw PayloadTooLargeException("Request too large for a Binder transaction", e)
            } catch (e: DeadObjectException) {
                throw ServiceUnavailableException("HAL Service died", e)
            } catch (e: RemoteException) {
                throw ServiceUnavailableException("Cannot reach HAL Service: ${e.message}", e)
            }
            return waiter.await()
        } catch (e: CancellationException) {
            // The engine's timeout (or the caller) gave up. If the reply is already in, there is nothing to cancel.
            if (pending.remove(id, waiter)) sendCancel(id)
            // Abandon atomically: after cancel() a racing onResult's complete() fails and it closes the response
            // itself; if the reply won, releaseUnread closes it. Exactly one of the two happens.
            waiter.cancel()
            releaseUnread(waiter)
            throw e
        } finally {
            pending.remove(id, waiter)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun releaseUnread(waiter: CompletableDeferred<HalResponse>) {
        if (waiter.isCompleted && !waiter.isCancelled) {
            try {
                waiter.getCompleted().close()
            } catch (_: Exception) {
            }
        }
    }

    private fun sendCancel(id: Long) {
        if (dead.get()) return
        try {
            session.cancel(id)
        } catch (e: Exception) {
            Log.d(TAG, "cancel($id) could not reach the service", e)
        }
    }

    /** Builds the outgoing payload, hands it to the oneway call and closes our copy right after (see HalPayload). */
    private inline fun sendWithPayload(json: String?, call: (HalPayload) -> Unit) {
        val payload = try {
            HalPayload.of(json, payloadTimeoutMs)
        } catch (e: IOException) {
            throw ServiceUnavailableException("Cannot prepare the request payload: ${e.message}", e)
        }
        payload.use(call)
    }

    private suspend fun bodyOf(response: HalResponse): String? =
        try {
            readBody(response)
        } finally {
            response.close()
        }

    /** Failure -> exception; success -> the JSON body, read off the binder thread with the protocol limits. */
    private suspend fun readBody(response: HalResponse): String? {
        if (!response.ok) throw failureOf(response)
        val payload = response.result ?: return null
        return withContext(ioDispatcher) {
            try {
                payload.readUtf8(maxPayloadBytes, payloadTimeoutMs)
            } catch (e: WirePayloadTooLarge) {
                throw PayloadTooLargeException(e.message ?: "Result too large", e)
            } catch (e: PayloadTimeoutException) {
                throw HalTimeoutException("Timed out reading the result stream", e)
            } catch (e: IOException) {
                throw ServiceUnavailableException("The result stream broke: ${e.message}", e)
            }
        }
    }

    private fun failureOf(response: HalResponse): HalException {
        val code = response.errorCode ?: "internal_error"
        if (code == HalProtocol.ERROR_SESSION_CLOSED) {
            return ServiceUnavailableException(response.errorMessage ?: "The HAL session was closed")
        }
        return HalErrors.fromWire(code, response.errorMessage, response.errorType)
    }

    private fun deliver(item: EventItem) {
        try {
            if (item.generation !== eventGeneration) return
            val data = try {
                item.data.readUtf8(maxPayloadBytes, payloadTimeoutMs) ?: "null"
            } catch (e: IOException) {
                Log.w(TAG, "Dropping event ${item.name}: cannot read its payload", e)
                return
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Dropping event ${item.name}: payload already consumed", e)
                return
            }
            if (!dead.get() && item.generation === eventGeneration) eventSink(
                HalEvent(item.name, data, item.source, item.sourceId, item.buildVersionCode.takeIf { it > 0 })
            )
        } finally {
            item.data.close()
        }
    }

    private companion object {
        const val TAG = "HalAidlSession"
        const val EVENT_QUEUE_CAPACITY = 256
    }
}
