package dev.duma.android.hal.transport.aidl

import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.util.Log
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalSession
import dev.duma.android.hal.client.contract.PayloadTimeoutException
import dev.duma.android.hal.client.contract.PayloadTooLargeException
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.InvalidatedTokens
import dev.duma.android.hal.transport.core.TokenInvalidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * One AIDL client session: the server side of [IHalSession] for exactly one `openSession` call.
 *
 * ## State
 * Token (+ expiry) and subscriptions belong to the session, never to the uid, so two sessions of the
 * same app are fully independent. Identity ([caller]) is captured once at `openSession`.
 *
 * ## Threading and ordering
 * Every method is a `oneway` binder call and returns at once; nothing here blocks a binder thread and
 * there is no `runBlocking`. Work runs on a session-owned scope (`SupervisorJob + dispatcher`):
 * - `authenticate` / `subscribe` / `unsubscribe` ("control ops") go through one queue consumed by a single
 *   coroutine, so they run in call order. Each gets a sequence number on arrival (oneway calls to one
 *   binder arrive in call order).
 * - `execute` / `requestToken` run concurrently with each other, but each remembers the sequence number of
 *   the last control op that arrived before it and waits for that op to finish before it snapshots the
 *   token. So a command sent right after `authenticate` sees the token, however slow the validation is.
 * - Blocking payload reads run on a small dedicated dispatcher ([AidlEnvironment.payloadDispatcher]).
 * - Events go through a bounded per-session queue with its own consumer (see [offerEvent]).
 *
 * ## Replies
 * Every request (control ops included) lives in [requests] until it is answered. A request is answered at
 * most once: whoever replies first ([Request.claim], taken right before sending and only after the
 * response has been built) wins. A result that loses to `cancel` or to shutdown is dropped. A duplicate
 * request id is ignored (logged) so the original keeps its one reply.
 */
internal class AidlSession(
    private val ownerUid: Int,
    val caller: CallerContext,
    private val callback: IHalCallback,
    private val env: AidlEnvironment,
    private val handlerProvider: () -> CommandHandler?,
    private val invalidated: InvalidatedTokens,
    private val onClosed: (AidlSession) -> Unit
) : IHalSession.Stub() {

    private class Request(val id: Long, val control: Boolean, @Volatile var payload: HalPayload? = null) {
        private val claimed = AtomicBoolean(false)
        @Volatile var job: Job? = null
        val isClaimed: Boolean get() = claimed.get()
        fun claim(): Boolean = claimed.compareAndSet(false, true)
        fun closePayload() { payload?.close() }
    }

    // The marker outlives token refreshes for the same principal, but never a logout or A → B → A.
    // Queued items retain only the marker, not the credentials.
    private class AuthState(val token: String, val expiresAt: Long?, val generation: Any)

    private sealed interface Control {
        val request: Request
        val seq: Long
        class Authenticate(override val request: Request, override val seq: Long, val token: String) : Control
        class Subscribe(override val request: Request, override val seq: Long, val events: List<String>) : Control
        class Unsubscribe(override val request: Request, override val seq: Long, val events: List<String>) : Control
    }

    private class EventItem(
        val name: String, val json: String, val source: String, val sourceId: String?,
        val buildVersionCode: Long, val generation: Any,
    )

    private val scope = CoroutineScope(SupervisorJob() + env.dispatcher)
    private val closed = AtomicBoolean(false)

    /** Nothing is sent to the client any more (client closed / died / callback dead). */
    @Volatile private var silent = false
    private val requests = ConcurrentHashMap<Long, Request>()
    private val inFlightCommands = AtomicInteger()
    private val pendingControl = AtomicInteger()
    private val stateLock = Any()
    private val subscriptions = CopyOnWriteArraySet<String>()
    @Volatile private var auth: AuthState? = null

    private val controlSeq = AtomicLong()
    private val controlDone = MutableStateFlow(0L)
    private val controlQueue = Channel<Control>(Channel.UNLIMITED) // bounded by pendingControl
    private val droppedEvents = AtomicLong()
    private val eventQueue = Channel<EventItem>(
        capacity = env.eventQueueCapacity,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
        onUndeliveredElement = { noteDroppedEvent(it) }
    )

    /** Linked by the transport after construction; unlinked on close. */
    @Volatile var deathRecipient: android.os.IBinder.DeathRecipient? = null

    val isClosed: Boolean get() = closed.get()

    /** Requests (commands and control ops) not yet answered (tests: nothing may leak after close). */
    val pendingRequestCount: Int get() = requests.size

    val subscriptionCount: Int get() = subscriptions.size
    val currentToken: String? get() = auth?.token
    val isScopeActive: Boolean get() = scope.coroutineContext[Job]?.isActive == true

    init {
        scope.launch {
            for (op in controlQueue) {
                try {
                    processControl(op)
                } finally {
                    pendingControl.decrementAndGet()
                    controlDone.value = op.seq // in order, so monotonic
                }
            }
        }
        scope.launch { for (item in eventQueue) deliverEvent(item) }
    }

    // ---------------------------------------------------------------------------------------------
    // IHalSession (binder threads, oneway)
    // ---------------------------------------------------------------------------------------------

    override fun requestToken(requestId: Long, request: HalPayload?) {
        if (!callerIsOwner("requestToken")) { request?.close(); return }
        val req = registerCommand(requestId, request) ?: return
        val waitFor = controlSeq.get()
        launchRequest(req) {
            awaitControl(waitFor)
            val body = readPayload(req) ?: return@launchRequest
            if (body.isEmpty()) {
                return@launchRequest replyFailure(req, "bad_request", "Missing token request", CommandResult.ErrorType.BAD_REQUEST)
            }
            val handler = handlerProvider() ?: return@launchRequest replyResult(req, CommandResult.unavailable("Service not available"))
            replyResult(req, handler.requestToken(body, caller))
        }
    }

    override fun authenticate(requestId: Long, token: String?) {
        if (!callerIsOwner("authenticate")) return
        if (token.isNullOrEmpty()) return rejectControl(requestId, "bad_request", "Missing token", CommandResult.ErrorType.BAD_REQUEST)
        enqueue(requestId) { req, seq -> Control.Authenticate(req, seq, token) }
    }

    override fun execute(requestId: Long, method: String?, params: HalPayload?) {
        if (!callerIsOwner("execute")) { params?.close(); return }
        if (method.isNullOrEmpty()) {
            params?.close()
            return replyUnregistered(requestId, "bad_request", "Missing method", CommandResult.ErrorType.BAD_REQUEST)
        }
        val req = registerCommand(requestId, params) ?: return
        val waitFor = controlSeq.get()
        launchRequest(req) {
            awaitControl(waitFor)
            val token = auth?.token
                ?: return@launchRequest replyResult(req, CommandResult.unauthorized())
            val json = (readPayload(req) ?: return@launchRequest).ifEmpty { "{}" }
            val handler = handlerProvider() ?: return@launchRequest replyResult(req, CommandResult.unavailable("Service not available"))
            replyResult(req, handler.execute(token, method, json, caller))
        }
    }

    override fun subscribe(requestId: Long, events: Array<out String?>?) {
        if (!callerIsOwner("subscribe")) return
        val list = cleanEvents(events)
            ?: return rejectControl(requestId, HalProtocol.ERROR_PROTOCOL, "Missing events", CommandResult.ErrorType.BAD_REQUEST)
        enqueue(requestId) { req, seq -> Control.Subscribe(req, seq, list) }
    }

    override fun unsubscribe(requestId: Long, events: Array<out String?>?) {
        if (!callerIsOwner("unsubscribe")) return
        val list = cleanEvents(events)
            ?: return rejectControl(requestId, HalProtocol.ERROR_PROTOCOL, "Missing events", CommandResult.ErrorType.BAD_REQUEST)
        enqueue(requestId) { req, seq -> Control.Unsubscribe(req, seq, list) }
    }

    override fun cancel(requestId: Long) {
        if (!callerIsOwner("cancel")) return
        val req = requests[requestId] ?: return // finished already, or never existed
        if (req.control) return // authenticate/subscribe/unsubscribe are short and not cancellable
        // Claiming is what makes "cancelled" the one and only reply: a result produced concurrently
        // loses the claim and is dropped.
        if (!req.claim()) return
        unregister(req)
        req.closePayload()
        req.job?.cancel()
        send(requestId, HalResponse.failure(HalProtocol.ERROR_CANCELLED, "Request cancelled", CommandResult.ErrorType.INTERNAL.name))
    }

    override fun close() {
        if (!callerIsOwner("close")) return
        shutdown(reason = null)
    }

    // ---------------------------------------------------------------------------------------------
    // Registry
    // ---------------------------------------------------------------------------------------------

    private fun unregister(req: Request) {
        if (requests.remove(req.id, req) && !req.control) inFlightCommands.decrementAndGet()
    }

    /**
     * Registers an execute/requestToken. Returns null (payload closed, reply sent where one is due) for
     * a closed session, a duplicate id (ignored: the original keeps its single reply) or a full session.
     */
    private fun registerCommand(requestId: Long, payload: HalPayload?): Request? {
        if (closed.get()) {
            payload?.close()
            replyUnregistered(requestId, HalProtocol.ERROR_SESSION_CLOSED, "Session closed", CommandResult.ErrorType.UNAVAILABLE)
            return null
        }
        if (inFlightCommands.incrementAndGet() > env.maxInFlightPerSession) {
            inFlightCommands.decrementAndGet()
            if (!requests.containsKey(requestId)) {
                payload?.close()
                replyUnregistered(requestId, ERROR_BUSY, "Too many requests in flight", CommandResult.ErrorType.UNAVAILABLE)
            } else {
                payload?.close()
                Log.w(TAG, "Ignoring duplicate request id $requestId")
            }
            return null
        }
        val req = Request(requestId, control = false, payload = payload)
        if (requests.putIfAbsent(requestId, req) != null) {
            inFlightCommands.decrementAndGet()
            payload?.close()
            Log.w(TAG, "Ignoring duplicate request id $requestId")
            return null
        }
        return req
    }

    /** Answers a request that never entered the registry (rejected on arrival). */
    private fun replyUnregistered(requestId: Long, code: String, message: String, type: CommandResult.ErrorType) {
        send(requestId, HalResponse.failure(code, message, type.name))
    }

    private fun rejectControl(requestId: Long, code: String, message: String, type: CommandResult.ErrorType) {
        if (requests.containsKey(requestId)) {
            Log.w(TAG, "Ignoring duplicate request id $requestId")
            return
        }
        replyUnregistered(requestId, code, message, type)
    }

    /**
     * Runs [block] as a child of the session scope. The incoming payload is closed when the job ends in
     * any way — including "never started because the session was closed" — so the sender's writer never
     * stays blocked on an unread pipe.
     */
    private fun launchRequest(req: Request, block: suspend () -> Unit) {
        // LAZY + assign + start: a `cancel` arriving right after registration must find the job.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Request ${req.id} failed", e)
                replyFailure(req, "internal_error", e.message ?: "Request failed", CommandResult.ErrorType.INTERNAL)
            }
        }
        req.job = job
        job.invokeOnCompletion {
            req.closePayload()
            unregister(req)
        }
        job.start()
    }

    /** Waits until every control op that arrived before this request has finished. */
    private suspend fun awaitControl(seq: Long) {
        if (controlDone.value < seq) controlDone.first { it >= seq }
    }

    /**
     * Reads the request's incoming payload on the dedicated dispatcher; on failure replies and returns
     * null (caller must stop). No payload reads as "".
     */
    private suspend fun readPayload(req: Request): String? {
        val payload = req.payload ?: return ""
        return try {
            withContext(env.payloadDispatcher) { payload.readUtf8(env.maxPayloadBytes, env.payloadTimeoutMs) ?: "" }
        } catch (e: PayloadTooLargeException) {
            replyFailure(req, HalProtocol.ERROR_PAYLOAD_TOO_LARGE, e.message ?: "Payload too large", CommandResult.ErrorType.BAD_REQUEST)
            null
        } catch (e: PayloadTimeoutException) {
            replyFailure(req, "timeout", "Timed out reading the request payload", CommandResult.ErrorType.TIMEOUT)
            null
        } catch (e: IOException) {
            replyFailure(req, HalProtocol.ERROR_PROTOCOL, "Cannot read the request payload: ${e.message}", CommandResult.ErrorType.BAD_REQUEST)
            null
        } catch (e: IllegalStateException) {
            replyFailure(req, HalProtocol.ERROR_PROTOCOL, "Payload already consumed or request cancelled", CommandResult.ErrorType.BAD_REQUEST)
            null
        }
    }

    /** Builds the response first, then claims and sends: a claimed request always gets its reply. */
    private fun replyResult(req: Request, result: CommandResult) {
        if (req.isClaimed) return // cancelled or shut down meanwhile: do not build (and stream) for nobody
        val response = try {
            if (result is CommandResult.Success && utf8Exceeds(result.body, env.maxPayloadBytes)) {
                HalResponse.failure(HalProtocol.ERROR_PAYLOAD_TOO_LARGE, "Result too large", CommandResult.ErrorType.INTERNAL.name)
            } else {
                result.toHalResponse()
            }
        } catch (e: IOException) {
            // The writer pool is saturated: say so instead of crashing the binder/IO thread.
            Log.w(TAG, "Cannot stream result of request ${req.id}: ${e.message}")
            HalResponse.failure("unavailable", "Cannot stream the result right now", CommandResult.ErrorType.UNAVAILABLE.name)
        } catch (e: Exception) {
            Log.w(TAG, "Cannot build the response of request ${req.id}", e)
            HalResponse.failure("internal_error", e.message ?: "Cannot build the response", CommandResult.ErrorType.INTERNAL.name)
        }
        deliver(req, response)
    }

    private fun replyFailure(req: Request, code: String, message: String, type: CommandResult.ErrorType) =
        deliver(req, HalResponse.failure(code, message, type.name))

    private fun deliver(req: Request, response: HalResponse) {
        if (!req.claim()) {
            response.close()
            return
        }
        unregister(req)
        send(req.id, response)
    }

    /** Delivers [response] and closes it afterwards (FD rules); a dead client closes the session. */
    private fun send(requestId: Long, response: HalResponse) {
        try {
            if (silent) return
            callback.onResult(requestId, response)
        } catch (e: RemoteException) {
            Log.i(TAG, "Client gone while replying to $requestId (${e.javaClass.simpleName})")
            shutdown(reason = null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Reply to $requestId failed", e)
        } finally {
            response.close()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Ordered control operations
    // ---------------------------------------------------------------------------------------------

    private fun enqueue(requestId: Long, build: (Request, Long) -> Control) {
        if (closed.get()) return replyUnregistered(requestId, HalProtocol.ERROR_SESSION_CLOSED, "Session closed", CommandResult.ErrorType.UNAVAILABLE)
        if (pendingControl.incrementAndGet() > env.controlQueueCapacity) {
            pendingControl.decrementAndGet()
            if (requests.containsKey(requestId)) Log.w(TAG, "Ignoring duplicate request id $requestId")
            else replyUnregistered(requestId, ERROR_BUSY, "Too many pending session operations", CommandResult.ErrorType.UNAVAILABLE)
            return
        }
        val req = Request(requestId, control = true)
        if (requests.putIfAbsent(requestId, req) != null) {
            pendingControl.decrementAndGet()
            Log.w(TAG, "Ignoring duplicate request id $requestId")
            return
        }
        val op = build(req, controlSeq.incrementAndGet())
        if (controlQueue.trySend(op).isFailure) { // closed concurrently
            pendingControl.decrementAndGet()
            controlDone.value = maxOf(controlDone.value, op.seq)
            deliver(req, HalResponse.failure(HalProtocol.ERROR_SESSION_CLOSED, "Session closed", CommandResult.ErrorType.UNAVAILABLE.name))
        }
    }

    private suspend fun processControl(op: Control) {
        try {
            val handler = handlerProvider()
            if (handler == null) {
                replyResult(op.request, CommandResult.unavailable("Service not available"))
                return
            }
            val result = withTimeoutOrNull(env.controlTimeoutMs) {
                when (op) {
                    is Control.Authenticate -> authenticateNow(handler, op.token)
                    is Control.Subscribe -> subscribeNow(handler, op.events)
                    is Control.Unsubscribe -> unsubscribeNow(handler, op.events)
                }
            } ?: CommandResult.timeout("Session operation timed out")
            replyResult(op.request, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Session operation failed", e)
            replyFailure(op.request, "internal_error", e.message ?: "Operation failed", CommandResult.ErrorType.INTERNAL)
        }
    }

    private suspend fun authenticateNow(handler: CommandHandler, token: String): CommandResult {
        val result = handler.validateToken(token, caller)
        if (result !is CommandResult.Success) {
            // A rejected token also drops the previous one (and what it subscribed to) instead of
            // leaving it in use.
            synchronized(stateLock) { auth = null; subscriptions.clear() }
            return result
        }
        synchronized(stateLock) {
            // A different token is a different principal: its permissions may be narrower, so the old
            // subscriptions must not carry over.
            val samePrincipal = auth?.takeIf { it.token == token && !isExpired(it) }
            if (samePrincipal == null) subscriptions.clear()
            auth = AuthState(token, TokenInvalidation.expiresAtOf(result.body), samePrincipal?.generation ?: Any())
        }
        if (invalidated.contains(token)) {
            // Revoked between validation and now.
            synchronized(stateLock) { auth = null; subscriptions.clear() }
            return CommandResult.unauthorized("Invalid token")
        }
        return CommandResult.Success(result.body ?: """{"authenticated":true}""")
    }

    private suspend fun subscribeNow(handler: CommandHandler, events: List<String>): CommandResult {
        val token = auth?.token ?: return CommandResult.unauthorized("Not authenticated")
        // Ask first, record second: the handler is the permission gate, and delivery works from the
        // recorded set, not from the reply.
        val result = handler.subscribe(token, events.joinToString(","), caller)
        if (result is CommandResult.Success) {
            synchronized(stateLock) {
                if (auth?.token != token) return CommandResult.unauthorized("Token no longer valid")
                subscriptions.addAll(events)
            }
        }
        return result
    }

    private suspend fun unsubscribeNow(handler: CommandHandler, events: List<String>): CommandResult {
        val token = auth?.token ?: return CommandResult.unauthorized("Not authenticated")
        subscriptions.removeAll(events.toSet())
        return handler.unsubscribe(token, events.joinToString(","), caller)
    }

    // ---------------------------------------------------------------------------------------------
    // Events and invalidation (any thread)
    // ---------------------------------------------------------------------------------------------

    /**
     * Called from the event bridge thread (main). Never blocks and never touches Binder: it decides
     * eligibility from in-memory state and enqueues. Payload creation and the oneway call happen on the
     * session's consumer, so a slow or dead client cannot stall other sessions or the main thread.
     */
    fun offerEvent(name: String, json: String, source: String, sourceId: String? = null, buildVersionCode: Long = 0L) {
        if (closed.get()) return
        val state = auth ?: return
        if (isExpired(state)) { expire(state.token); return }
        if (!subscribedTo(name, source)) return
        eventQueue.trySend(EventItem(name, json, source, sourceId, buildVersionCode, state.generation)) // DROP_OLDEST: never fails while open
    }

    private fun noteDroppedEvent(item: EventItem) {
        if (closed.get()) return
        val n = droppedEvents.incrementAndGet()
        if (n == 1L || n % 100 == 0L) {
            Log.w(TAG, "Client uid=$ownerUid is not consuming events fast enough; dropped oldest ($n so far): ${item.name}")
        }
    }

    private fun subscribedTo(name: String, source: String) =
        subscriptions.any { EventBus.matchesSubscription(it, name, source) }

    private fun isExpired(state: AuthState): Boolean {
        val exp = state.expiresAt ?: return false
        return exp < env.clock()
    }

    private fun expire(token: String) = onTokenInvalidated(token, TokenInvalidation.EXPIRED)

    /** Token revoked or expired: forget it, stop events, tell the client once. */
    fun onTokenInvalidated(token: String, reason: String) {
        if (closed.get()) return
        synchronized(stateLock) {
            if (auth?.token != token) return
            auth = null
            subscriptions.clear()
        }
        notifyInvalidated(reason)
    }

    private fun notifyInvalidated(reason: String) {
        // On the scope, not inline: this may be called from the main thread or a token-revocation path.
        if (scope.coroutineContext[Job]?.isActive != true) return
        scope.launch { callbackSafely { if (!silent) callback.onSessionInvalidated(reason) } }
    }

    private suspend fun deliverEvent(item: EventItem) {
        if (auth?.generation !== item.generation || !subscribedTo(item.name, item.source)) return
        // One payload per session (a streamed payload has a single reader) and only now that the
        // recipient is certain; closed right after the call.
        var payload: HalPayload? = null
        try {
            payload = HalPayload.of(item.json)
            // A new token can re-subscribe to the same pattern while a payload is being built.
            val state = auth ?: return
            if (closed.get() || state.generation !== item.generation) return
            if (isExpired(state)) { expire(state.token); return }
            if (!subscribedTo(item.name, item.source)) return
            callback.onEvent(item.name, payload, item.source, item.sourceId, item.buildVersionCode)
        } catch (e: IOException) {
            Log.w(TAG, "Dropping event ${item.name}: cannot create payload (${e.message})")
        } catch (e: TransactionTooLargeException) {
            Log.w(TAG, "Dropping event ${item.name}: transaction too large")
        } catch (e: RemoteException) {
            Log.i(TAG, "Client gone while delivering an event (${e.javaClass.simpleName})")
            shutdown(reason = null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Event delivery failed", e)
        } finally {
            payload?.close()
        }
    }

    private inline fun callbackSafely(block: () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            shutdown(reason = null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Callback failed", e)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    /** The callback binder died. */
    fun onClientDied() {
        Log.i(TAG, "Client uid=$ownerUid died; dropping its session")
        shutdown(reason = null)
    }

    /**
     * Ends the session. [reason] non-null (service stopping): every request still waiting — commands and
     * control ops alike — is answered with exactly one `session_closed` (unless its result is already
     * being sent), then the client is told via `onSessionInvalidated(reason)`. Null (client `close()`,
     * client death, dead callback): nobody to tell; requests are cancelled without replies.
     * In both cases incoming payloads are closed.
     */
    fun shutdown(reason: String?) {
        if (!closed.compareAndSet(false, true)) return
        try {
            if (reason == null) silent = true
            val pending = requests.values.toList()
            for (req in pending) {
                val won = req.claim()
                requests.remove(req.id, req)
                req.closePayload()
                req.job?.cancel()
                if (won && reason != null) {
                    val response = HalResponse.failure(HalProtocol.ERROR_SESSION_CLOSED, "Session closed", CommandResult.ErrorType.UNAVAILABLE.name)
                    try {
                        callback.onResult(req.id, response)
                    } catch (_: Exception) {
                    } finally {
                        response.close()
                    }
                }
            }
            inFlightCommands.set(0)
            if (reason != null) {
                try {
                    callback.onSessionInvalidated(reason)
                } catch (_: Exception) {
                }
            }
            synchronized(stateLock) { auth = null; subscriptions.clear() }
            controlQueue.close()
            eventQueue.close()
            scope.cancel()
            deathRecipient?.let { recipient ->
                try {
                    callback.asBinder().unlinkToDeath(recipient, 0)
                } catch (_: Exception) {
                }
            }
        } finally {
            // A step above that throws must not leave a closed session counted against its uid.
            onClosed(this)
        }
    }

    private fun callerIsOwner(op: String): Boolean {
        val uid = env.callingUid()
        if (uid == ownerUid) return true
        Log.w(TAG, "Ignoring $op from uid $uid on a session owned by uid $ownerUid")
        return false
    }

    private fun cleanEvents(events: Array<out String?>?): List<String>? =
        events?.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }

    companion object {
        private const val TAG = "AidlSession"

        /** Reply code for a request refused because the session already has too many in flight. */
        const val ERROR_BUSY = "busy"

        /** True when [text] encodes to more than [maxBytes] of UTF-8 (the unit the client reader enforces). */
        fun utf8Exceeds(text: String?, maxBytes: Long): Boolean {
            if (text == null) return false
            if (text.length.toLong() > maxBytes) return true // at least one byte per char
            if (text.length.toLong() * 3 <= maxBytes) return false // at most three per UTF-16 unit
            return text.encodeToByteArray().size.toLong() > maxBytes
        }
    }
}
