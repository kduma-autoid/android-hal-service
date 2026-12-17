package dev.duma.android.hal.client.core

import dev.duma.android.hal.routing.EventPatterns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The single engine behind both the Kotlin and the Java client API.
 *
 * Threading: every public member is thread-safe. Long-running background work (session restoration,
 * subscription reconciliation, renewals) runs in a child of [scope]; [close] cancels that child only.
 *
 * Session life cycle: [RemoteConnection.sessions] emits a new [RemoteSession] after every (re)connect and
 * the engine then runs the restore sequence *auth -> catalog -> subscriptions -> ready*. Until it has
 * finished, [connectionState] is not CONNECTED and operations needing the service wait for it, so a
 * command can never overtake the re-authentication of its own session.
 */
class HalEngine(
    val config: HalClientConfig,
    private val remote: RemoteConnection?,
    private val localRuntime: LocalPluginRuntime?,
    private val router: CommandRouter,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val engineScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private val lock = Any()
    /** Serializes compute-then-set of the published state flows so a stale snapshot can't overwrite a newer one. */
    private val publishLock = Any()
    private val disposed = AtomicBoolean(false)
    private val disposedSignal = CompletableDeferred<Unit>()

    private val _connection = MutableStateFlow(ConnectionState.DISCONNECTED)

    /** CONNECTED only once the new session is authenticated, the catalog is loaded and subscriptions are replayed. */
    val connectionState: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _remoteCatalog = MutableStateFlow<String?>(null)

    /** Last `system.describe` body of HAL Service; null while offline or unauthorized. */
    val remoteCatalogJson: StateFlow<String?> = _remoteCatalog.asStateFlow()

    private val _subscriptionStates = MutableStateFlow<Map<String, SubscriptionState>>(emptyMap())

    /** Availability of every active event pattern (partial availability, permission denials). */
    val subscriptionStates: StateFlow<Map<String, SubscriptionState>> = _subscriptionStates.asStateFlow()

    private val _providerChanges = MutableSharedFlow<ProviderChange>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits whenever routing inputs change (catalogs, connection, auth); pinned handles should be re-created. */
    val providerChanges: Flow<ProviderChange> = _providerChanges.asSharedFlow()

    private val _invalidations = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The reason (`token_revoked`, `token_expired`) of every invalidation of the current session; hot, no replay. */
    val sessionInvalidations: Flow<String> = _invalidations.asSharedFlow()

    private val catalogLock = Any()
    private val current = MutableStateFlow<SessionCtx?>(null)
    @Volatile private var everReady = false
    @Volatile private var userDisconnected = false
    private var connecting: Deferred<RemoteSession>? = null

    private val auth = AuthController(
        config = config,
        scope = engineScope,
        clock = clock,
        hasRemote = remote != null,
        requester = ::requestTokenOnSession,
        timerMayRenew = { current.value?.ready == true },
        onTokenChanged = ::onTokenChanged,
    )

    val authState: StateFlow<AuthState> get() = auth.state

    /** The token in use, if any. */
    val token: TokenInfo? get() = auth.token

    // --- events ---

    private sealed interface Incoming {
        /**
         * [localDuplicate]: a remote event the router judged already delivered through the local leg. It is kept
         * for a subscription that has no local leg ([deliverable]).
         */
        class Ev(
            val event: HalEvent,
            val remote: Boolean,
            val localDuplicate: Boolean = false,
            val epoch: Any? = null,
        ) : Incoming
        object Closed : Incoming
    }

    private class SubEntry(val pattern: String) {
        var refs = 0 // guarded by HalEngine.lock
        @Volatile var legs = EventLegs(local = false, remote = false)
        @Volatile var denied = false
        @Volatile var outcome = CompletableDeferred<Unit>()
    }

    private val hub = MutableSharedFlow<Incoming>(extraBufferCapacity = 1024, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val entries = ConcurrentHashMap<String, SubEntry>()
    private val reconcileKick = Channel<Unit>(Channel.CONFLATED)
    private val catalogKick = Channel<Unit>(Channel.CONFLATED)
    private val reconcileMutex = Mutex()
    private val wantConnect = AtomicBoolean(false)

    // ---------------------------------------------------------------- public API

    /** Connects (when a remote connection exists) and returns once the session is restored and ready. */
    suspend fun connect() = guarded {
        if (remote == null) return@guarded
        ensureReadyCtx()
    }

    /** Stops auto-reconnect until the next [connect] (or the next operation that needs the service). */
    fun disconnect() {
        checkDisposed()
        userDisconnected = true
        remote?.disconnect()
    }

    /**
     * Explicit token request; shows the consent dialog unless a service key is configured.
     *
     * [requestedPermissions] replaces `config.requestedPermissions` for this request (null = the configured
     * list). Automatic renewals later reuse the list of the last *successful* explicit request; adopting or
     * clearing a token resets that to the configured list.
     */
    suspend fun requestToken(requestedPermissions: List<String>? = null): TokenInfo = guarded {
        checkRemote()
        val t = auth.requestToken(requestedPermissions)
        // Hand the new token to the session right away so errors surface here and not at the next command.
        runCatchingHal { authedSession(ensureReadyCtx(), renew = false) }
        t
    }

    /** Adopts an existing token and validates it on the session. */
    suspend fun authenticate(token: String) = guarded {
        auth.adopt(token)
        if (remote == null) {
            auth.confirm(null)
            return@guarded
        }
        try {
            authedSession(ensureReadyCtx(), renew = true)
        } catch (e: HalUnauthorizedException) {
            throw e
        } catch (e: HalException) {
            // Could not reach the service: keep the token, it is validated on the next session.
            auth.confirm(null)
            throw e
        }
    }

    /** Forgets the token (store included) and drops the session's authorization. */
    fun clearToken() {
        checkDisposed()
        auth.clear()
    }

    suspend fun execute(method: String, paramsJson: String?): HalResult = guarded {
        when (val route = router.route(method, routingState())) {
            is Route.Local -> {
                if (route.connectRemote) connectInBackground()
                executeLocalOrYield(method, paramsJson, route.providerId)
            }
            Route.Remote -> executeRemote(method, paramsJson, reroute = true)
        }
    }

    suspend fun getStatus(): HalResult = guarded { executeRemote("system.status", null) }

    suspend fun getDescribe(withSuper: Boolean = false, withExperimental: Boolean = false, summary: Boolean = false): HalResult = guarded {
        val params = buildJsonObject {
            if (summary) put("mode", "summary")
            put("withSuper", withSuper)
            put("withExperimental", withExperimental)
        }.toString()
        executeRemote("system.describe", params)
    }

    /**
     * Cold flow of events matching [pattern] (`name`, `prefix.*`, `*`, optionally `@source`). Collecting
     * subscribes, the last cancelled collector unsubscribes. Fails only when no leg can ever deliver
     * (HAL refused it and there is no local leg, HAL unreachable/unauthorized and no local leg). Completes
     * when the engine is closed.
     */
    fun events(pattern: String): Flow<HalEvent> = flow {
        checkDisposed()
        var acquired = false
        try {
            emitAll(
                hub.onSubscription {
                    acquire(pattern)
                    acquired = true
                }
                    .takeWhile { it !is Incoming.Closed }
                    .filterIsInstance<Incoming.Ev>()
                    .filter { deliverable(pattern, it) }
                    .map { it.event },
            )
        } finally {
            if (acquired) release(pattern)
        }
    }

    /** Idempotent dispose: cancels everything, closes the session, removes listeners. */
    fun close() {
        if (!disposed.compareAndSet(false, true)) return
        _connection.value = ConnectionState.DISPOSED
        val ex = HalDisposedException()
        entries.values.forEach { it.outcome.completeExceptionally(ex) }
        hub.tryEmit(Incoming.Closed)
        disposedSignal.complete(Unit)
        current.value?.let { runCatching { it.session.close() } }
        synchronized(catalogLock) {
            current.value = null
            setCatalog(null)
        }
        auth.dispose()
        runCatching { remote?.dispose() }
        updateInterest(forceEmpty = true)
        runCatching { localAttachment?.close() }
        engineScope.cancel()
    }

    // ---------------------------------------------------------------- execution

    private suspend fun executeLocal(method: String, params: String?, providerId: String?): HalResult {
        val runtime = localRuntime ?: throw ServiceUnavailableException("No local plugin runtime is installed for '$method'")
        val r = try {
            timed(config.commandTimeoutMs, "Command '$method'") { runtime.execute(method, params, providerId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HalException) {
            throw e
        } catch (e: Exception) {
            // Same error surface as a remote failure: callers handle HalException codes only.
            throw CommandFailedException("internal_error", e.message ?: e.javaClass.simpleName, null, e)
        }
        return r.copy(executedLocally = true)
    }

    /**
     * [executeLocal], with one more decision when the own copy let go of the device after the router chose it
     * ([HalErrors.OWNERSHIP_RELEASED]: HAL runs another copy, and the ownership coordinator or HAL's hand-over
     * released this one in the moment between the routing decision, made on a catalog that had not caught up yet,
     * and the start of the call). Nothing ran, so the call is routed again on the current state and goes to HAL
     * when the router now says so. When it still says local (the catalog is no fresher) the failure is the
     * answer, as it would be without this step.
     */
    private suspend fun executeLocalOrYield(method: String, params: String?, providerId: String?): HalResult {
        try {
            return executeLocal(method, params, providerId)
        } catch (e: CommandFailedException) {
            if (e.code != HalErrors.OWNERSHIP_RELEASED || remote == null) throw e
            if (router.route(method, routingState()) !is Route.Remote) throw e
            return executeRemote(method, params)
        }
    }

    /** Starts HAL in the background for a local decision; failures only show in the connection state. */
    private fun connectInBackground() {
        if (remote == null || current.value != null) return
        engineScope.launch {
            try {
                ensureSessionCtx()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun executeRemote(method: String, params: String?, reroute: Boolean = false): HalResult {
        checkRemote()
        var attempt = 0
        while (true) {
            // Needs session + restored auth only; catalog refresh (briefly) and subscription replay do not hold commands.
            val ctx = ensureAuthReadyCtx()
            if (reroute && attempt == 0) {
                // The catalog may now show that HAL's active implementation is this app's own copy.
                val fresh = routingState().copy(connection = ConnectionState.CONNECTED)
                val again = router.route(method, fresh)
                if (again is Route.Local) return executeLocal(method, params, again.providerId)
            }
            val tok = authedSession(ctx, renew = true)!!
            val epoch = ctx.epoch
            releaseLocalCopies(method)
            if (ctx.epoch != epoch || !isCurrent(ctx) || auth.token?.token != tok.token) continue
            try {
                val r = timed(config.commandTimeoutMs, "Command '$method'") { ctx.session.execute(method, params) }
                auth.noteTokenAccepted(tok.token)
                return r.copy(executedLocally = false)
            } catch (e: HalUnauthorizedException) {
                // The service rejected the token before executing anything: the one retriable case.
                // Timeouts, disconnects and every other failure are ambiguous and never retried.
                forgetAuthorization(ctx, epoch)
                if (attempt++ == 0 && auth.handleUnauthorized(tok.token)) continue
                throw e
            }
        }
    }

    /**
     * Gate before a remote command: this app's own copy of the plugin that is about to run in HAL gives up the
     * device first (awaited, under the command timeout), so no remote command starts while the local copy still
     * holds it. A failed handover aborts dispatch. A live HAL lease on the same instance needs no release.
     */
    private suspend fun releaseLocalCopies(method: String) {
        val runtime = localRuntime ?: return
        val ids = router.localOwnersToRelease(method, routingState().copy(connection = ConnectionState.CONNECTED))
        for (id in ids) {
            try {
                timed(config.commandTimeoutMs, "Release of local '$id'") { runtime.releaseOwnershipUnlessRemoteLeased(id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HalException) {
                throw e
            } catch (e: Exception) {
                throw CommandFailedException("ownership_release_failed", "Could not release the local copy of '$id': ${e.message}", null, e)
            }
        }
    }

    private fun checkRemote() {
        checkDisposed()
        if (remote == null) throw ServiceUnavailableException("HAL Service access is not configured")
    }

    /** Runs [block] with our own deadline. A deadline of an outer caller (it cancelled this coroutine) is not ours: rethrown. */
    private suspend fun <T> timed(ms: Long, what: String, block: suspend () -> T): T = try {
        withTimeout(ms) { block() }
    } catch (e: TimeoutCancellationException) {
        if (!currentCoroutineContext().isActive) throw e
        throw HalTimeoutException("$what timed out after $ms ms", e)
    }

    /** Bounded wait for a session/restore step; expiry means HAL did not come up in time. */
    private suspend fun <T> awaitReadiness(block: suspend () -> T): T = try {
        withTimeout(config.commandTimeoutMs) { block() }
    } catch (e: TimeoutCancellationException) {
        if (!currentCoroutineContext().isActive) throw e
        throw ServiceUnavailableException("Timed out waiting for HAL Service after ${config.commandTimeoutMs} ms", e)
    }

    private suspend fun <T> guarded(block: suspend () -> T): T {
        checkDisposed()
        try {
            return block()
        } catch (e: CancellationException) {
            // Engine-owned work (shared renewals, connects) was cancelled by close(); the caller was not.
            if (disposed.get() && currentCoroutineContext().isActive) throw HalDisposedException(cause = e)
            throw e
        }
    }

    private inline fun runCatchingHal(block: () -> Unit) {
        try {
            block()
        } catch (_: HalException) {
        }
    }

    private fun checkDisposed() {
        if (disposed.get()) throw HalDisposedException()
    }

    // ---------------------------------------------------------------- connection and session

    private class SessionCtx(val session: RemoteSession) {
        val authLock = Mutex()
        @Volatile var authedToken: String? = null
        /** Patterns subscribed or being subscribed on this session (gates event delivery). */
        val subscribed: MutableSet<String> = ConcurrentHashMap.newKeySet()
        /** Patterns the service acknowledged. */
        val confirmed: MutableSet<String> = ConcurrentHashMap.newKeySet()
        @Volatile var ready = false
        /** Unique across sessions and token changes, including a return to an earlier token. */
        @Volatile var epoch = Any()
        /** Completed after the auth-restore step: enough for commands. */
        val authRestored = CompletableDeferred<Unit>()
        /** Completed after the catalog step. */
        val catalogDone = CompletableDeferred<Unit>()
        /** Completed after the full restore sequence (auth, catalog, subscriptions). */
        val restored = CompletableDeferred<Unit>()

        fun dropSubscriptions() {
            epoch = Any()
            subscribed.clear()
            confirmed.clear()
        }
    }

    private suspend fun requestTokenOnSession(json: String): String {
        val ctx = awaitReadiness { ensureSessionCtx() }
        return timed(config.tokenRequestTimeoutMs, "Token request") { ctx.session.requestToken(json) }
    }

    /** A session, connecting on demand; it may still be restoring. */
    private suspend fun ensureSessionCtx(): SessionCtx {
        val conn = remote ?: throw ServiceUnavailableException("HAL Service access is not configured")
        var waited = false
        while (true) {
            checkDisposed()
            current.value?.takeIf(::isCurrent)?.let { return it }
            val s = conn.state.value
            when {
                s == ConnectionState.DISPOSED -> throw HalDisposedException()
                s == ConnectionState.CONNECTING || s == ConnectionState.RECONNECTING || s == ConnectionState.CONNECTED -> {
                    waited = true
                    combine(current, conn.state, conn.sessions) { c, st, session ->
                        (c != null && c.session === session) || (st != ConnectionState.CONNECTING && st != ConnectionState.RECONNECTING && st != ConnectionState.CONNECTED)
                    }.first { it }
                }
                waited && s == ConnectionState.UNAVAILABLE -> throw ServiceUnavailableException("HAL Service is unavailable")
                else -> {
                    connectOnce()
                    waited = false
                }
            }
        }
    }

    private suspend fun connectOnce() {
        val conn = remote ?: return
        val d = synchronized(lock) {
            connecting ?: engineScope.async {
                userDisconnected = false
                try {
                    conn.connect()
                } catch (e: HalException) {
                    // The attempt is shared: whoever started it (connect(), a command, a background start) is not the
                    // only one waiting. Subscriptions parked on it get its real failure now, because nothing else
                    // will complete them (a state change alone cannot say why the attempt ended). Outside `lock`.
                    failPending(e)
                    publishStates()
                    throw e
                }
            }.also { created ->
                connecting = created
                created.invokeOnCompletion { synchronized(lock) { if (connecting === created) connecting = null } }
            }
        }
        d.await()
    }

    /** A session that finished the whole restore sequence (auth, catalog, subscriptions). */
    private suspend fun ensureReadyCtx(): SessionCtx = awaitReadiness {
        var found: SessionCtx? = null
        while (found == null) {
            val c = ensureSessionCtx()
            c.restored.await()
            if (c.ready && current.value === c) found = c else checkDisposed()
        }
        found
    }

    /** A session whose auth is restored; commands need nothing more. */
    private suspend fun ensureAuthReadyCtx(): SessionCtx {
        val ctx = awaitReadiness {
            var found: SessionCtx? = null
            while (found == null) {
                val c = ensureSessionCtx()
                c.authRestored.await()
                if (current.value === c) found = c else checkDisposed()
            }
            found
        }
        // The catalog is what a router may want to re-decide on; give it a moment but never fail on it.
        withTimeoutOrNull(CATALOG_WAIT_MS) { ctx.catalogDone.await() }
        return ctx
    }

    private fun publishConnection() = synchronized(publishLock) {
        _connection.value = when {
            disposed.get() -> ConnectionState.DISPOSED
            remote == null -> ConnectionState.DISCONNECTED
            else -> {
                val raw = remote.state.value
                if (raw == ConnectionState.CONNECTED && current.value?.ready != true) {
                    if (everReady) ConnectionState.RECONNECTING else ConnectionState.CONNECTING
                } else raw
            }
        }
    }

    /**
     * Makes [ctx] authenticated with a valid token (renewing when allowed). With [renew] false it only
     * uses a token already at hand and returns null when there is none. A token the service rejects on
     * authenticate is renewed once; otherwise [HalUnauthorizedException].
     */
    private suspend fun authedSession(ctx: SessionCtx, renew: Boolean): TokenInfo? {
        var attempt = 0
        while (true) {
            val tok = if (renew) auth.ensureValidToken() else auth.currentUsable() ?: return null
            try {
                authenticateCtx(ctx, tok)
                return tok
            } catch (e: HalUnauthorizedException) {
                if (attempt++ == 0 && auth.handleUnauthorized(tok.token)) continue
                throw e
            }
        }
    }

    private suspend fun authenticateCtx(ctx: SessionCtx, tok: TokenInfo) {
        ctx.authLock.withLock {
            val epoch = synchronized(catalogLock) {
                if (!isCurrent(ctx) || auth.token?.token != tok.token) throw HalCancelledException("Authentication superseded")
                if (ctx.authedToken == tok.token) {
                    auth.confirm(null)
                    return
                }
                forgetAuthorization(ctx)
                ctx.epoch
            }
            val body = timed(config.commandTimeoutMs, "Authenticate") { ctx.session.authenticate(tok.token) }
            synchronized(catalogLock) {
                if (!isCurrent(ctx) || ctx.epoch != epoch || auth.token?.token != tok.token) {
                    throw HalCancelledException("Authentication superseded")
                }
                ctx.authedToken = tok.token
                resetDenials()
                auth.confirm(parseExpiresAt(body))
                auth.noteTokenAccepted(tok.token)
            }
        }
        if (ctx.authRestored.isCompleted) {
            catalogKick.trySend(Unit)
            reconcileKick.trySend(Unit)
        }
    }

    private fun onTokenChanged(info: TokenInfo?) {
        synchronized(catalogLock) {
            current.value?.let { ctx ->
                if (ctx.authedToken != info?.token || info == null) forgetAuthorization(ctx)
            }
        }
        if (info != null) syncSession()
    }

    private fun isCurrent(ctx: SessionCtx): Boolean =
        current.value === ctx && remote?.sessions?.value === ctx.session

    private fun forgetAuthorization(ctx: SessionCtx, expectedEpoch: Any? = null) = synchronized(catalogLock) {
        if (expectedEpoch != null && expectedEpoch != ctx.epoch) return@synchronized
        ctx.authedToken = null
        ctx.dropSubscriptions()
        if (current.value === ctx) setCatalog(null)
    }

    private fun parseExpiresAt(body: String): Long? = try {
        Json.parseToJsonElement(body).jsonObject["expires_at"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull
    } catch (_: Exception) {
        null
    }

    /**
     * A token obtained outside a command (timer renewal, explicit request, adoption) must reach the live
     * session too; the session's subscriptions are then replayed by [authenticateCtx].
     */
    private fun syncSession() {
        engineScope.launch {
            val ctx = current.value?.takeIf { it.authRestored.isCompleted } ?: return@launch
            try {
                authedSession(ctx, renew = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun onInvalidated(ctx: SessionCtx, reason: String) {
        val rejected = synchronized(catalogLock) {
            if (!isCurrent(ctx)) return
            val token = ctx.authedToken ?: auth.token?.token
            // Dropping the catalog wakes subscription reconciliation. It must never re-present
            // the just-rejected token while the renewal below is still waiting to run.
            if (token != null && token == auth.token?.token) auth.markExpired()
            forgetAuthorization(ctx)
            token
        }
        _invalidations.tryEmit(reason)
        publishStates()
        engineScope.launch {
            // token_revoked / token_expired: renew if we can, otherwise the state turns EXPIRED.
            try {
                if (auth.handleUnauthorized(rejected)) authedSession(ctx, renew = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            reconcileKick.trySend(Unit)
        }
    }

    // ---------------------------------------------------------------- restore sequence

    private suspend fun restore(ctx: SessionCtx) {
        try {
            resetDenials()
            // 1. auth: re-present the token we have; never asks the user by itself.
            try {
                authedSession(ctx, renew = false)
            } catch (e: HalException) {
                // state already reflects it (EXPIRED/DENIED); the session simply stays unauthenticated
            }
            // Commands may proceed from here on; catalog and replay continue without holding them hostage.
            ctx.authRestored.complete(Unit)
            // 2. catalog
            refreshCatalog(ctx)
            ctx.catalogDone.complete(Unit)
            // 3. subscriptions
            reconcileLocked(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed step must not wedge the client: operations report their own errors.
        }
        ctx.authRestored.complete(Unit)
        ctx.catalogDone.complete(Unit)
        // 4. ready
        ctx.ready = true
        everReady = true
        ctx.restored.complete(Unit)
        publishConnection()
        publishStates()
    }

    private suspend fun refreshCatalog(ctx: SessionCtx) {
        val epoch = synchronized(catalogLock) {
            if (!isCurrent(ctx) || ctx.authedToken == null || ctx.authedToken != auth.token?.token) return
            ctx.epoch
        }
        try {
            val r = timed(config.commandTimeoutMs, "system.describe") { ctx.session.execute("system.describe", null) }
            synchronized(catalogLock) {
                if (isCurrent(ctx) && ctx.epoch == epoch && ctx.authedToken == auth.token?.token) setCatalog(r.body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HalUnauthorizedException) {
            forgetAuthorization(ctx, epoch)
        } catch (_: Exception) {
            // A catalog already verified for this authorization remains usable.
        }
    }

    private fun setCatalog(json: String?) {
        if (_remoteCatalog.value == json) return
        _remoteCatalog.value = json
        _providerChanges.tryEmit(ProviderChange(ProviderChangeReason.REMOTE_CATALOG))
        reconcileKick.trySend(Unit)
    }

    // ---------------------------------------------------------------- subscriptions

    /** Current routing inputs, with a catalog only for the live session and its current token. */
    fun routingState(): RoutingState = synchronized(catalogLock) {
        val ctx = current.value
        RoutingState(
            connection = _connection.value,
            auth = auth.state.value,
            remoteCatalogJson = _remoteCatalog.value.takeIf {
                ctx != null && isCurrent(ctx) && ctx.authedToken != null && ctx.authedToken == auth.token?.token
            },
            localCatalog = localRuntime?.catalog?.value,
            requiresRemoteCatalog = auth.token != null && remote?.sessions?.value != null && !userDisconnected,
        )
    }

    private fun legsFor(pattern: String): EventLegs {
        val l = router.eventLegs(pattern, routingState())
        return EventLegs(local = l.local && localRuntime != null, remote = l.remote && remote != null)
    }

    private fun remoteActive(entry: SubEntry): Boolean {
        val ctx = current.value ?: return false
        return ctx.ready && ctx.confirmed.contains(entry.pattern)
    }

    private suspend fun acquire(pattern: String) {
        val entry = synchronized(lock) {
            checkDisposed()
            entries.getOrPut(pattern) { SubEntry(pattern) }.also { it.refs++ }
        }
        try {
            val legs = legsFor(pattern)
            entry.legs = legs
            if (!legs.local && !legs.remote) {
                throw ServiceUnavailableException("No provider can deliver events matching '$pattern'")
            }
            if (legs.remote) {
                synchronized(lock) {
                    // A previous attempt that failed transiently (not a denial) is retried by this caller. A failed
                    // outcome is never kept, even when the pattern is attached by now: awaiting it would rethrow a stale error.
                    if (entry.outcome.isCompleted && !entry.denied && (entry.outcome.isCancelled || !remoteActive(entry))) entry.outcome = CompletableDeferred()
                    // Already attached (stop->start before the reconcile ran, or an internally subscribed pattern).
                    if (remoteActive(entry)) entry.outcome.complete(Unit)
                }
                wantConnect.set(true)
                reconcileKick.trySend(Unit)
            }
            publishStates()
            if (!legs.local && legs.remote) entry.outcome.await() // shared by concurrent registrations
        } catch (t: Throwable) {
            release(pattern)
            throw t
        }
    }

    private fun release(pattern: String) {
        synchronized(lock) {
            val e = entries[pattern] ?: return
            if (--e.refs <= 0) entries.remove(pattern)
        }
        publishStates()
        reconcileKick.trySend(Unit)
    }

    private fun deliverable(pattern: String, inc: Incoming.Ev): Boolean {
        if (!EventPatterns.matchesSubscription(pattern, inc.event.name, inc.event.source ?: "")) return false
        val entry = entries[pattern] ?: return false
        if (inc.epoch != null && inc.epoch !== current.value?.epoch) return false
        if (!inc.remote) return entry.legs.local && router.acceptLocalEvent(inc.event, routingState())
        if (!entry.legs.remote || current.value?.subscribed?.contains(pattern) != true) return false
        // The router's duplicate verdict is global (one per event), but only a subscription whose own local leg
        // delivers the event may rely on it; one without that leg would lose the event for good.
        return !(inc.localDuplicate && entry.legs.local)
    }

    private fun resetDenials() {
        for (e in entries.values) {
            if (e.denied) {
                e.denied = false
                e.outcome = CompletableDeferred()
            }
        }
    }

    private fun publishStates() {
        synchronized(publishLock) { publishStatesLocked() }
        updateInterest()
    }

    private var lastInterest: Set<String>? = null

    /** Tells the local runtime which patterns need its plugins; skipped when unchanged. */
    private fun updateInterest(forceEmpty: Boolean = false) {
        val runtime = localRuntime ?: return
        val set: Set<String> = if (forceEmpty) emptySet() else
            entries.values.filter { it.legs.local && !it.pattern.startsWith("system.") }.mapTo(LinkedHashSet()) { it.pattern }
        synchronized(interestLock) {
            if (set == lastInterest) return
            lastInterest = set
            try {
                runtime.setEventInterest(set)
            } catch (_: Exception) {
            }
        }
    }

    private val interestLock = Any()

    private fun publishStatesLocked() {
        val ctx = current.value
        val map = LinkedHashMap<String, SubscriptionState>()
        for (e in entries.values) {
            val legs = e.legs
            val leg = run {
                when {
                    !legs.remote -> null
                    ctx != null && ctx.ready && ctx.confirmed.contains(e.pattern) -> SubscriptionState.RemoteLeg.ACTIVE
                    e.denied -> SubscriptionState.RemoteLeg.DENIED
                    current.value == null && remote?.state?.value == ConnectionState.UNAVAILABLE -> SubscriptionState.RemoteLeg.UNAVAILABLE
                    else -> SubscriptionState.RemoteLeg.PENDING
                }
            }
            map[e.pattern] = when (leg) {
                null -> SubscriptionState(SubscriptionState.Status.LOCAL_ONLY)
                SubscriptionState.RemoteLeg.ACTIVE -> SubscriptionState(SubscriptionState.Status.ACTIVE, remoteLeg = leg)
                SubscriptionState.RemoteLeg.DENIED ->
                    if (legs.local) SubscriptionState(SubscriptionState.Status.PARTIAL, listOf(e.pattern), leg)
                    else SubscriptionState(SubscriptionState.Status.DENIED, listOf(e.pattern), leg)
                else -> SubscriptionState(SubscriptionState.Status.PENDING_REMOTE, remoteLeg = leg)
            }
        }
        _subscriptionStates.value = map
    }

    private fun failPending(e: Throwable) {
        for (entry in entries.values) {
            if (entry.legs.remote && !entry.outcome.isCompleted) entry.outcome.completeExceptionally(e)
        }
    }

    private suspend fun reconcileOnce() {
        val connectWanted = wantConnect.getAndSet(false)
        repeat(3) {
            for (e in entries.values) e.legs = legsFor(e.pattern)
            if (remote == null) {
                publishStates()
                return
            }
            val demand = entries.values.any { it.legs.remote }
            var ctx = current.value
            if (ctx == null) {
                if (!demand) {
                    publishStates()
                    return
                }
                val s = remote.state.value
                val inProgress = s == ConnectionState.CONNECTING || s == ConnectionState.RECONNECTING || s == ConnectionState.CONNECTED
                if (inProgress || !connectWanted) {
                    // Backstop for an attempt the engine does not own (the connection gave up on its own, RECONNECTING ->
                    // UNAVAILABLE): nobody will connect again and nobody else will complete the waiting subscriptions.
                    // Never while an engine attempt is in flight (it fails them with its real cause) and never after a
                    // user disconnect(): DISCONNECTED keeps them parked until the next connect() restores the session.
                    if (!inProgress && !connectWanted && s == ConnectionState.UNAVAILABLE && synchronized(lock) { connecting == null }) {
                        failPending(ServiceUnavailableException("HAL Service is unavailable"))
                    }
                    publishStates() // the restore of the coming session replays the subscriptions
                    return
                }
                ctx = try {
                    ensureSessionCtx()
                } catch (e: HalException) {
                    failPending(e)
                    publishStates()
                    return
                }
            }
            ctx.restored.await()
            if (current.value !== ctx || !ctx.ready) return@repeat
            reconcileLocked(ctx)
            return
        }
    }

    /** Brings the session's subscriptions in line with what the active patterns and the router want. */
    private suspend fun reconcileLocked(ctx: SessionCtx) = reconcileMutex.withLock {
        for (e in entries.values) e.legs = legsFor(e.pattern)
        val wanted = entries.values.filter { it.legs.remote }
        val tok: String? = if (wanted.isNotEmpty()) {
            try {
                authedSession(ctx, renew = true)?.token
            } catch (e: CancellationException) {
                throw e
            } catch (e: HalException) {
                failPending(e)
                null
            }
        } else ctx.authedToken
        if (current.value !== ctx) return@withLock
        val authed = tok != null && ctx.authedToken == tok
        val want = LinkedHashSet<String>()
        if (authed) {
            wanted.forEach { want.add(it.pattern) }
            want.addAll(INTERNAL_PATTERNS)
        }
        val stale = ctx.subscribed.filter { it !in want }
        if (stale.isNotEmpty()) {
            ctx.subscribed.removeAll(stale.toSet())
            ctx.confirmed.removeAll(stale.toSet())
            try {
                timed(config.commandTimeoutMs, "Unsubscribe") { ctx.session.unsubscribe(stale) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        for (p in want) {
            val entry = entries[p]
            if (p in ctx.confirmed) {
                entry?.outcome?.complete(Unit)
                continue
            }
            val epoch = ctx.epoch
            ctx.subscribed.add(p) // before the call: events may arrive right after the service accepts it
            try {
                timed(config.commandTimeoutMs, "Subscribe") { ctx.session.subscribe(listOf(p)) }
                if (!isCurrent(ctx) || ctx.epoch != epoch) {
                    // A token change dropped the session's subscriptions while this one was in flight:
                    // it belongs to the old token. Start over under the new one.
                    ctx.subscribed.remove(p)
                    reconcileKick.trySend(Unit)
                    continue
                }
                ctx.confirmed.add(p)
                auth.noteTokenAccepted(tok)
                entry?.outcome?.complete(Unit)
            } catch (e: CancellationException) {
                ctx.subscribed.remove(p)
                throw e
            } catch (e: Exception) {
                ctx.subscribed.remove(p)
                if (!isCurrent(ctx) || ctx.epoch != epoch) {
                    reconcileKick.trySend(Unit)
                    continue
                }
                if (entry != null) {
                    if (e is HalForbiddenException) entry.denied = true
                    entry.outcome.completeExceptionally(e)
                }
                if (e is HalUnauthorizedException) {
                    forgetAuthorization(ctx, epoch)
                    if (tok != null && auth.handleUnauthorized(tok)) reconcileKick.trySend(Unit)
                }
            }
        }
        publishStates()
    }

    private suspend fun refreshCatalogIfReady() {
        val ctx = current.value ?: return
        ctx.restored.await()
        if (ctx.ready && current.value === ctx) refreshCatalog(ctx)
    }

    private fun onRemoteEvent(ev: HalEvent) {
        if (ev.name == "system.plugins.changed" || ev.name == "system.interfaces.changed") catalogKick.trySend(Unit)
        val ctx = current.value ?: return
        val epoch = ctx.epoch
        if (!isCurrent(ctx) || ctx.authedToken == null) return
        val duplicate = !router.acceptRemoteEvent(ev, routingState())
        hub.tryEmit(Incoming.Ev(ev, remote = true, localDuplicate = duplicate, epoch = epoch))
    }

    // ---------------------------------------------------------------- start

    private val localAttachment: AutoCloseable? = localRuntime?.attachClient()

    init {
        // Hot sources are collected UNDISPATCHED so nothing emitted right after construction is missed.
        if (localRuntime != null) {
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                localRuntime.events.collect { event ->
                    val shared = localRuntime.catalog.value.plugins.any { it.shared && it.pluginId == event.source }
                    val epoch = if (shared) current.value?.epoch else null
                    // A slow listener must not receive a scan from the gap between two authorizations.
                    if (shared && !router.acceptLocalEvent(event, routingState())) return@collect
                    hub.tryEmit(Incoming.Ev(event, remote = false, epoch = epoch))
                }
            }
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                localRuntime.catalog.drop(1).collect {
                    _providerChanges.tryEmit(ProviderChange(ProviderChangeReason.LOCAL_CATALOG))
                    reconcileKick.trySend(Unit)
                }
            }
        }
        if (remote != null) {
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                remote.events.collect { onRemoteEvent(it) }
            }
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                remote.state.collect {
                    publishConnection()
                    _providerChanges.tryEmit(ProviderChange(ProviderChangeReason.CONNECTION))
                    reconcileKick.trySend(Unit)
                }
            }
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                remote.sessions.collectLatest { s ->
                    if (s == null) {
                        synchronized(catalogLock) {
                            current.value = null
                            setCatalog(null)
                        }
                        publishConnection()
                        publishStates()
                        return@collectLatest
                    }
                    val ctx = SessionCtx(s)
                    synchronized(catalogLock) {
                        current.value = ctx
                        setCatalog(null)
                    }
                    publishConnection()
                    try {
                        coroutineScope {
                            launch(start = CoroutineStart.UNDISPATCHED) { s.invalidations.collect { onInvalidated(ctx, it) } }
                            restore(ctx)
                            awaitCancellation()
                        }
                    } finally {
                        ctx.authRestored.complete(Unit)
                        ctx.catalogDone.complete(Unit)
                        ctx.restored.complete(Unit)
                    }
                }
            }
        }
        engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            auth.state.drop(1).collect {
                _providerChanges.tryEmit(ProviderChange(ProviderChangeReason.AUTH))
                reconcileKick.trySend(Unit)
            }
        }
        engineScope.launch {
            for (k in reconcileKick) {
                try {
                    reconcileOnce()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
        engineScope.launch {
            for (k in catalogKick) {
                try {
                    refreshCatalogIfReady()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private companion object {
        /** How long a command waits for the catalog step of a fresh session before routing without it. */
        const val CATALOG_WAIT_MS = 5_000L

        /**
         * Always subscribed while authorized: the catalog refresh triggers. They are part of the same wanted set
         * as the app's patterns, so one service-side subscription serves both and neither side can drop it.
         */
        val INTERNAL_PATTERNS = listOf("system.plugins.changed", "system.interfaces.changed")
    }
}
