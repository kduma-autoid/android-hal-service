package dev.duma.android.hal.service.e2e

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import androidx.room.Room
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.PluginExposure
import dev.duma.android.hal.client.provider.HostedPluginInstance
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoBetaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface
import dev.duma.android.hal.service.auth.AuthManager
import dev.duma.android.hal.service.auth.GrantDecision
import dev.duma.android.hal.service.auth.ServiceKeyVerifier
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.auth.TokenManager
import dev.duma.android.hal.service.config.BroadcastConfig
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.ImplementationPreferenceConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import dev.duma.android.hal.service.core.ServiceCommandHandler
import dev.duma.android.hal.service.core.TransportBootstrap
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.transport.aidl.AidlTransport
import dev.duma.android.hal.transport.core.TransportConfig
import dev.duma.android.hal.transport.core.TransportRegistry
import dev.duma.android.hal.transport.ktor.core.KtorServerManager
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.robolectric.Shadows.shadowOf
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/** Build numbers the example flavours and the beta bundle declare in their manifests (merged manifests, debug). */
internal object Builds {
    val POS_ALPHA = PluginBuildInfo(20, "0.0.17", "plugin-generic-demo-lib")
    val NEXT_ALPHA = PluginBuildInfo(1020, "0.0.17-build1020", "plugin-generic-demo-lib")
    val NEXT_ALPHA_UPDATED = PluginBuildInfo(2020, "0.0.18-build2020", "plugin-generic-demo-lib")
    val DEFINER = PluginBuildInfo(20, "0.0.17", "plugin-generic-demo-lib")
    val BETA = PluginBuildInfo(20, "0.0.17", "plugin-generic-demo-lib")
}

/** Lifecycle counters of one plugin instance: how many times the host initialized / disposed it. */
internal class Stats {
    val created = AtomicInteger()
    val inits = AtomicInteger()
    val disposes = AtomicInteger()

    /** Initialize generations alive right now. */
    val live: Int get() = inits.get() - disposes.get()
}

/**
 * The build number is changed by delegation ([DemoAlphaPlugin] is final), exactly as the example app's
 * `FlavorProfile` and the beta bundle do; [stats] additionally counts initialize/dispose.
 */
internal class Versioned(
    private val delegate: HalPlugin,
    override val buildInfo: PluginBuildInfo?,
    private val stats: Stats? = null,
) : HalPlugin by delegate {
    init { stats?.created?.incrementAndGet() }
    override fun initialize(pluginContext: PluginContext) {
        stats?.inits?.incrementAndGet()
        delegate.initialize(pluginContext)
    }
    override fun dispose() {
        stats?.disposes?.incrementAndGet()
        delegate.dispose()
    }
}

/**
 * The POS app's Application: package name of the example app, everything else (package manager, binding,
 * broadcasts) the process' Robolectric application. The embedded host resolves its provider slots from the package
 * manager by this package name, so the real `HalEmbeddedPlugins.install` runs unchanged.
 */
internal class PosApplication(real: Application) : Application() {
    init { attachBaseContext(real) }
    override fun getPackageName(): String = Pkg.POS
    override fun getApplicationContext(): Context = this
}

/**
 * The world of plan 18.4 inside one JVM: the packages ([FakePackages]), the POS app with its real embedded host, and
 * HAL Service's object graph ([installHal]/[uninstallHal]).
 *
 * HAL is composed exactly as `HalService.onCreate` does it (the numbered steps below are its comments), because the
 * real service cannot boot here: it needs the grant UI, the on-disk token database and the developer-portal key. What
 * differs: an in-memory token database, a grant that is always `AllowPermanent`, a mocked service-key verifier, no
 * foreground notification, and NO built-in plugins (a stable HAL gets the demo contract from the apps; registering
 * the demo providers as built-ins would defeat the "external beats app-embedded" ranking of plan section 6).
 *
 * Auth wiring: the [ServiceKeyVerifier] is a relaxed mock (every service-key check passes) and consent is always
 * allow. So this suite proves token issue/sharing/identity across transports, NOT denial, grant timeout or the grant
 * queue; those paths are covered by the auth unit tests.
 */
internal class E2EWorld(val app: Application) {
    val packages = FakePackages(app)
    val pos = PosApplication(app)
    val halComponent = ComponentName(Pkg.HAL, "dev.duma.android.hal.service.service.HalService")

    /** Counters of the POS app's single `demo.alpha` instance. */
    val posAlpha = Stats()

    private val slot0 = "dev.duma.android.hal.client.provider.HalPluginSlot0"
    private val slot1 = "dev.duma.android.hal.client.provider.HalPluginSlot1"
    val posAlphaComponent = ComponentName(Pkg.POS, slot0)
    val posNextAlphaComponent = ComponentName(Pkg.POS_NEXT, slot0)
    val posSourceId: String = posAlphaComponent.flattenToShortString()
    val posNextSourceId: String = posNextAlphaComponent.flattenToShortString()
    val betaComponent = ComponentName(Pkg.BETA, "${Pkg.BETA}.DemoBetaService")
    val betaSourceId: String = betaComponent.flattenToShortString()

    /** The wrappers the POS slots serve, so a test can look at what HAL holds. */
    private val posWrappers = ArrayList<PluginServiceWrapper>()

    // --------------------------------------------------------------------------------------------- the apps

    /** The POS app (plan step 1): manifest slots, then the real embedded host with Alpha (build 20) and the definer. */
    fun installPos() {
        // The host resolves its slots from the manifest when it is installed, so the manifest comes first; the slots'
        // binders (which need the host) are routed right after.
        packages.installApp(Pkg.POS, posServices(placeholder = true), broadcast = false)
        HalEmbeddedPlugins.install(pos) {
            register(factory = { Versioned(DemoAlphaPlugin(), Builds.POS_ALPHA, posAlpha) }, exposure = PluginExposure.SHARED)
            register(factory = { Versioned(DemoInterface(), Builds.DEFINER) }, exposure = PluginExposure.SHARED)
        }
        packages.installApp(Pkg.POS, posServices(placeholder = false), linuxUid = POS_UID, broadcast = false)
    }

    /** The POS package installed again with its slots (after [FakePackages.uninstall] of it, HAL side only). */
    fun reinstallPos() {
        packages.installApp(Pkg.POS, posServices(placeholder = false), linuxUid = POS_UID)
    }

    /** What HAL Service sees of the POS slots: the hosted wrapper, as `HalSharedPluginService.onBind` builds it. */
    private fun posServices(placeholder: Boolean): List<FakeService> {
        val alphaMeta = slotMeta("demo.alpha", Builds.POS_ALPHA, "Demo Alpha (uppercase)", appEmbedded = true)
        val definerMeta = slotMeta("interface.demo", Builds.DEFINER, "Demo interface (definer)", appEmbedded = true)
        if (placeholder) {
            return listOf(
                FakeService(posAlphaComponent, ACTION_HARDWARE_PLUGIN, alphaMeta, android.os.Binder()),
                FakeService(ComponentName(Pkg.POS, slot1), ACTION_HARDWARE_PLUGIN, definerMeta, android.os.Binder()),
            )
        }
        posWrappers.clear()
        val access = HalEmbeddedPlugins.hostedAccess!!
        fun slot(component: ComponentName, id: String, meta: Map<String, Any>): FakeService {
            val wrapper = PluginServiceWrapper(HostedPluginInstance(access, id), pos)
            posWrappers += wrapper
            return FakeService(component, ACTION_HARDWARE_PLUGIN, meta, wrapper, onUnbind = { wrapper.release() })
        }
        return listOf(
            slot(posAlphaComponent, "demo.alpha", alphaMeta),
            slot(ComponentName(Pkg.POS, slot1), "interface.demo", definerMeta),
        )
    }

    /** The newer copy of Alpha (build 1020) in another app (plan step 6), a plain provider service. */
    fun installPosNext(build: PluginBuildInfo = Builds.NEXT_ALPHA, replacing: Boolean = false, broadcast: Boolean = true) {
        packages.installApp(
            Pkg.POS_NEXT,
            listOf(
                standalone(posNextAlphaComponent, slotMeta("demo.alpha", build, "Demo Alpha (uppercase)", appEmbedded = true), DemoAlphaPlugin(), build, Pkg.POS_NEXT),
                standalone(ComponentName(Pkg.POS_NEXT, slot1), slotMeta("interface.demo", Builds.DEFINER, "Demo interface (definer)", appEmbedded = true), DemoInterface(), Builds.DEFINER, Pkg.POS_NEXT),
            ),
            linuxUid = POS_NEXT_UID, replacing = replacing, broadcast = broadcast,
        )
    }

    /**
     * The newer copy updated in place, with the broadcasts Android sends for an update: `PACKAGE_REMOVED` (replacing),
     * the new APK's services, `PACKAGE_ADDED` (replacing), `PACKAGE_REPLACED`.
     */
    fun updatePosNext(build: PluginBuildInfo) {
        packages.broadcast(android.content.Intent.ACTION_PACKAGE_REMOVED, Pkg.POS_NEXT, replacing = true)
        installPosNext(build, replacing = true, broadcast = false)
        packages.broadcast(android.content.Intent.ACTION_PACKAGE_ADDED, Pkg.POS_NEXT, replacing = true)
        packages.broadcast(android.content.Intent.ACTION_PACKAGE_REPLACED, Pkg.POS_NEXT, replacing = true)
    }

    /** The independent bundle (plan step 9): `demo.beta` and the definer as EXTERNAL services of one APK. */
    fun installBetaBundle() {
        val betaMeta = slotMeta("demo.beta", Builds.BETA, "Demo Beta (reverse)", appEmbedded = false)
        val definerMeta = slotMeta("interface.demo", Builds.BETA, "Demo interface (definer)", appEmbedded = false)
        packages.installApp(
            Pkg.BETA,
            listOf(
                standalone(betaComponent, betaMeta, DemoBetaPlugin(), Builds.BETA, Pkg.BETA),
                standalone(ComponentName(Pkg.BETA, "${Pkg.BETA}.DemoInterfaceService"), definerMeta, DemoInterface(), Builds.BETA, Pkg.BETA),
            ),
            linuxUid = BETA_UID,
        )
    }

    private fun standalone(component: ComponentName, meta: Map<String, Any>, plugin: HalPlugin, build: PluginBuildInfo, pkg: String): FakeService {
        val wrapper = PluginServiceWrapper(Versioned(plugin, build), app)
        return FakeService(component, ACTION_HARDWARE_PLUGIN, meta, wrapper, onUnbind = { wrapper.release() })
    }

    private fun slotMeta(pluginId: String, build: PluginBuildInfo, label: String, appEmbedded: Boolean): Map<String, Any> =
        LinkedHashMap<String, Any>().apply {
            put("plugin.id", pluginId)
            if (appEmbedded) put("plugin.source", "app_embedded")
            put("plugin.version", 1)
            put("plugin.build.versionCode", build.versionCode.toInt())
            put("plugin.build.versionName", build.versionName!!)
            put("plugin.label", label)
        }

    // --------------------------------------------------------------------------------------------- HAL

    lateinit var registry: PluginRegistry
        private set
    lateinit var eventBus: EventBus
        private set
    lateinit var transportRegistry: TransportRegistry
        private set
    lateinit var aidl: AidlTransport
        private set
    lateinit var authManager: AuthManager
        private set
    private lateinit var db: TokenDatabase
    private lateinit var ktor: KtorServerManager
    private lateinit var halScope: CoroutineScope
    private lateinit var halContext: HalContext

    private lateinit var halBinder: android.os.IBinder

    /** The HAL service as one given app sees it: sessions it opens carry that app's uid. */
    fun serviceAs(uid: Int): android.os.IBinder = UidAwareService(
        dev.duma.android.hal.client.contract.IHalService.Stub.asInterface(aidl.binder)
    ) { uid }

    /** Port of HAL's HTTP/WebSocket server, fresh per [installHal] (a stopped server frees its socket asynchronously). */
    var port: Int = 0
        private set
    var halUp = false
        private set

    val tokenDao get() = db.tokenDao()

    /** The token store HAL authenticates against; tests read it to prove revocation or sharing. */
    lateinit var tokenManager: TokenManager
        private set

    /** Installs HAL Service (plan step 3): the package, its bind route, its graph, then the package broadcast. */
    fun installHal(afterDiscovery: () -> Unit = {}) {
        check(!halUp) { "HAL is already installed" }
        port = ServerSocket(0).use { it.localPort }
        halContext = HalContext(app, packages)

        // HalService.onCreate, 1-2: Room database (in memory) and auth.
        db = Room.inMemoryDatabaseBuilder(app, TokenDatabase::class.java).allowMainThreadQueries().build()
        tokenManager = TokenManager(db.tokenDao())
        authManager = AuthManager(
            tokenManager, mockk<ServiceKeyVerifier>(relaxed = true),
            showGrantDialog = { _, _ -> GrantDecision.AllowPermanent },
        )
        // 3. EventBus
        eventBus = EventBus()
        // 4. PluginRegistry (with the same preference configs the service uses)
        registry = PluginRegistry()
        registry.implementationPreferenceConfig = ImplementationPreferenceConfig(app)
        // 5/7 (built-in plugins): none, see the class comment.
        // 6. Discover external plugins and keep discovering as apps change.
        registry.discoverExternal(halContext)
        registry.watchPackages(halContext)
        // (a seam for the test: discovery has inspected the candidates, nothing has been initialized yet)
        afterDiscovery()
        // 8. Initialize all plugins.
        registry.initializeAll(app, eventBus)
        // 9-10. Ktor, configs, transport config (loopback, the fresh port).
        ktor = KtorServerManager()
        val experimentalConfig = ExperimentalConfig(app)
        val broadcastConfig = BroadcastConfig(app)
        registry.interfacePreferenceConfig = InterfacePreferenceConfig(app)
        registry.experimentalConfig = experimentalConfig
        val config = TransportConfig(
            port = port, host = "127.0.0.1", context = app,
            enabledBroadcastEvents = broadcastConfig.getEnabledEvents(),
            broadcastEventFilter = { broadcastConfig.isEventEnabled(it) },
            ktorServerManager = ktor,
        )
        // 11. TransportBootstrap -> TransportRegistry (the compiled-in transports, by reflection).
        transportRegistry = TransportRegistry()
        TransportBootstrap().registerTransports(transportRegistry)
        // 12. ServiceCommandHandler
        val handler = ServiceCommandHandler(
            authManager = authManager, tokenManager = tokenManager, pluginRegistry = registry,
            transportRegistry = transportRegistry, experimentalConfig = experimentalConfig,
            versionName = "0.0.17", versionCode = 20,
        )
        // 13-14. Start the transports, then the server.
        transportRegistry.startAll(handler, config)
        if (ktor.hasModules) startServer()
        // 15. Bridge: EventBus.events -> TransportRegistry.pushEvent (on Main, like the service).
        halScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        halScope.launch {
            eventBus.events.collect { transportRegistry.pushEvent(it.eventName, it.jsonData, it.sourcePluginId, it.sourceId, it.buildVersionCode) }
        }
        // 16. The bindable transport's binder is what `onBind` returns.
        aidl = transportRegistry.getCommandTransports().filterIsInstance<AidlTransport>().single()

        halUp = true
        // The package: the service resolves by the SDK's action, binds route to the AIDL binder.
        // (each app's context gives it its own uid-bound facade, see AppContext)
        halBinder = aidl.binder
        val halService = FakeService(halComponent, ACTION_HAL_SERVICE, emptyMap(), halBinder)
        packages.installApp(Pkg.HAL, listOf(halService), broadcast = false)
        shadowOf(Looper.getMainLooper()).idle()
        packages.broadcast(android.content.Intent.ACTION_PACKAGE_ADDED, Pkg.HAL)
    }

    /**
     * Uninstalls HAL (plan step 15): the package disappears, the process ends (`HalService.onDestroy`: transports stop,
     * sessions end, server stops, bindings are let go), then the removal broadcast. A dead process would not say
     * goodbye to its sessions; here the transport's own shutdown notice stands in for the binder death.
     */
    fun uninstallHal() {
        check(halUp) { "HAL is not installed" }
        packages.uninstall(Pkg.HAL, broadcast = false)
        stopHalGraph()
        packages.broadcast(android.content.Intent.ACTION_PACKAGE_REMOVED, Pkg.HAL)
    }

    /**
     * Another process may take the port between "find a free port" and the bind. [KtorServerManager.start] already
     * retries the same port for a socket that is still closing; a port someone else holds needs a fresh one (the port
     * is only read back through [port], by the clients).
     */
    private fun startServer() {
        var attempt = 1
        while (true) {
            try {
                ktor.start(port, "127.0.0.1")
                return
            } catch (e: java.net.BindException) {
                if (attempt++ == 3) throw e
                port = ServerSocket(0).use { it.localPort }
            }
        }
    }

    private fun stopHalGraph() {
        if (!halUp) return
        halUp = false
        // HalService.onDestroy
        authManager.close()
        transportRegistry.stopAll()
        ktor.stop()
        registry.disconnectAll(halContext)
        halScope.cancel()
        db.close()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Open AIDL sessions in HAL (the transport keeps them in a private set; this is a test-only read of it). */
    fun aidlSessionCount(): Int = sessionsOf(aidl).size

    /** Open WebSocket sessions in HAL's WsTransport (same kind of read). */
    fun wsSessionCount(): Int = sessionsOf(transportRegistry.getCommandTransports().first { it.transportId == "ws" }).size

    private fun sessionsOf(transport: Any): Collection<*> {
        val f = transport.javaClass.getDeclaredField("sessions").apply { isAccessible = true }
        return when (val v = f.get(transport)) {
            is Map<*, *> -> v.keys
            is Collection<*> -> v
            else -> error("unexpected sessions field: $v")
        }
    }

    /** `@After`: everything the scenario started, and the process-wide singletons it touched. */
    fun tearDown() {
        stopHalGraph()
        shadowOf(Looper.getMainLooper()).idle()
        resetEmbeddedSingletons()
    }

    companion object {
        const val POS_UID = 10_101
        const val CLIENT_UID = 10_102
        const val POS_NEXT_UID = 10_103
        const val BETA_UID = 10_104

        /**
         * `HalEmbeddedPlugins` and `HalRuntimeRegistry` are process-wide and the first install wins, but Robolectric
         * keeps the classes across tests of a sandbox: without this the second test would meet the first one's host.
         * (`HalEmbeddedPlugins.resetForTesting` is internal to its module.)
         */
        fun resetEmbeddedSingletons() {
            HalEmbeddedPlugins.host?.releaseLocalLeases()
            val field = HalEmbeddedPlugins::class.java.getDeclaredField("installed")
            field.isAccessible = true
            field.set(HalEmbeddedPlugins, null)
            HalRuntimeRegistry.localRuntime = null
        }
    }
}
