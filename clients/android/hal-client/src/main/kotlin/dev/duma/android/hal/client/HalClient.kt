package dev.duma.android.hal.client

import android.content.Context
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.BackgroundStartRestrictedException
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.HalTimeoutException
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.ServiceUnavailableException
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.CommandRouter
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalCancelledException
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.ProviderChange
import dev.duma.android.hal.client.core.Route
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.client.core.SubscriptionState
import dev.duma.android.hal.client.core.TokenInfo
import dev.duma.android.hal.client.routing.CatalogMerger
import dev.duma.android.hal.client.routing.MergedCatalog
import dev.duma.android.hal.client.routing.ProviderChangeDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * Entry point of the HAL SDK for Android: one client, one [HalEngine], a Kotlin API (suspend functions,
 * [Flow], [StateFlow]) and an equivalent Java API (`*Async` callbacks, [Cancellable], [Subscription]).
 *
 * ```kotlin
 * val client = HalClient.builder(context).clientId("my-pos-app").requestedPermissions("printer").build()
 * client.requestToken()
 * val result = client.execute("printer.print", paramsJson)
 * client.events("barcodeScanner.onScan").collect { println(it.data) }
 * client.close()
 * ```
 *
 * ## Composition ([HalMode])
 * The embedded runtime is captured when the client is built; a runtime installed later is never used by an
 * already built client.
 * - `AUTO` (default): when an embedded runtime is installed (`HalRuntimeRegistry.localRuntime`, set by
 *   `HalEmbeddedPlugins.install`) the client routes hybrid (local when this app's own copy is the active
 *   implementation, private routes, or offline; HAL Service otherwise) and runs an `OwnershipCoordinator`
 *   for its whole life: when HAL picks another copy of a plugin this app also embeds as SHARED, the local
 *   instance is told to release the hardware (plan section 8). Without an embedded runtime it behaves as
 *   `REMOTE_ONLY`.
 * - `REMOTE_ONLY`: every command goes to HAL Service; a local runtime is ignored.
 * - `LOCAL_ONLY`: every command runs in-process; HAL Service is never bound ([connectionState] is
 *   `UNAVAILABLE`). Building fails when no embedded runtime is installed.
 *
 * ## Lifecycle
 * Constructing the client only wires objects together; HAL Service is bound lazily by the first operation
 * that needs it (or by [connect]). [disconnect] stops reconnecting until the next operation. [close] is
 * idempotent: in-flight operations fail with [HalDisposedException] (Java: delivered to their `onError`),
 * listeners and subscriptions are dropped silently, the engine and the local attachment are closed. Every
 * operation on a closed client fails with [HalDisposedException].
 *
 * ## Offline fallback
 * With a local runtime, [getStatus] and [getDescribe] answer from the local catalog when HAL cannot be queried
 * (`HalNotInstalledException`, `ServiceUnavailableException`, `BackgroundStartRestrictedException`,
 * `HalUnauthorizedException`, `HalTimeoutException`); every other failure propagates. The reason is kept: the body then holds `"mode":"offline"` and
 * `"remoteError":{"code":"<HalException.code>","message":"..."}`. `LOCAL_ONLY` never tries HAL, so there is
 * no `remoteError` there.
 *
 * ## Java callbacks
 * The Java API is the `*Async` family; suspend functions have no `@JvmOverloads` variants.
 * Argument validation errors (`IllegalArgumentException`, e.g. an empty permission list) are thrown synchronously by
 * the call itself; every other failure is delivered to `onError` as a [HalException].
 * All callbacks run on the `callbackExecutor` of the builder (default: the main thread). Errors are always
 * [HalException]s. Callbacks of one operation or listener are invoked from the executor in order only when
 * the executor itself is serial (the default is).
 */
class HalClient internal constructor(
    private val engine: HalEngine,
    private val router: CommandRouter,
    private val localRuntime: LocalPluginRuntime?,
    private val callbackExecutor: Executor,
    private val scope: CoroutineScope,
    /** How this client was composed. */
    val mode: HalMode,
    startOwnership: (CoroutineScope) -> Job?,
) : AutoCloseable {

    private val closed = AtomicBoolean(false)
    private val closedSignal = CompletableDeferred<Unit>()
    private val ops = CopyOnWriteArraySet<Op>()
    private val registrations = CopyOnWriteArraySet<Registration>()
    private val ownershipJob: Job? = startOwnership(scope)

    // ---------------------------------------------------------------- state

    /** Connection to HAL Service; `DISPOSED` after [close], `UNAVAILABLE` for [HalMode.LOCAL_ONLY]. */
    val connectionState: StateFlow<ConnectionState> get() = engine.connectionState

    val authState: StateFlow<AuthState> get() = engine.authState

    /** Availability of every active event pattern (local/remote legs, permission denials), keyed by pattern. */
    val subscriptionStates: StateFlow<Map<String, SubscriptionState>> get() = engine.subscriptionStates

    /**
     * Notifies that the provider selection may have changed (plan section 11): a different default provider or
     * implementation, a provider or plugin appearing/disappearing, or a switch between online and offline.
     * Unpinned operations simply use the new choice; handles pinned to a provider (device handles, `@source`
     * subscriptions, facades) should be re-created. Pure connection/auth noise that leaves the merged
     * catalog unchanged is filtered out. Cold: the baseline is the catalog at collection start.
     */
    val providerChanges: Flow<ProviderChange>
        get() = flow {
            checkOpen()
            val detector = ProviderChangeDetector()
            emitAll(
                engine.providerChanges
                    .onStart { detector.update(mergedNow()) }
                    .transform { reason -> if (detector.update(mergedNow()).isNotEmpty()) emit(reason) }
                    .untilClosed(),
            )
        }

    /** Contract conflicts of the merged catalog right now (empty without a local runtime). */
    val catalogConflicts: List<HalCatalogConflict>
        get() = mergedNow().conflicts.map(HalCatalogConflict::of)

    /** [catalogConflicts] whenever it may have changed; starts with the current value. */
    fun catalogConflictUpdates(): Flow<List<HalCatalogConflict>> = combine(
        engine.remoteCatalogJson,
        engine.connectionState,
        engine.authState,
        localCatalogFlow(),
    ) { _, _, _, _ -> catalogConflicts }.distinctUntilChanged().untilClosed()

    /**
     * Completes normally when the client is closed (the underlying hot flows never would), at once if it already
     * is. Collecting subscribes upstream synchronously in the collector's own coroutine (no channel, no extra
     * dispatch), so an `UNDISPATCHED` collector is subscribed when its `launch` returns.
     */
    private fun <T> Flow<T>.untilClosed(): Flow<T> {
        val upstream = takeWhile { !closed.get() }
        return flow {
            if (closed.get()) return@flow
            val marker = ClientClosedSignal(this@HalClient)
            try {
                coroutineScope {
                    // Not a CancellationException: it must fail (and so end) the scope, not just the watcher.
                    launch {
                        closedSignal.await()
                        throw marker
                    }
                    upstream.collect { emit(it) }
                    coroutineContext.cancelChildren()
                }
            } catch (e: ClientClosedSignal) {
                if (e !== marker) throw e
            }
        }
    }

    /** Ends the scope of one [untilClosed] collection; matched by identity (the constructor shape prevents stack-trace-recovery copies). */
    private class ClientClosedSignal(@Suppress("unused") val owner: Any) : RuntimeException("HAL client closed")

    // ---------------------------------------------------------------- Kotlin API

    /** Binds HAL Service now and returns when the session is authenticated-or-not-yet and restored. No-op for [HalMode.LOCAL_ONLY]. */
    suspend fun connect() {
        if (mode == HalMode.LOCAL_ONLY) return checkOpen()
        live { engine.connect() }
    }

    /**
     * Requests a token for the permissions given to the builder; shows the consent dialog unless a service key
     * is configured. Fails with `ServiceUnavailableException` in [HalMode.LOCAL_ONLY].
     */
    suspend fun requestToken(): TokenInfo {
        return live { engine.requestToken() }
    }

    /**
     * Like [requestToken] but asks for [requestedPermissions] instead of the builder's list. Automatic renewals
     * keep asking for the permissions of the last *successful* explicit request (a failed one changes nothing;
     * a later [requestToken] without a list, [authenticate] or [clearToken] resets to the builder's list).
     *
     * [requestedPermissions] must be non-empty without blank entries (an empty list would mean "no restriction"
     * on the wire, widening the request); violations throw [IllegalArgumentException] immediately, also from
     * the Java `requestTokenAsync` variant. Duplicates are removed.
     */
    suspend fun requestToken(requestedPermissions: List<String>): TokenInfo {
        val perms = validatedPermissions(requestedPermissions)
        return live { engine.requestToken(perms) }
    }

    /** Adopts an existing [token] and validates it on the session. */
    suspend fun authenticate(token: String) {
        live { engine.authenticate(token) }
    }

    /** Forgets the token (and clears the [TokenStore][dev.duma.android.hal.client.core.TokenStore]). */
    fun clearToken() {
        checkOpen()
        engine.clearToken()
    }

    /**
     * Runs [method] (`name`, `name@provider`) wherever the router decides; [paramsJson] is a JSON text or null.
     *
     * This is the raw path: it follows the router, so `system.*` always goes to HAL Service (and needs a
     * token) and the answer is HAL's own body. For the shared catalog (HAL merged with this app's embedded
     * plugins, with the offline fallback) use [getDescribe] / [getStatus]; the JS bridge serves
     * `system.describe` / `system.status` from that catalog too.
     */
    suspend fun execute(method: String, paramsJson: String? = null): HalResult {
        return live { engine.execute(method, paramsJson) }
    }

    suspend fun execute(method: String, params: JsonElement): HalResult =
        execute(method, if (params is JsonNull) null else params.toString())

    /** Events matching [pattern] (`name`, `prefix.*`, `*`, optional `@source`); see [HalEngine.events]. */
    fun events(pattern: String): Flow<HalEvent> = flow {
        checkOpen()
        emitAll(engine.events(pattern))
    }

    /**
     * HAL's `system.status`. With a local runtime the body gets an additional `"local"` object
     * (`{"plugins":[{pluginId,version,available,shared,sourceId,ownershipReleased}]}`) describing this app's
     * embedded plugins. When HAL cannot be queried (not installed, unauthorized, offline) and a local runtime
     * exists, a body `{"mode":"offline","local":{...}}` with `executedLocally = true` is returned instead of
     * the error; without a local runtime the error propagates.
     */
    @OptIn(InternalHalApi::class)
    suspend fun getStatus(): HalResult = live { statusOutcome(queryRemote = true).result }

    @OptIn(InternalHalApi::class)
    private suspend fun statusOutcome(queryRemote: Boolean): CatalogOutcome {
        val rt = localRuntime ?: return CatalogOutcome(engine.getStatus(), null)
        val attempt = if (mode == HalMode.LOCAL_ONLY || !queryRemote) null else tryRemote { engine.getStatus() }
        val remote = attempt?.result
        val local = localSection(rt.catalog.value)
        if (remote == null) {
            val body = buildJsonObject {
                put("mode", "offline")
                attempt?.error?.let { put("remoteError", remoteError(it)) }
                put("local", local)
            }
            return CatalogOutcome(HalResult(body.toString(), null, null, true), attempt?.error)
        }
        val obj = remote.body?.let { runCatching { it.parseObject() }.getOrNull() } ?: return CatalogOutcome(remote, null)
        return CatalogOutcome(remote.copy(body = JsonObject(obj + ("local" to local)).toString()), null)
    }

    /**
     * The merged device catalog (plan section 12): HAL's `system.describe` combined with this app's embedded
     * plugins, one entry per `pluginId`, `isDefault` consistent with routing, incompatible contracts reported
     * in `conflicts` ([catalogConflicts]) instead of advertised. Without a local runtime this is HAL's answer
     * unchanged. Offline (HAL unreachable/unauthorized) with a local runtime the local-only catalog is
     * returned (`"mode":"offline"`, `executedLocally = true`).
     */
    @OptIn(InternalHalApi::class)
    suspend fun getDescribe(withSuper: Boolean = false, withExperimental: Boolean = false): HalResult = live {
        describeOutcome(withSuper, withExperimental, queryRemote = true).result
    }

    @OptIn(InternalHalApi::class)
    private suspend fun describeOutcome(withSuper: Boolean, withExperimental: Boolean, queryRemote: Boolean): CatalogOutcome {
        val rt = localRuntime ?: return CatalogOutcome(engine.getDescribe(withSuper, withExperimental), null)
        val attempt = if (mode == HalMode.LOCAL_ONLY || !queryRemote) null else tryRemote { engine.getDescribe(withSuper, withExperimental) }
        val remote = attempt?.result
        val local = rt.catalog.value
        val remoteBody = remote?.body
        val merged = if (remoteBody != null) {
            CatalogMerger.merge(remoteBody, local, RoutingState(ConnectionState.CONNECTED, AuthState.AUTHENTICATED, remoteBody, local))
        } else {
            CatalogMerger.merge(null, local, routingState(null, local))
        }
        val error = attempt?.error
        val json = if (remoteBody == null && error != null) {
            runCatching { JsonObject(merged.json.parseObject() + ("remoteError" to remoteError(error))).toString() }.getOrDefault(merged.json)
        } else merged.json
        return CatalogOutcome(HalResult(json, null, null, remoteBody == null), error)
    }

    /** Stops reconnecting until the next operation needing HAL Service (or [connect]). */
    fun disconnect() {
        checkOpen()
        engine.disconnect()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closedSignal.complete(Unit)
        ownershipJob?.cancel()
        val ex = HalDisposedException()
        for (op in ops.toList()) op.finish { op.onError.accept(ex) }
        for (r in registrations.toList()) r.close()
        engine.close()
        scope.cancel()
    }

    // ---------------------------------------------------------------- Java API

    /** Connects; see [connect]. */
    fun connectAsync(onSuccess: Runnable, onError: Consumer<HalException>): Cancellable =
        launchOp(Consumer { onSuccess.run() }, onError) { connect() }

    fun requestTokenAsync(onSuccess: Consumer<TokenInfo>, onError: Consumer<HalException>): Cancellable =
        launchOp(onSuccess, onError) { requestToken() }

    fun requestTokenAsync(
        requestedPermissions: List<String>,
        onSuccess: Consumer<TokenInfo>,
        onError: Consumer<HalException>,
    ): Cancellable {
        val perms = validatedPermissions(requestedPermissions)
        return launchOp(onSuccess, onError) { requestToken(perms) }
    }

    fun authenticateAsync(token: String, onSuccess: Runnable, onError: Consumer<HalException>): Cancellable =
        launchOp(Consumer { onSuccess.run() }, onError) { authenticate(token) }

    /**
     * Runs [method]; exactly one of the callbacks is invoked unless the returned [Cancellable] is cancelled
     * first (then neither is). [paramsJson] may be null.
     */
    fun executeAsync(
        method: String,
        paramsJson: String?,
        onSuccess: Consumer<HalResult>,
        onError: Consumer<HalException>,
    ): Cancellable = launchOp(onSuccess, onError) { execute(method, paramsJson) }

    fun executeAsync(method: String, onSuccess: Consumer<HalResult>, onError: Consumer<HalException>): Cancellable =
        executeAsync(method, null, onSuccess, onError)

    fun getStatusAsync(onSuccess: Consumer<HalResult>, onError: Consumer<HalException>): Cancellable =
        launchOp(onSuccess, onError) { getStatus() }

    fun getDescribeAsync(onSuccess: Consumer<HalResult>, onError: Consumer<HalException>): Cancellable =
        getDescribeAsync(null, onSuccess, onError)

    /** Merged catalog with the same JSON flags as a system.describe command. */
    fun getDescribeAsync(
        paramsJson: String?,
        onSuccess: Consumer<HalResult>,
        onError: Consumer<HalException>,
    ): Cancellable = launchOp(onSuccess, onError) {
        val (withSuper, withExperimental) = parseDescribeFlags(paramsJson)
        getDescribe(withSuper, withExperimental)
    }

    /**
     * Listens to events matching [pattern] until the returned [Subscription] is closed. [onError] is called
     * (once, and the subscription ends) when no leg can deliver, e.g. HAL refused the permission.
     */
    fun on(pattern: String, listener: Consumer<HalEvent>, onError: Consumer<HalException>): Subscription =
        listen(listener, onError) { engine.events(pattern) }

    fun on(pattern: String, listener: Consumer<HalEvent>): Subscription = on(pattern, listener, Consumer { })

    /** Delivers the current state first, then every change. */
    fun addConnectionStateListener(listener: Consumer<ConnectionState>): Subscription =
        listen(listener, null) { engine.connectionState }

    /** Delivers the current state first, then every change. */
    fun addAuthStateListener(listener: Consumer<AuthState>): Subscription =
        listen(listener, null) { engine.authState }

    /** See [providerChanges]. */
    fun addProviderChangeListener(listener: Consumer<ProviderChange>): Subscription =
        listen(listener, null) { providerChanges }

    // ---------------------------------------------------------------- internal API for the bridge

    /**
     * The reason (`token_revoked`, `token_expired`) of every session invalidation reported by HAL Service.
     * Hot and replay-free: one emission per invalidation, only while collecting. Completes on [close].
     */
    @InternalHalApi
    val sessionInvalidations: Flow<String>
        get() = flow {
            checkOpen()
            emitAll(engine.sessionInvalidations.untilClosed())
        }

    /** Whether this client has an embedded runtime, i.e. whether [catalog] can answer without HAL Service. */
    @InternalHalApi
    val hasLocalRuntime: Boolean
        get() = localRuntime != null

    /**
     * The shared catalog behind the typed [getDescribe] / [getStatus], addressed by method name so the bridge
     * can serve JS's `system.describe` / `system.status` (plan section 12) without changing what the raw
     * [execute] does. [paramsJson] is read like HAL reads it: `withSuper` / `withExperimental` are JSON
     * booleans or the strings `"true"` / `"false"`; null, blank, non-object or invalid JSON means both false,
     * other keys are ignored. With [queryRemote] false HAL Service is not consulted (and not re-bound), the
     * answer is the local view. [CatalogOutcome.remoteFailure] tells why HAL was not usable.
     *
     * Only `system.describe` and `system.status` are catalog methods; anything else is an
     * [IllegalArgumentException]. Without a local runtime the answer is HAL's own and [queryRemote] is ignored.
     */
    @InternalHalApi
    suspend fun catalog(method: String, paramsJson: String?, queryRemote: Boolean): CatalogOutcome = live {
        when (method) {
            METHOD_STATUS -> statusOutcome(queryRemote)
            METHOD_DESCRIBE -> {
                val flags = parseDescribeFlags(paramsJson)
                describeOutcome(flags.first, flags.second, queryRemote)
            }
            else -> throw IllegalArgumentException("'$method' is not a catalog method")
        }
    }

    /**
     * Whether [name] (a method, or an event pattern for [AuthTarget.EVENT]) needs a HAL token under the
     * current routing state: a method that routes locally needs none; an event pattern with both a local and a
     * remote leg is partially available without a token.
     */
    @InternalHalApi
    fun authRequirement(name: String, target: AuthTarget): AuthRequirement {
        checkOpen()
        val state = engine.routingState()
        return when (target) {
            AuthTarget.METHOD -> if (router.route(name, state) is Route.Local) AuthRequirement.NONE else AuthRequirement.REQUIRED
            AuthTarget.EVENT -> {
                val legs = router.eventLegs(name, state)
                when {
                    legs.local && legs.remote -> AuthRequirement.PARTIAL
                    legs.remote -> AuthRequirement.REQUIRED
                    else -> AuthRequirement.NONE
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Runs [block]; [close] while it is in flight cancels it and surfaces [HalDisposedException]. */
    private suspend fun <T> live(block: suspend () -> T): T {
        checkOpen()
        return try {
            coroutineScope {
                val work = async { block() }
                val watcher = launch {
                    closedSignal.await()
                    work.cancel()
                }
                try {
                    work.await()
                } finally {
                    watcher.cancel()
                }
            }
        } catch (e: CancellationException) {
            if (closed.get() && currentCoroutineContext().isActive) throw HalDisposedException(cause = e)
            throw e
        }
    }

    /** `(withSuper, withExperimental)` of a `system.describe` params text; anything unusable reads as false. */
    private fun parseDescribeFlags(paramsJson: String?): Pair<Boolean, Boolean> {
        if (paramsJson.isNullOrBlank()) return false to false
        val obj = runCatching { paramsJson.parseObject() }.getOrNull() ?: return false to false
        fun flag(key: String): Boolean {
            val p = obj[key] as? JsonPrimitive ?: return false
            return p.content.toBooleanStrictOrNull() ?: false
        }
        return flag("withSuper") to flag("withExperimental")
    }

    private fun validatedPermissions(list: List<String>): List<String> {
        require(list.isNotEmpty() && list.none { it.isBlank() }) {
            "requestedPermissions must be a non-empty list without blank entries"
        }
        return list.distinct()
    }

    private fun checkOpen() {
        if (closed.get()) throw HalDisposedException()
    }

    private fun localCatalogFlow(): Flow<LocalCatalog> =
        localRuntime?.catalog ?: flowOf(LocalCatalog())

    private fun routingState(remoteJson: String?, local: LocalCatalog? = localRuntime?.catalog?.value) =
        engine.routingState().copy(remoteCatalogJson = remoteJson, localCatalog = local)

    private fun mergedNow(): MergedCatalog {
        val local = localRuntime?.catalog?.value ?: LocalCatalog()
        val state = engine.routingState().copy(localCatalog = local)
        return CatalogMerger.merge(state.remoteCatalogJson, local, state)
    }

    /** Runs a remote query; a HAL failure becomes null (caller falls back to the offline view), disposal/cancellation propagate. */
    private class Attempt(val result: HalResult?, val error: HalException?)

    private suspend fun tryRemote(block: suspend () -> HalResult): Attempt = try {
        Attempt(block(), null)
    } catch (e: HalNotInstalledException) {
        Attempt(null, e)
    } catch (e: ServiceUnavailableException) {
        Attempt(null, e)
    } catch (e: BackgroundStartRestrictedException) {
        Attempt(null, e)
    } catch (e: HalUnauthorizedException) {
        Attempt(null, e)
    } catch (e: HalTimeoutException) {
        Attempt(null, e)
    }

    private fun remoteError(e: HalException): JsonObject = buildJsonObject {
        put("code", e.code)
        put("message", e.message ?: e.code)
    }

    private fun localSection(c: LocalCatalog): JsonObject = buildJsonObject {
        put("plugins", buildJsonArray {
            c.plugins.forEach { p ->
                add(buildJsonObject {
                    put("pluginId", p.pluginId)
                    put("version", p.version)
                    put("available", p.available)
                    put("shared", p.shared)
                    put("sourceId", p.sourceId)
                    put("ownershipReleased", p.ownershipReleased)
                })
            }
        })
    }

    private fun String.parseObject(): JsonObject = kotlinx.serialization.json.Json.parseToJsonElement(this).jsonObject

    private fun post(r: Runnable) {
        try {
            callbackExecutor.execute(r)
        } catch (_: RejectedExecutionException) {
            // Executor shut down by the app: nobody wants the callback any more.
        }
    }

    private inner class Op(val onError: Consumer<HalException>) : Cancellable {
        private val done = AtomicBoolean(false)
        var job: Job? = null
        override val isDone: Boolean get() = done.get()

        override fun cancel() {
            if (done.compareAndSet(false, true)) {
                ops.remove(this)
                job?.cancel()
            }
        }

        /** Delivers at most once across success, failure, cancel and close. */
        fun finish(deliver: () -> Unit) {
            if (done.compareAndSet(false, true)) {
                ops.remove(this)
                job?.cancel()
                post { deliver() }
            }
        }
    }

    private fun <T> launchOp(onSuccess: Consumer<T>, onError: Consumer<HalException>, block: suspend () -> T): Cancellable {
        val op = Op(onError)
        if (closed.get()) {
            op.finish { onError.accept(HalDisposedException()) }
            return op
        }
        ops.add(op)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val r = block()
                op.finish { onSuccess.accept(r) }
            } catch (e: CancellationException) {
                // Cancelled by cancel()/close() (already finished then) or by an outside scope cancellation.
                op.finish { onError.accept(HalCancelledException(cause = e)) }
                throw e
            } catch (e: Throwable) {
                val he = e.toHalException()
                op.finish { onError.accept(he) }
            }
        }
        op.job = job
        job.start()
        // close() may have swept the set between the check and the add.
        if (closed.get()) op.finish { onError.accept(HalDisposedException()) }
        return op
    }

    private inner class Registration : Subscription {
        private val flag = AtomicBoolean(false)
        var job: Job? = null
        override val isClosed: Boolean get() = flag.get()

        override fun close() {
            if (flag.compareAndSet(false, true)) {
                registrations.remove(this)
                job?.cancel()
            }
        }

        fun deliver(action: Runnable) = post { if (!flag.get()) action.run() }
    }

    private fun <T> listen(listener: Consumer<T>, onError: Consumer<HalException>?, source: () -> Flow<T>): Subscription {
        val reg = Registration()
        if (closed.get()) {
            reg.close()
            if (onError != null) post { onError.accept(HalDisposedException()) }
            return reg
        }
        registrations.add(reg)
        reg.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                source().collect { v -> reg.deliver { listener.accept(v) } }
                reg.close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val he = e.toHalException()
                post {
                    if (!reg.isClosed) onError?.accept(he)
                    reg.close()
                }
            }
        }
        reg.job!!.start()
        if (closed.get()) reg.close()
        return reg
    }

    companion object {
        private const val METHOD_DESCRIBE = "system.describe"
        private const val METHOD_STATUS = "system.status"

        /** Starts building a client; [context] is only used to find the application context. */
        @JvmStatic
        fun builder(context: Context): HalClientBuilder = HalClientBuilder(context)
    }
}

internal fun Throwable.toHalException(): HalException = when (this) {
    is HalException -> this
    is CancellationException -> HalCancelledException(cause = this)
    else -> CommandFailedException("internal_error", message ?: javaClass.simpleName, null, this)
}
