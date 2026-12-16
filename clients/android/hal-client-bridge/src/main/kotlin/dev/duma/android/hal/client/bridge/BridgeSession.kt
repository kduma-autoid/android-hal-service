package dev.duma.android.hal.client.bridge

import dev.duma.android.hal.client.AuthRequirement
import dev.duma.android.hal.client.AuthTarget
import dev.duma.android.hal.client.CatalogOutcome
import dev.duma.android.hal.client.InternalHalApi
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.SubscriptionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Everything the bridge keeps for one JS client: the [BridgeClient], its in-flight requests, its desired
 * subscriptions and the ordered outbox of events.
 *
 * Threading: all asynchronous work runs on a private scope (`SupervisorJob`) so [close] cancels it in one
 * step. Events are queued on an unbounded channel by any thread and delivered by ONE consumer coroutine, so
 * the emitter sees them serially and in the order they were produced. [close] flips `closed` under the same
 * lock the consumer holds while emitting, so once it returned no event of this client can still be running.
 */
@OptIn(InternalHalApi::class)
internal class BridgeSession(
    val id: String,
    val spec: ClientSpec,
    private val client: BridgeClient,
    private val emitter: BridgeEventEmitter,
    dispatcher: CoroutineDispatcher,
) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + dispatcher)
    private val outbox = Channel<Pair<String, String>>(Channel.UNLIMITED)
    private val emitLock = Any()

    @Volatile
    private var closed = false
    private val closeFlag = AtomicBoolean(false)

    /** Guards [token], [lastAuth], [subs], [lastSubState], [authJob], [recent], [tokenGen]. */
    private val lock = Any()

    /** The token JS pushed (null when none, rejected or invalidated). Never logged. */
    @Volatile
    private var token: String? = null
    private var lastAuth: String? = null
    private var authJob: Job? = null

    /**
     * Counts [setToken] calls. [adoptedGen] catches up with it once the client's engine has taken that call's token
     * (the verdict of its `authenticate`, whatever it is) or the call was a clear. Until then the engine may still
     * lack the token JS pushed: [setToken] hands it over asynchronously.
     */
    private var tokenGen = 0
    private val adoptedGen = MutableStateFlow(0)

    /** Calls currently waiting in [execute] for the engine to adopt the token just pushed (observable for tests). */
    internal val adoptionWaits = java.util.concurrent.atomic.AtomicInteger()

    @Volatile
    private var permanentlyDisconnected = false
    @Volatile
    private var manualDisconnect = false
    private var lastConn: String

    private class Sub(var refs: Int = 0, var job: Job? = null)

    private val subs = LinkedHashMap<String, Sub>()
    private val lastSubState = HashMap<String, String>()

    /** Identity window of the last delivered events: overlapping patterns see the same instance once. */
    private val recent = ArrayDeque<HalEvent>()
    private val pending = ConcurrentHashMap<String, Deferred<CatalogOutcome>>()
    private val requestLock = Any()

    /** Cancelled request ids that had no registered call yet (insertion-ordered, bounded). */
    private val tombstones = LinkedHashSet<String>()

    init {
        lastConn = connectionName(client.connectionState.value)
        scope.launch {
            for ((name, json) in outbox) {
                synchronized(emitLock) {
                    if (!closed) {
                        try {
                            emitter.emit(name, json)
                        } catch (_: Throwable) {
                            // A faulty listener must not stop the stream for the others.
                        }
                    }
                }
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { client.connectionState.collect(::onConnection) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { client.authState.collect(::onAuthState) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { client.subscriptionStates.collect { publishSubscriptionStates(it) } }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { client.sessionInvalidations.collect(::onInvalidated) }
    }

    // ------------------------------------------------------------------ lifecycle

    /** Idempotent. After it returned no event of this client is emitted and all in-flight calls are cancelled. */
    fun close() {
        if (!closeFlag.compareAndSet(false, true)) return
        synchronized(emitLock) { closed = true }
        outbox.close()
        job.cancel()
        try {
            client.close()
        } catch (_: Throwable) {
        }
    }

    val isClosed: Boolean get() = closed

    // ------------------------------------------------------------------ events out

    private fun emit(name: String, json: String) {
        if (closed) return
        outbox.trySend(name to json)
    }

    private fun envelope() = JsonObjectText().string("clientId", id)

    private fun onConnection(state: ConnectionState) {
        if (state == ConnectionState.DISPOSED) return
        val name = connectionName(state)
        val reason: String?
        val error: String?
        when (state) {
            ConnectionState.UNAVAILABLE -> {
                reason = "unavailable"
                error = "HAL Service is not available"
            }
            ConnectionState.DISCONNECTED -> {
                reason = if (manualDisconnect) "manual" else "error"
                error = null
            }
            else -> {
                reason = null
                error = null
                manualDisconnect = false
            }
        }
        synchronized(lock) {
            if (name == lastConn) return
            lastConn = name
        }
        emit(
            BridgeContract.CONNECTION_STATE,
            envelope().string("state", name).string("reason", reason).string("error", error).build(),
        )
        if (state == ConnectionState.CONNECTED) restartCollectors()
    }

    private fun emitAuth(state: String, token: String?) {
        synchronized(lock) {
            val key = "$state|${token.orEmpty()}"
            if (key == lastAuth) return
            lastAuth = key
        }
        emit(BridgeContract.AUTH_STATE, envelope().string("state", state).string("token", token).build())
    }

    private fun onAuthState(state: AuthState) {
        when (state) {
            AuthState.AUTHENTICATED -> {
                // While an authenticate() of ours is running the verdict comes from it, not from stale flow state.
                val running = synchronized(lock) { authJob?.isActive == true }
                if (!running) token?.let { emitAuth("authenticated", it) }
            }
            // While our own authenticate() runs, its verdict decides; an EXPIRED left over from the previous
            // token must not condemn the token being pushed now.
            AuthState.EXPIRED, AuthState.DENIED -> {
                val running = synchronized(lock) { authJob?.isActive == true }
                if (!running) token?.let { onRejected(it) }
            }
            AuthState.UNAUTHENTICATED -> if (synchronized(lock) { lastAuth != null }) emitAuth("unauthenticated", null)
            AuthState.AUTHENTICATING, AuthState.REFRESHING -> Unit
        }
    }

    /** The service refused [rejected]: tell JS (which decides about renewal) and forget the token natively. */
    private fun onRejected(rejected: String) {
        synchronized(lock) {
            if (token != rejected) return
            token = null
            // Same critical section as the null above: a setToken(new) either ran before (then token != rejected and
            // we returned) or runs after the engine forgot the old token, so the clear can never wipe the new one.
            clearEngineToken()
        }
        emitAuth("rejected", rejected)
    }

    /** Callers hold [lock]: it orders the engine's clear against [setToken]'s hand-over of a newer token. */
    private fun clearEngineToken() {
        try {
            client.clearToken()
        } catch (_: Throwable) {
        }
    }

    private fun onInvalidated(reason: String) {
        synchronized(lock) {
            token = null
            lastAuth = null
            clearEngineToken() // before JS can hear about it and push a new token, see onRejected
        }
        emit(BridgeContract.SESSION_INVALIDATED, envelope().string("reason", reason).build())
    }

    private fun publishSubscriptionStates(states: Map<String, SubscriptionState>) {
        val out = ArrayList<Pair<String, String>>()
        synchronized(lock) {
            for ((pattern, st) in states) {
                if (pattern !in subs) continue
                val remote = remoteName(st.remoteLeg) ?: continue
                if (lastSubState[pattern] == remote) continue
                lastSubState[pattern] = remote
                out += pattern to remote
            }
        }
        for ((pattern, remote) in out) emitSubscriptionState(pattern, remote, null)
    }

    private fun emitSubscriptionState(pattern: String, remote: String, error: String?) {
        emit(
            BridgeContract.SUBSCRIPTION_STATE,
            envelope().string("pattern", pattern).string("remote", remote).string("error", error).build(),
        )
    }

    private fun onHalEvent(ev: HalEvent) {
        synchronized(lock) {
            if (recent.any { it === ev }) return
            recent.addLast(ev)
            if (recent.size > RECENT_EVENTS) recent.removeFirst()
        }
        emit(
            BridgeContract.EVENT,
            envelope().string("event", ev.name).raw("data", ev.data).string("source", ev.source).build(),
        )
    }

    // ------------------------------------------------------------------ calls

    /** Runs [block] on the session scope; a [close] or [cancelTracked] while waiting rejects with `cancelled`. */
    suspend fun <T> tracked(block: suspend () -> T): T {
        val d = scope.async { block() }
        return awaitTracked(d)
    }

    private suspend fun <T> awaitTracked(d: Deferred<T>): T = try {
        d.await()
    } catch (e: CancellationException) {
        if (currentCoroutineContext().isActive) throw BridgeErrors.cancelled() else throw e
    }

    fun connectionStateName(): String = connectionName(client.connectionState.value)

    suspend fun connect() {
        permanentlyDisconnected = false
        manualDisconnect = false
        restartCollectors()
        tracked { client.connect() }
    }

    fun disconnect(permanent: Boolean) {
        manualDisconnect = true
        if (permanent) {
            permanentlyDisconnected = true
            // Collectors would rebind the service; the desired subscriptions stay and resume on connect().
            synchronized(lock) {
                subs.values.forEach {
                    it.job?.cancel()
                    it.job = null // a cancelled job stays "active" while unwinding; connect() must relaunch
                }
            }
        }
        client.disconnect()
    }

    suspend fun requireRemoteAllowed(name: String, target: AuthTarget) {
        if (permanentlyDisconnected && client.authRequirement(name, target) != AuthRequirement.NONE) {
            throw BridgeException(BridgeErrors.NOT_CONNECTED, "Disconnected permanently; call connect() first")
        }
    }

    fun requiresRemote(): Boolean = permanentlyDisconnected

    fun setToken(newToken: String?) {
        val gen = synchronized(lock) {
            authJob?.cancel()
            if (newToken != null) lastAuth = null
            token = newToken
            (++tokenGen).also { if (newToken == null) adoptedGen.value = it }
        }
        if (newToken == null) {
            client.clearToken()
            emitAuth("unauthenticated", null)
            return
        }
        // Adopting validates the token on the session (binding the service on demand), which can take as long as
        // the link needs; JS must not wait for it, the verdict arrives as halAuthState.
        val j = scope.launch(start = CoroutineStart.LAZY) { authenticate(newToken, gen) }
        synchronized(lock) { authJob = j }
        j.start()
        restartCollectors()
    }

    private suspend fun authenticate(t: String, gen: Int) {
        try {
            client.authenticate(t)
            markAdopted(gen) // before the verdict is announced: whoever sees it may rely on the engine holding the token
            if (token == t) emitAuth("authenticated", t)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HalUnauthorizedException) {
            markAdopted(gen)
            onRejected(t)
        } catch (_: Throwable) {
            // Service unreachable: the token is kept and validated with the next session.
        } finally {
            markAdopted(gen)
        }
    }

    /** The engine has taken the token of push [gen]; a no-op when a newer push owns the counter by now. */
    private fun markAdopted(gen: Int) {
        synchronized(lock) { if (gen == tokenGen) adoptedGen.value = gen }
    }

    /**
     * The requestId is registered before anything can suspend (and [cancel] consults the same registry under
     * [requestLock]), so a cancel arriving first or concurrently is never lost: an unknown id is remembered in
     * a bounded tombstone set and the later execute is rejected with `cancelled` without running.
     */
    suspend fun execute(requestId: String, method: String, paramsJson: String?): String {
        // system.describe / system.status with a local runtime come from the shared catalog: they degrade to the
        // local view instead of failing, and after a permanent disconnect they must not bind HAL again.
        val catalog = method in BridgeContract.CATALOG_METHODS && client.hasLocalRuntime
        // Read on the calling thread, like requireRemoteAllowed: the coroutine runs on the session scope's dispatcher.
        val queryRemote = !permanentlyDisconnected
        // The token this call is made with: a rejection only concerns it, not a token pushed meanwhile, and only if
        // the engine already held it when the call began ([setToken] hands it over asynchronously).
        val (usedToken, usedGen, alreadyAdopted) = synchronized(lock) { Triple(token, tokenGen, adoptedGen.value >= tokenGen) }
        // Whether the engine is known to have held [usedToken] for this call (written by the call before it returns).
        var presented = alreadyAdopted
        val d = scope.async(start = CoroutineStart.LAZY) {
            if (usedToken != null && !alreadyAdopted) {
                // A just-pushed token: let the engine take it first, else the call would fail with "No token" and
                // be taken for a refusal. Bounded; the wait is part of the call, so cancel/close end it.
                adoptionWaits.incrementAndGet()
                try {
                    presented = withTimeoutOrNull(spec.commandTimeoutMs ?: DEFAULT_ADOPTION_WAIT_MS) {
                        adoptedGen.first { it >= usedGen }
                    } != null
                } finally {
                    adoptionWaits.decrementAndGet()
                }
            }
            if (catalog) client.catalog(method, paramsJson, queryRemote = queryRemote) else CatalogOutcome(client.execute(method, paramsJson), null)
        }
        synchronized(requestLock) {
            if (tombstones.remove(requestId)) {
                d.cancel()
                throw BridgeErrors.cancelled()
            }
            if (pending.putIfAbsent(requestId, d) != null) {
                d.cancel()
                throw BridgeErrors.invalid("requestId '$requestId' is already in flight")
            }
        }
        try {
            if (!catalog) requireRemoteAllowed(method, AuthTarget.METHOD)
            d.start()
            val outcome = try {
                awaitTracked(d)
            } catch (e: HalUnauthorizedException) {
                if (presented) usedToken?.let { onRejected(it) }
                throw e
            }
            val result = outcome.result
            // The catalog swallows an unauthorized HAL (offline body); JS still has to learn its token is bad.
            if (presented && outcome.remoteFailure is HalUnauthorizedException) usedToken?.let { onRejected(it) }
            return JsonObjectText()
                .raw("result", result.body)
                .string("provider", result.provider)
                .string("sourceId", result.sourceId)
                .bool("local", result.executedLocally)
                .build()
        } finally {
            synchronized(requestLock) { pending.remove(requestId, d) }
            d.cancel()
        }
    }

    fun cancel(requestId: String) {
        synchronized(requestLock) {
            val d = pending[requestId]
            if (d != null) {
                d.cancel()
            } else {
                tombstones.add(requestId)
                if (tombstones.size > MAX_TOMBSTONES) tombstones.remove(tombstones.first())
            }
        }
    }

    fun authRequirement(name: String, target: AuthTarget): String = when (client.authRequirement(name, target)) {
        AuthRequirement.NONE -> "none"
        AuthRequirement.PARTIAL -> "partial"
        AuthRequirement.REQUIRED -> "required"
    }

    // ------------------------------------------------------------------ subscriptions

    fun subscribe(patterns: List<String>) {
        val started = ArrayList<String>()
        synchronized(lock) {
            for (p in patterns) {
                val sub = subs.getOrPut(p) { Sub() }
                sub.refs++
                if (sub.refs == 1) started += p
            }
        }
        if (!permanentlyDisconnected) started.forEach(::launchCollector)
        publishSubscriptionStates(client.subscriptionStates.value)
    }

    fun unsubscribe(patterns: List<String>) {
        val stopped = ArrayList<Job>()
        synchronized(lock) {
            for (p in patterns) {
                val sub = subs[p] ?: continue
                if (--sub.refs <= 0) {
                    subs.remove(p)
                    lastSubState.remove(p)
                    sub.job?.let { stopped += it }
                    sub.job = null
                }
            }
        }
        stopped.forEach { it.cancel() }
    }

    /**
     * Starts the collector of [pattern] unless a live one exists. The coroutine starts UNDISPATCHED, so it has
     * attached to the (hot, replay-free) event hub by the time this returns: an event published after
     * `subscribe` returned cannot be missed. A placeholder job reserves the slot first so a concurrent
     * subscribe()/restart does not launch a second collector.
     */
    private fun launchCollector(pattern: String) {
        val reservation = Job()
        val reserved = synchronized(lock) {
            val sub = subs[pattern]
            if (sub != null && sub.job?.isActive != true) {
                sub.job = reservation
                true
            } else {
                false
            }
        }
        if (!reserved) return
        val j = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            while (true) {
                // What the engine was told when this attempt began: a verdict about [startedWith] means something
                // only if the engine already held it ([adopted]).
                val (startedWith, startedGen, adopted) = synchronized(lock) {
                    Triple(token, tokenGen, adoptedGen.value >= tokenGen)
                }
                try {
                    client.events(pattern).collect(::onHalEvent)
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val failure = BridgeErrors.map(e)
                    if (failure.code == "unauthorized" && !adopted) {
                        // The attempt reached the engine before it had taken the token JS had just pushed (setToken
                        // hands it over asynchronously), so the engine had no token to offer, not a rejected one.
                        // Wait until the push has been handled and attach again; judging [startedWith] now would
                        // reject a token that was never presented and leave the subscription dead.
                        adoptedGen.first { it >= startedGen }
                        continue
                    }
                    onCollectorFailed(pattern, failure, startedWith)
                    return@launch
                }
            }
        }
        val kept = synchronized(lock) {
            val sub = subs[pattern]
            if (sub != null && sub.job === reservation) {
                sub.job = j
                true
            } else {
                false // unsubscribed or disconnected meanwhile
            }
        }
        reservation.cancel()
        if (!kept) j.cancel()
    }

    /**
     * The engine ends an event flow when no leg can ever deliver (refused, unauthorized, unreachable). The
     * subscription stays desired; the collector is relaunched when a token is pushed or the link comes up.
     */
    private fun onCollectorFailed(pattern: String, e: BridgeException, usedToken: String?) {
        val remote = when (e.code) {
            "unauthorized" -> {
                usedToken?.let { onRejected(it) }
                "pending"
            }
            "forbidden", "user_denied" -> "denied"
            else -> "unavailable"
        }
        synchronized(lock) {
            if (pattern !in subs) return
            lastSubState[pattern] = remote
        }
        emitSubscriptionState(pattern, remote, e.message)
    }

    private fun restartCollectors() {
        if (permanentlyDisconnected || closed) return
        val dead = synchronized(lock) { subs.filterValues { it.job?.isActive != true }.keys.toList() }
        dead.forEach(::launchCollector)
    }

    private companion object {
        const val RECENT_EVENTS = 64
        const val MAX_TOMBSTONES = 256

        /** How long a call waits for the engine to adopt a just-pushed token when the client has no command timeout. */
        const val DEFAULT_ADOPTION_WAIT_MS = 30_000L

        fun connectionName(s: ConnectionState) = when (s) {
            ConnectionState.CONNECTING -> "connecting"
            ConnectionState.CONNECTED -> "connected"
            ConnectionState.RECONNECTING -> "reconnecting"
            ConnectionState.UNAVAILABLE -> "unavailable"
            ConnectionState.DISCONNECTED, ConnectionState.DISPOSED -> "disconnected"
        }

        fun remoteName(leg: SubscriptionState.RemoteLeg?) = when (leg) {
            null -> null
            SubscriptionState.RemoteLeg.PENDING -> "pending"
            SubscriptionState.RemoteLeg.ACTIVE -> "active"
            SubscriptionState.RemoteLeg.DENIED -> "denied"
            SubscriptionState.RemoteLeg.UNAVAILABLE -> "unavailable"
        }
    }
}
