package dev.duma.android.hal.client

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.duma.android.hal.client.aidl.AidlRemoteConnection
import dev.duma.android.hal.client.core.CommandRouter
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.client.core.InMemoryTokenStore
import dev.duma.android.hal.client.core.LocalOnlyRouter
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteOnlyRouter
import dev.duma.android.hal.client.core.ServiceKeyProvider
import dev.duma.android.hal.client.core.TokenStore
import dev.duma.android.hal.client.routing.HybridRouter
import dev.duma.android.hal.client.routing.OwnershipCoordinator
import dev.duma.android.hal.routing.LocalRouteTable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.Executor

/**
 * Configures a [HalClient]; obtain it from [HalClient.builder]. Setters may be called in any order; the last
 * call of a setter wins (`serviceKey` and `serviceKeyProvider` replace each other). [build] validates and
 * throws [IllegalArgumentException] (bad value) or [IllegalStateException] (inconsistent combination).
 */
class HalClientBuilder internal constructor(context: Context) {
    private val appContext: Context = context.applicationContext ?: context
    private var clientId: String? = null
    private var permissions: List<String> = emptyList()
    private var serviceKey: ServiceKeyProvider? = null
    private var token: String? = null
    private var tokenStore: TokenStore? = null
    private var autoRequestToken = false
    private var commandTimeoutMs = DEFAULT.commandTimeoutMs
    private var tokenRequestTimeoutMs = DEFAULT.tokenRequestTimeoutMs
    private var maxReconnectDelayMs = DEFAULT.maxReconnectDelayMs
    private var callbackExecutor: Executor? = null
    private var mode = HalMode.AUTO
    private var servicePackage = DEFAULT.servicePackage
    private var serviceAction = DEFAULT.serviceAction
    private val exactRoutes = LinkedHashMap<String, String>()
    private val prefixRoutes = LinkedHashMap<String, String>()

    internal var remoteConnectionFactory: ((Context, HalClientConfig) -> RemoteConnection)? = null

    /**
     * For tests and tools only: replaces the AIDL connection to HAL Service with [factory]'s result (called by
     * [build] when the mode uses HAL; never for [HalMode.LOCAL_ONLY]). Not part of the stable API.
     */
    @InternalHalApi
    fun remoteConnectionFactory(factory: (Context, HalClientConfig) -> RemoteConnection) = apply {
        remoteConnectionFactory = factory
    }

    /** Identifies this app towards HAL Service (required). */
    fun clientId(id: String) = apply { clientId = id }

    /** Permissions asked for by the consent dialog; none means "whatever the user grants". */
    fun requestedPermissions(vararg permissions: String) = apply { this.permissions = permissions.toList() }

    fun requestedPermissions(permissions: Collection<String>) = apply { this.permissions = permissions.toList() }

    /** A fixed service key used to obtain tokens without the consent dialog. Prefer [serviceKeyProvider] for short-lived keys. */
    fun serviceKey(key: String) = apply { serviceKey = ServiceKeyProvider { key } }

    /** Called for every token request, so renewal never presents an expired key. */
    fun serviceKeyProvider(provider: ServiceKeyProvider) = apply { serviceKey = provider }

    /** An already issued token, validated lazily with the first session. */
    fun token(token: String) = apply { this.token = token }

    /** Where the token persists; default is memory, bound to the client. */
    fun tokenStore(store: TokenStore) = apply { tokenStore = store }

    /** Show the consent dialog automatically when an operation needs a token and none is available. Off by default. */
    fun autoRequestToken(enabled: Boolean) = apply { autoRequestToken = enabled }

    /** Timeout of one command in milliseconds (default 30 000). */
    fun commandTimeout(ms: Long) = apply { commandTimeoutMs = ms }

    /** Timeout of a token request, which includes the user's consent (default 75 000). */
    fun tokenRequestTimeout(ms: Long) = apply { tokenRequestTimeoutMs = ms }

    /** Upper bound of the reconnect backoff (default 30 000). */
    fun maxReconnectDelay(ms: Long) = apply { maxReconnectDelayMs = ms }

    /** Executor of all Java-style callbacks; default posts to the main thread. */
    fun callbackExecutor(executor: Executor) = apply { callbackExecutor = executor }

    /**
     * Always runs [method] in-process on plugin [pluginId], even online (a private route). Only meaningful
     * with [HalMode.AUTO] and an installed embedded runtime; ignored when none exists, rejected by [build]
     * for the other modes.
     */
    fun localRoute(method: String, pluginId: String) = apply {
        require(method.isNotBlank()) { "localRoute: method must not be blank" }
        require(pluginId.isNotBlank()) { "localRoute: pluginId must not be blank" }
        exactRoutes[method] = pluginId
    }

    /** Like [localRoute] for every method below [prefix] (`prefix` itself and `prefix.*`). */
    fun localRoutePrefix(prefix: String, pluginId: String) = apply {
        require(prefix.isNotBlank()) { "localRoutePrefix: prefix must not be blank" }
        require(pluginId.isNotBlank()) { "localRoutePrefix: pluginId must not be blank" }
        prefixRoutes[prefix] = pluginId
    }

    /**
     * Composition of the client (default [HalMode.AUTO]). The embedded runtime is looked up once, in [build]:
     * a runtime installed afterwards is never picked up by an already built client, so install the embedded
     * host (`HalEmbeddedPlugins.install`) in `Application.onCreate` before building clients.
     */
    fun mode(mode: HalMode) = apply { this.mode = mode }

    /** Advanced: package of HAL Service (default `dev.duma.android.hal.service`). */
    fun servicePackage(pkg: String) = apply { servicePackage = pkg }

    /** Advanced: bind action of HAL Service (default `dev.duma.hal.HAL_SERVICE`). */
    fun serviceAction(action: String) = apply { serviceAction = action }

    fun build(): HalClient {
        val id = clientId
        require(!id.isNullOrBlank()) { "clientId is required: call clientId(...) before build()" }
        require(commandTimeoutMs > 0) { "commandTimeout must be positive, was $commandTimeoutMs" }
        require(tokenRequestTimeoutMs > 0) { "tokenRequestTimeout must be positive, was $tokenRequestTimeoutMs" }
        require(maxReconnectDelayMs > 0) { "maxReconnectDelay must be positive, was $maxReconnectDelayMs" }
        require(servicePackage.isNotBlank()) { "servicePackage must not be blank" }
        require(serviceAction.isNotBlank()) { "serviceAction must not be blank" }
        require(permissions.none { it.isBlank() }) { "requestedPermissions must not contain blank entries" }
        require(token?.isNotBlank() != false) { "token must not be blank" }
        val hasRoutes = exactRoutes.isNotEmpty() || prefixRoutes.isNotEmpty()
        check(!hasRoutes || mode == HalMode.AUTO) {
            "localRoute/localRoutePrefix only apply to HalMode.AUTO, but the mode is $mode"
        }

        val installed = HalRuntimeRegistry.localRuntime
        val config = HalClientConfig(
            clientId = id,
            requestedPermissions = permissions,
            serviceKey = serviceKey,
            initialToken = token,
            tokenStore = tokenStore ?: InMemoryTokenStore(),
            autoRequestToken = autoRequestToken,
            commandTimeoutMs = commandTimeoutMs,
            tokenRequestTimeoutMs = tokenRequestTimeoutMs,
            maxReconnectDelayMs = maxReconnectDelayMs,
            servicePackage = servicePackage,
            serviceAction = serviceAction,
        )

        val remote: RemoteConnection
        val router: CommandRouter
        val runtime: LocalPluginRuntime?
        when (mode) {
            HalMode.AUTO -> {
                remote = newRemote(config)
                runtime = installed
                router = if (installed != null) HybridRouter(LocalRouteTable(exactRoutes, prefixRoutes)) else RemoteOnlyRouter
            }
            HalMode.REMOTE_ONLY -> {
                remote = newRemote(config)
                runtime = null
                router = RemoteOnlyRouter
            }
            HalMode.LOCAL_ONLY -> {
                checkNotNull(installed) {
                    "HalMode.LOCAL_ONLY needs an embedded plugin runtime: call HalEmbeddedPlugins.install(...) " +
                        "(hal-client-embedded) in Application.onCreate before building the client"
                }
                remote = UnavailableRemoteConnection
                runtime = installed
                router = LocalOnlyRouter
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = try {
            HalEngine(config, remote, runtime, router, scope)
        } catch (e: Throwable) {
            runCatching { remote.dispose() }
            throw e
        }
        val modeNow = mode
        return HalClient(
            engine = engine,
            router = router,
            localRuntime = runtime,
            callbackExecutor = callbackExecutor ?: mainThreadExecutor(),
            scope = scope,
            mode = modeNow,
            startOwnership = { s -> if (modeNow == HalMode.AUTO && runtime != null) OwnershipCoordinator(engine, runtime).start(s) else null },
        )
    }

    private fun newRemote(config: HalClientConfig): RemoteConnection =
        remoteConnectionFactory?.invoke(appContext, config) ?: AidlRemoteConnection(appContext, config)

    private fun mainThreadExecutor(): Executor {
        val handler = Handler(Looper.getMainLooper())
        return Executor { handler.post(it) }
    }

    private companion object {
        val DEFAULT = HalClientConfig(clientId = "")
    }
}
