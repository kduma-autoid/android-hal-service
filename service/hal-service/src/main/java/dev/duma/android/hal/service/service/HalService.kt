package dev.duma.android.hal.service.service

import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.R
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.RSAKey
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.service.auth.AuthManager
import dev.duma.android.hal.service.auth.ConsentBudget
import dev.duma.android.hal.service.auth.awaitDecision
import dev.duma.android.hal.service.auth.ServiceKeyVerifier
import dev.duma.android.hal.service.auth.DeviceKeyManager
import dev.duma.android.hal.service.auth.GrantDecision
import dev.duma.android.hal.service.auth.GrantOverlayDialog
import dev.duma.android.hal.service.auth.GrantOverlayFallback
import dev.duma.android.hal.service.auth.GrantOverlayWindow
import dev.duma.android.hal.service.auth.GrantPermissionActivity
import dev.duma.android.hal.service.auth.PendingGrants
import dev.duma.android.hal.service.ui.grant.GrantRequestInputFactory
import dev.duma.android.hal.service.ui.grant.GrantRequestMapper
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.auth.TokenDao
import dev.duma.android.hal.service.auth.TokenManager
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.config.BroadcastConfig
import dev.duma.android.hal.service.config.SuperPermissionConfig
import dev.duma.android.hal.service.auth.AccessRequestLog
import dev.duma.android.hal.service.auth.GrantChannel
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.ImplementationPreferenceConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import dev.duma.android.hal.service.config.ServerConfig
import dev.duma.android.hal.service.core.ServiceCommandHandler
import dev.duma.android.hal.service.core.TransportBootstrap
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.transport.core.TransportConfig
import dev.duma.android.hal.transport.core.BindableTransport
import dev.duma.android.hal.transport.core.TransportRegistry
import dev.duma.android.hal.transport.ktor.core.KtorServerManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import dev.duma.android.hal.service.surface.HalSurfaces
import kotlinx.coroutines.launch
import android.provider.Settings

/**
 * Main foreground service that bootstraps and manages the HAL system.
 * Initializes auth, plugins, transports, and the Ktor server in the correct order
 * per spec/ktor-coordination.md. Bridges EventBus to TransportRegistry for event delivery.
 */
class HalService : Service() {

    companion object {
        private const val TAG = "HalService"
        private const val OVERLAY_TAG = "GrantOverlay"
        private const val GRANT_NOTIFICATION_ID = HalNotifications.GRANT_NOTIFICATION_ID
        /** How long a permission dialog waits for an answer. Clients wait a bit longer for the token. */
        const val GRANT_DIALOG_TIMEOUT_MS = 60_000L
        const val PORT = 8400

        /** While running, the tile and widgets are re-read this often (cheap catch-all for "needs attention" changes). */
        private const val SURFACE_REFRESH_MS = 5 * 60_000L

        /** Intent action (sent by the notification's Stop button) that stops the service as the user's choice. */
        const val ACTION_STOP = "dev.duma.android.hal.service.ACTION_STOP"

        var isServiceRunning: Boolean = false
            private set
        var transportRegistry: TransportRegistry? = null
            private set
        var pluginRegistry: PluginRegistry? = null
            private set
        var tokenDao: TokenDao? = null
            private set
        var broadcastConfig: BroadcastConfig? = null
            private set
        var experimentalConfig: ExperimentalConfig? = null
            private set
        var interfacePreferenceConfig: InterfacePreferenceConfig? = null
            private set
        var serverConfig: ServerConfig? = null
            private set

        /** The address/port the server was actually bound to at startup (for the dashboard). */
        var boundHost: String = "127.0.0.1"
            private set
        var boundPort: Int = PORT
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var transportRegistry: TransportRegistry
    private lateinit var pluginRegistry: PluginRegistry
    private lateinit var ktorServerManager: KtorServerManager
    private var aidlBinder: IBinder? = null
    private lateinit var stopLog: ServiceStopLog
    private var authManager: AuthManager? = null

    /** Compose overlay window when not known to fail here, otherwise (or on any failure) the platform dialog. */
    private fun showOverlay(
        clientId: String, packageName: String?, origin: String?, permissions: List<String>?,
        deferred: CompletableDeferred<GrantDecision>, deadline: Long,
    ): () -> Unit {
        if (GrantOverlayFallback.legacyForced(this)) {
            Log.i(OVERLAY_TAG, "Legacy overlay dialog (Compose window failed earlier: ${GrantOverlayFallback.failure(this)})")
        } else {
            try {
                val dismiss = GrantOverlayWindow.show(this, clientId, packageName, origin, permissions, deferred, deadline)
                Log.i(OVERLAY_TAG, "Compose overlay window used")
                return dismiss
            } catch (t: Throwable) {
                Log.e(OVERLAY_TAG, "Compose overlay window failed, falling back to the legacy dialog", t)
                GrantOverlayFallback.record(this, "${t.javaClass.simpleName}: ${t.message}")
            }
        }
        Log.i(OVERLAY_TAG, "Legacy overlay dialog used")
        return GrantOverlayDialog.show(this, clientId, packageName, origin, permissions, deferred, deadline)
    }

    /** onCreate gave up (the server could not bind): the service is stopping itself and must not be restarted. */
    private var startupFailed = false

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "HAL Service starting...")

        // Why the service last stopped (improvement #2): classify what a previous process left behind,
        // then mark this one as running and record a crash of it should it happen.
        stopLog = ServiceStopLog.of(this)
        stopLog.resolveDirtyExit()
        stopLog.markStarted()
        ServiceStopLog.installCrashRecorder(this)

        // 1. Room database
        // One instance per process, shared with the UI (Room's change flows only see writes of the same instance).
        val db = TokenDatabase.get(applicationContext)
        // The request history is pruned when a request is recorded; apply the retention limits at start too, so
        // a quiet device does not keep entries past their age (client names) across restarts.
        scope.launch(Dispatchers.IO) {
            try {
                AccessRequestLog(db.accessRequestDao()).prune()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not prune the access request history", e)
            }
        }

        // 2. Auth
        val tokenManager = TokenManager(db.tokenDao())
        val jwkJson = resources.openRawResource(R.raw.developer_portal_public_key)
            .bufferedReader().use { it.readText() }
        val verifier = ServiceKeyVerifier(RSASSAVerifier(RSAKey.parse(jwkJson)))
        val deviceKeyManager = DeviceKeyManager(
            getSharedPreferences("hal_device_key", MODE_PRIVATE)
        )
        deviceKeyManager.getOrCreateSecret()
        val serviceContext = this
        val superPermissions = SuperPermissionConfig(applicationContext)
        val authManager = AuthManager(
            tokenManager, verifier,
            deviceKeyVerifier = {
                if (!deviceKeyManager.isEnabled()) null
                else ServiceKeyVerifier(MACVerifier(deviceKeyManager.getOrCreateSecret()), requiredIssuer = "device-key")
            },
            showGrantDialog = { callerContext, request ->
            Log.i(TAG, "Grant dialog requested for clientId=${request.clientId}")
            val deferred = CompletableDeferred<GrantDecision>()
            var dismiss: () -> Unit = {}
            var usedNotification = false
            var grantId = -1L
            // The queue may have left the client less than the usual 60 s (AuthManager sets ConsentBudget).
            val dialogTimeoutMs = kotlin.coroutines.coroutineContext[ConsentBudget]?.timeoutMs ?: GRANT_DIALOG_TIMEOUT_MS
            val deadline = System.currentTimeMillis() + dialogTimeoutMs

            if (Settings.canDrawOverlays(serviceContext)) {
                // Primary: overlay dialog over any app
                Log.i(TAG, "Showing overlay dialog")
                dismiss = kotlinx.coroutines.withContext(Dispatchers.Main) {
                    showOverlay(request.clientId, callerContext.packageName, callerContext.origin, request.requestedPermissions, deferred, deadline)
                }
            } else {
                // Fallback: notification with PendingIntent to Activity
                Log.i(TAG, "No overlay permission, using notification fallback")
                // Per-request identity: the id travels in the activity intent and both notification
                // actions, so no other request can complete or dismiss this one.
                grantId = PendingGrants.register(deferred)
                GrantPermissionActivity.opened = false
                val activityIntent = Intent(serviceContext, GrantPermissionActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                    putExtra(GrantPermissionActivity.EXTRA_REQUEST_ID, grantId)
                    putExtra(GrantPermissionActivity.EXTRA_CLIENT_ID, request.clientId)
                    putExtra(GrantPermissionActivity.EXTRA_PACKAGE_NAME, callerContext.packageName)
                    putExtra(GrantPermissionActivity.EXTRA_ORIGIN, callerContext.origin)
                    putExtra(GrantPermissionActivity.EXTRA_REQUESTED_PERMISSIONS, request.requestedPermissions?.toTypedArray())
                    putExtra(GrantPermissionActivity.EXTRA_DEADLINE, deadline)
                }
                val uiState = GrantRequestMapper.map(
                    GrantRequestInputFactory.create(
                        serviceContext, request.clientId, callerContext.packageName, callerContext.origin,
                        request.requestedPermissions, deadline,
                    )
                )
                getSystemService(NotificationManager::class.java).notify(
                    GRANT_NOTIFICATION_ID, HalNotifications.grantRequest(serviceContext, activityIntent, uiState, deadline, grantId)
                )
                dismiss = {
                    GrantPermissionActivity.dismissPending(grantId)
                    getSystemService(NotificationManager::class.java).cancel(GRANT_NOTIFICATION_ID)
                }
                usedNotification = true
            }

            try {
                // An answer already given survives the client leaving at the same moment (see awaitDecision).
                awaitDecision(deferred, dialogTimeoutMs)
                    .also { if (it == GrantDecision.Timeout) Log.i(TAG, "Grant dialog timed out") }
            } finally {
                // Answered through the dialog, the notification's own button or not at all: the
                // notification has served its purpose in every case.
                if (usedNotification) {
                    PendingGrants.release(grantId)
                    getSystemService(NotificationManager::class.java).cancel(GRANT_NOTIFICATION_ID)
                }
                // Unanswered — timed out, or the requesting client went away (its request was
                // cancelled): don't leave a dialog behind that no longer leads anywhere.
                if (!deferred.isCompleted) {
                    deferred.cancel()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { dismiss() }
                }
            }
        },
            isSuperViaDialogAllowed = { superPermissions.isAllowedViaDialog() },
            requestLog = AccessRequestLog(db.accessRequestDao(), onRecorded = { HalSurfaces.refresh(serviceContext) }),
            grantChannel = {
                when {
                    Settings.canDrawOverlays(serviceContext) -> GrantChannel.Overlay
                    GrantPermissionActivity.opened -> GrantChannel.Activity
                    HalNotifications.grantNotificationsBlocked(serviceContext) -> GrantChannel.None
                    else -> GrantChannel.Notification
                }
            }
        )

        this.authManager = authManager

        // 3. EventBus
        val eventBus = EventBus()

        // 4. PluginRegistry
        pluginRegistry = PluginRegistry()
        pluginRegistry.permissions = DevicePermissions.start(applicationContext, pluginRegistry)
        // Before anything registers: the very first selection of every plugin already honours the
        // implementation the user pinned.
        pluginRegistry.implementationPreferenceConfig = ImplementationPreferenceConfig(applicationContext)

        // 5. Register vendor-specific plugins (available only in sunmi flavor)
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.SunmiScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.ss2222.SunmiSs2222ScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.statuslight.SunmiStatusLightPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.nfc.SunmiNfcPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.card.SunmiCardPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.subscreen.SunmiSubScreenPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.docker.SunmiDockerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.device.SunmiTmsDevicePlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.led.SunmiTmsLedPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.software.SunmiTmsSoftwarePlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.system.SunmiTmsSystemPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.network.SunmiTmsNetworkPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.tms.kiosk.SunmiTmsKioskPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.printerx.manager.SunmiPrinterXManagerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.printerx.printer.SunmiPrinterXPrinterPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.printerx.drawer.SunmiPrinterXDrawerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.printerx.lcd.SunmiPrinterXLcdPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.rfid.SunmiRfidPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.inner.SunmiInnerScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.camera.SunmiCameraScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.legacycamera.SunmiLegacyCameraScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.sunmi.scanner.external.SunmiExternalScannerPlugin")
        // USB peripherals usable on any device flavour.
        tryRegisterPlugin("dev.duma.android.hal.plugins.msr605x.Msr605xPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.dymo.m10.DymoM10Plugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.newland.cem200.NewlandCem200ScannerPlugin")
        // Camera barcode scanners usable on any device with a camera.
        tryRegisterPlugin("dev.duma.android.hal.plugins.mlkit.scanner.camera.MlKitCameraScannerPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.zxingcpp.scanner.camera.ZxingCppCameraScannerPlugin")

        // 6. Discover external plugins (standalone bundle APKs), and keep discovering as apps change
        pluginRegistry.discoverExternal(this)
        pluginRegistry.watchPackages(this)

        // 7. Register generic plugins (always available)
        // Interface definers (register interface contracts; providers opt in via bindings).
        // `printer`/`scanner` replace the former GenericPrinterPlugin/GenericScannerPlugin wrappers.
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.LightInterface")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.PrinterInterface")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.BarcodeScannerInterface")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.MagneticCardReaderInterface")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.ScaleInterface")
        // Hardware-free demo interface + two providers, for exercising the interface layer without
        // hardware. Development builds only — the module is not on a stable APK's classpath, so these
        // reflective lookups simply find nothing there.
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.demo.DemoInterface")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin")
        tryRegisterPlugin("dev.duma.android.hal.plugins.generic.demo.DemoBetaPlugin")

        // 8. Initialize all plugins (PluginContext per plugin)
        pluginRegistry.initializeAll(applicationContext, eventBus)

        // 9. KtorServerManager
        ktorServerManager = KtorServerManager()

        // 10. ExperimentalConfig + ServerConfig + TransportConfig
        val experimentalConfig = ExperimentalConfig(applicationContext)
        val broadcastConfig = BroadcastConfig(applicationContext)
        val interfacePreferenceConfig = InterfacePreferenceConfig(applicationContext)
        pluginRegistry.interfacePreferenceConfig = interfacePreferenceConfig
        // The registry consults this when resolving interface providers: an experimental provider is
        // excluded until the user enables it (or the caller holds experimental access).
        pluginRegistry.experimentalConfig = experimentalConfig
        val serverConfig = ServerConfig(applicationContext)

        // Production binds localhost on the fixed port. Development builds default to the same
        // (localhost:8400) but honour the opt-in ServerConfig toggles (custom port, LAN access).
        val bindHost = if (BuildConfig.DEVELOPMENT) serverConfig.resolvedBindAddress() else "127.0.0.1"
        val bindPort = if (BuildConfig.DEVELOPMENT) serverConfig.resolvedPort() else PORT

        val config = TransportConfig(
            port = bindPort,
            host = bindHost,
            context = applicationContext,
            enabledBroadcastEvents = broadcastConfig.getEnabledEvents(),
            broadcastEventFilter = { broadcastConfig.isEventEnabled(it) },
            ktorServerManager = ktorServerManager
        )

        // 11. TransportBootstrap -> TransportRegistry
        transportRegistry = TransportRegistry()
        val bootstrap = TransportBootstrap()
        bootstrap.registerTransports(transportRegistry)

        // 12. ServiceCommandHandler
        val pkgInfo = try { packageManager.getPackageInfo(packageName, 0) } catch (_: Exception) { null }
        val commandHandler = ServiceCommandHandler(
            authManager = authManager,
            tokenManager = tokenManager,
            pluginRegistry = pluginRegistry,
            transportRegistry = transportRegistry,
            experimentalConfig = experimentalConfig,
            versionName = pkgInfo?.versionName,
            versionCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() }
        )

        // 13. Start all transports — each registers modules in KtorServerManager
        transportRegistry.startAll(commandHandler, config)

        // 14. Start Ktor server if any Ktor transports registered
        if (ktorServerManager.hasModules) {
            try {
                ktorServerManager.start(bindPort, bindHost)
            } catch (e: Exception) {
                // Typically a BindException (port taken). Rethrowing would kill the process and START_STICKY
                // would then restart it into the same failure, over and over. Record why (the Overview shows
                // it as "Stopped unexpectedly"), satisfy the foreground contract of the startForegroundService
                // call that created us (else Android throws a different crash), and stop ourselves cleanly.
                // isServiceRunning stays false; onDestroy tears down what was initialised so far.
                Log.e(TAG, "Ktor server failed to start on $bindHost:$bindPort", e)
                stopLog.recordStartupFailure(e)
                startupFailed = true
                runCatching { startForegroundNotification(bindHost, bindPort) }
                    .onFailure { Log.w(TAG, "Could not enter the foreground after the failed start", it) }
                // The Crashed state of the tile and widgets.
                runCatching { HalSurfaces.refresh(this) }
                stopSelf()
                return
            }
            Log.i(TAG, "Ktor server started on $bindHost:$bindPort")
        } else {
            Log.i(TAG, "No Ktor transports registered, skipping server start")
        }

        // 15. Bridge: EventBus.events -> TransportRegistry.pushEvent
        scope.launch {
            eventBus.events.collect { envelope ->
                transportRegistry.pushEvent(
                    envelope.eventName, envelope.jsonData, envelope.sourcePluginId,
                    envelope.sourceId, envelope.buildVersionCode
                )
            }
        }

        // 16. Store the bindable transport's binder (AIDL) for onBind
        aidlBinder = transportRegistry.getCommandTransports()
            .filterIsInstance<BindableTransport>()
            .firstOrNull()?.binder
        if (aidlBinder == null) Log.d(TAG, "AIDL transport not available")

        // 17. Clean expired tokens
        scope.launch(Dispatchers.IO) {
            tokenManager.cleanExpired()
        }

        // 18. Expose state for the UI
        Companion.transportRegistry = transportRegistry
        Companion.pluginRegistry = pluginRegistry
        Companion.tokenDao = db.tokenDao()
        Companion.broadcastConfig = broadcastConfig
        Companion.experimentalConfig = experimentalConfig
        Companion.interfacePreferenceConfig = interfacePreferenceConfig
        Companion.serverConfig = serverConfig
        Companion.boundHost = bindHost
        Companion.boundPort = bindPort
        Companion.isServiceRunning = true

        // 19. Foreground notification
        startForegroundNotification(bindHost, bindPort)

        // 20. Tile and widgets: push "running" now, then every few minutes (permissions change outside the app).
        runCatching { HalSurfaces.refresh(this) }
        scope.launch {
            while (true) {
                delay(SURFACE_REFRESH_MS)
                runCatching { HalSurfaces.refresh(this@HalService) }
            }
        }

        Log.i(TAG, "HAL Service started successfully")
    }

    override fun onBind(intent: Intent?): IBinder? {
        return aidlBinder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always consume the launcher's pending state, whatever the command is.
        val stopRequestedWhileStarting = HalServiceLauncher.onStarted()
        if (intent?.action == ACTION_STOP || stopRequestedWhileStarting) {
            // "Stop" in the notification, or a Stop that came before the service reached the foreground
            // (see HalServiceLauncher): same meaning as Stop in the app.
            stopLog.recordUserStop()
            stopSelf()
            return START_NOT_STICKY
        }
        // Self-heal: a start request reaching a service that is up while its running marker is gone (the tile or
        // widget then shows "stopped" and the user taps Start) puts the marker back instead of being a no-op.
        if (Companion.isServiceRunning && !stopLog.wasRunning()) {
            Log.w(TAG, "Running marker was missing while the service runs; restoring it")
            stopLog.markStarted()
            runCatching { HalSurfaces.refresh(this) }
        }
        return if (startupFailed) START_NOT_STICKY else START_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "HAL Service stopping...")
        val startedAt = SystemClock.elapsedRealtime()
        Companion.isServiceRunning = false
        Companion.transportRegistry = null
        Companion.pluginRegistry = null
        Companion.tokenDao = null
        Companion.broadcastConfig = null
        Companion.experimentalConfig = null
        Companion.interfacePreferenceConfig = null
        Companion.serverConfig = null
        // No consent dialog may outlive the service: queued requests are refused, the visible one dismissed.
        authManager?.close()
        // onCreate may have given up part way (failed bind), so some of these were never assigned.
        if (::transportRegistry.isInitialized) transportRegistry.stopAll()
        val transportsStoppedAt = SystemClock.elapsedRealtime()
        if (::ktorServerManager.isInitialized) ktorServerManager.stop()
        val serverStoppedAt = SystemClock.elapsedRealtime()
        if (::pluginRegistry.isInitialized) {
            DevicePermissions.close(applicationContext, pluginRegistry)
            pluginRegistry.disconnectAll(this)
        }
        scope.cancel()
        if (::stopLog.isInitialized) stopLog.markStoppedCleanly()
        // Tile and widgets show "stopped" (or why) now rather than at the next panel opening.
        runCatching { HalSurfaces.refresh(this) }
        super.onDestroy()
        // All of this runs on the main thread: a slow step here is a frozen UI, or an ANR.
        Log.i(
            TAG,
            "HAL Service stopped: transports ${transportsStoppedAt - startedAt} ms, " +
                "server ${serverStoppedAt - transportsStoppedAt} ms, " +
                "plugins ${SystemClock.elapsedRealtime() - serverStoppedAt} ms",
        )
    }

    private fun startForegroundNotification(host: String, port: Int) {
        startForeground(HalNotifications.SERVICE_NOTIFICATION_ID, HalNotifications.foreground(this, host, port))
    }

    private fun tryRegisterPlugin(className: String) {
        try {
            val clazz = Class.forName(className)
            val plugin = try {
                // Try Context constructor first — some plugins need it for hardware SDK access
                clazz.getDeclaredConstructor(android.content.Context::class.java)
                    .newInstance(applicationContext) as dev.duma.android.hal.contract.HalPlugin
            } catch (_: NoSuchMethodException) {
                // Fall back to no-arg constructor
                clazz.getDeclaredConstructor().newInstance() as dev.duma.android.hal.contract.HalPlugin
            }
            pluginRegistry.registerBuiltIn(plugin)
        } catch (_: ClassNotFoundException) {
            Log.d(TAG, "Plugin not available: $className")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register plugin: $className", e)
        }
    }
}
