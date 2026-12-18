package dev.duma.android.hal.service.ui.shell

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.ui.components.LocalShowMessage
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.service.config.PluginSettingsConfig
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.surface.HalSurfaces
import dev.duma.android.hal.service.ui.access.AccessBackend
import dev.duma.android.hal.service.ui.access.AccessDetailHost
import dev.duma.android.hal.service.ui.access.AccessDialogs
import dev.duma.android.hal.service.ui.access.AccessListHost
import dev.duma.android.hal.service.ui.access.AccessMessages
import dev.duma.android.hal.service.ui.access.AccessViewModel
import dev.duma.android.hal.service.ui.access.AndroidAccessBackend
import dev.duma.android.hal.service.ui.connections.AndroidConnectionsBackend
import dev.duma.android.hal.service.ui.connections.BroadcastEventsHost
import dev.duma.android.hal.service.ui.connections.ConnectionsBackend
import dev.duma.android.hal.service.ui.connections.ConnectionsListHost
import dev.duma.android.hal.service.ui.connections.ConnectionsMapper
import dev.duma.android.hal.service.ui.connections.ConnectionsMessages
import dev.duma.android.hal.service.ui.connections.ConnectionsViewModel
import dev.duma.android.hal.service.ui.connections.ServerSettingsHost
import dev.duma.android.hal.service.ui.permissions.PermissionLauncher
import dev.duma.android.hal.service.ui.settings.HowToSheet
import dev.duma.android.hal.service.ui.settings.requestSetup
import dev.duma.android.hal.service.ui.state.ServiceState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.duma.android.hal.service.ui.hardware.HardwareBackend
import dev.duma.android.hal.service.ui.hardware.HardwareDetailHost
import dev.duma.android.hal.service.ui.hardware.HardwareInitialState
import dev.duma.android.hal.service.ui.hardware.HardwareListHost
import dev.duma.android.hal.service.ui.hardware.LocalHardwareInitial
import dev.duma.android.hal.service.ui.hardware.HardwareMapper
import dev.duma.android.hal.service.ui.hardware.HardwareViewModel
import dev.duma.android.hal.service.ui.hardware.ListDetailBreakpoint
import dev.duma.android.hal.service.ui.hardware.ResourceInterfaceNamer
import dev.duma.android.hal.service.ui.diagnostics.DeviceInfo
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsCallbacks
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsScreen
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsViewModel
import dev.duma.android.hal.service.ui.onboarding.OnboardingPrefs
import dev.duma.android.hal.service.ui.onboarding.OnboardingScreen
import dev.duma.android.hal.service.ui.overview.OverviewCallbacks
import dev.duma.android.hal.service.ui.overview.OverviewScreen
import dev.duma.android.hal.service.ui.overview.OverviewViewModel
import dev.duma.android.hal.service.ui.settings.AboutInfo
import dev.duma.android.hal.service.ui.settings.AndroidSecurityBackend
import dev.duma.android.hal.service.ui.settings.SecurityBackend
import dev.duma.android.hal.service.ui.settings.SecurityHost
import dev.duma.android.hal.service.ui.settings.SecurityViewModel
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.settings.SettingsCallbacks
import dev.duma.android.hal.service.ui.settings.SettingsScreen
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.settings.SetupProgress
import dev.duma.android.hal.service.ui.settings.SystemSettingsLauncher
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.readDeviceSetup
import kotlinx.coroutines.launch

internal fun aboutInfo(context: Context): AboutInfo {
    val version = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
    } catch (_: Exception) {
        ""
    }
    return AboutInfo(version, if (BuildConfig.FLAVOR.contains("sunmi", ignoreCase = true)) "sunmi" else "generic", BuildConfig.DEVELOPMENT)
}

private class HalViewModelFactory(
    private val repository: HalStateRepository,
    private val about: AboutInfo,
    private val hardware: HardwareBackend,
    private val connections: ConnectionsBackend,
    private val access: AccessBackend,
    private val security: SecurityBackend,
    private val appContext: Context,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        ShellViewModel::class.java -> ShellViewModel(repository)
        OverviewViewModel::class.java -> OverviewViewModel(repository)
        SettingsViewModel::class.java -> SettingsViewModel(
            repository, about, HalSurfaces.showRequestsOnWidget(appContext), { HalSurfaces.setShowRequestsOnWidget(appContext, it) },
            readServer = { ConnectionsMapper.serverSummary(connections.readServer()) },
        )
        SecurityViewModel::class.java -> SecurityViewModel(security)
        HardwareViewModel::class.java -> HardwareViewModel(hardware, onChanged = repository::refresh)
        ConnectionsViewModel::class.java -> ConnectionsViewModel(connections, onChanged = repository::refresh)
        AccessViewModel::class.java -> AccessViewModel(
            access,
            serviceRunning = repository.snapshot.map { it.service == ServiceState.Running }.distinctUntilChanged(),
            onChanged = repository::refresh,
        )
        DiagnosticsViewModel::class.java -> DiagnosticsViewModel(repository, about, DeviceInfo(Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.MODEL))
        else -> error("Unknown ViewModel $modelClass")
    } as T
}

/** The web demo: a test tool for every build, not a developer feature. */
const val WEB_DEMO_URL = "https://hal.duma.dev/"

/**
 * The API reference. `GET /api/describe` needs a Bearer token, so it cannot be opened in a browser; the protocol
 * document in the repository is public and says the same.
 */
const val API_DOCS_URL = "https://github.com/kduma-autoid/android-hal-service/blob/main/docs/spec/protocol-http.md"

/** A link delivered to an already running [MainActivity]; [seq] is new for every delivery. */
data class DeepLinkRequest(val key: String?, val seq: Int)

/** Root of the new UI: state-based navigation over onboarding, the four destinations, Settings and Diagnostics. */
@Composable
fun HalApp(initialTarget: String? = null, newTarget: DeepLinkRequest? = null) {
    val context = LocalContext.current
    val repository = remember { HalStateRepository.get(context) }
    val about = remember { aboutInfo(context) }
    val hardwareBackend = remember {
        val app = context.applicationContext
        HardwareMapper(
            registry = { HalService.pluginRegistry },
            experimental = { HalService.experimentalConfig },
            settings = PluginSettingsConfig(app),
            keyboardFilterEnabled = { KeyboardFilter.isEnabled(app) },
            namer = ResourceInterfaceNamer(app),
            permissions = DevicePermissions::pluginRows,
            reason = DevicePermissions::reason,
        )
    }
    val factory = remember { HalViewModelFactory(repository, about, hardwareBackend, AndroidConnectionsBackend(context), AndroidAccessBackend(context), AndroidSecurityBackend(context), context.applicationContext) }
    val shellVm: ShellViewModel = viewModel(factory = factory)
    val overviewVm: OverviewViewModel = viewModel(factory = factory)
    val settingsVm: SettingsViewModel = viewModel(factory = factory)
    val securityVm: SecurityViewModel = viewModel(factory = factory)
    val diagnosticsVm: DiagnosticsViewModel = viewModel(factory = factory)
    val hardwareVm: HardwareViewModel = viewModel(factory = factory)
    val connectionsVm: ConnectionsViewModel = viewModel(factory = factory)
    val accessVm: AccessViewModel = viewModel(factory = factory)
    val wide = windowWidthDp() >= ListDetailBreakpoint
    val screenStates = rememberSaveableStateHolder()

    val shell by shellVm.uiState.collectAsStateWithLifecycle()
    val nav = rememberSaveable(saver = AppNavState.Saver) { AppNavState().also { ShortcutTarget.apply(it, initialTarget) } }
    var onboarding by rememberSaveable { mutableStateOf(!OnboardingPrefs.isDone(context)) }
    var helpRow by rememberSaveable { mutableStateOf<String?>(null) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }

    // A link (the widget) while the activity is already open: [DeepLinkRequest.seq] makes the same link count again.
    LaunchedEffect(newTarget?.seq) { newTarget?.let { ShortcutTarget.apply(nav, it.key) } }

    // Permission state changes outside the app (Android settings), so re-read on every return.
    LifecycleResumeEffect(Unit) {
        shellVm.refresh()
        onPauseOrDispose {}
    }
    BackHandler(enabled = nav.canGoBack(wide)) { nav.goBack(wide) }

    val shellCallbacks = ShellCallbacks(
        onStart = shellVm::start,
        onStop = shellVm::requestStop,
        onSettings = { nav.push(Screen.Settings) },
        onSelect = nav::select,
    )

    CompositionLocalProvider(
        LocalShowMessage provides showMessage,
        LocalHardwareInitial provides HardwareInitialState(filter = nav.pluginFilter, filterNonce = nav.pluginFilterNonce),
    ) {
        PermissionLauncher(
            onboarding = onboarding,
            onRestricted = { row ->
                settingsVm.markRestricted(row)
                showMessage(context.getString(R.string.settings_cant_open))
                if (!onboarding && nav.destination == MainDestination.Hardware && nav.top == null) {
                    nav.openSettings(SettingsGroup.DeviceSetup, row)
                }
            },
            onResult = settingsVm::refresh,
        )
        val stored by settingsVm.uiState.collectAsStateWithLifecycle()
        // The regular snapshot polls once per second. Reflect skips and queue progress immediately.
        val permissions by DevicePermissions.state.collectAsStateWithLifecycle()
        val notifications by DevicePermissions.notificationState.collectAsStateWithLifecycle()
        val overlay by DevicePermissions.overlayState.collectAsStateWithLifecycle()
        val keyboard by DevicePermissions.keyboardState.collectAsStateWithLifecycle()
        val ready by DevicePermissions.setupReady.collectAsStateWithLifecycle()
        val settings = stored.copy(
            permissions = permissions, notificationState = notifications,
            overlayState = overlay, keyboardState = keyboard, setupReady = ready,
        )
        val openKeyboardSettings = { requestSetup(SetupRow.KeyboardFilter) }
        val openUrl: (String) -> Unit = { url ->
            val ok = SystemSettingsLauncher.launch(context, Intent(Intent.ACTION_VIEW, url.toUri()))
            if (!ok) showMessage(context.getString(R.string.settings_no_browser))
        }
        val openWebDemo: () -> Unit = { openUrl(WEB_DEMO_URL) }
        val openApiDocs: () -> Unit = { openUrl(API_DOCS_URL) }
        val openDeviceSetup: () -> Unit = { nav.open(NavTarget.DeviceSetup(SetupRow.Overlay)) }
        val openPolicies: () -> Unit = { nav.open(NavTarget.Settings(SettingsGroup.Security)) }
        ConnectionsMessages(connectionsVm, nav, showMessage)
        AccessMessages(accessVm, nav, wide, showMessage)
        // Every top-level screen is replaced as a whole on a narrow window, so its list leaves composition. The
        // holder keeps each screen's saved state (list scroll positions) under a stable key until it is closed.
        val screenKey = screenKey(nav, wide, onboarding)
        var shownKey by remember { mutableStateOf(screenKey) }
        SideEffect {
            if (shownKey != screenKey) {
                if (isDetailKey(shownKey) && shownKey.substringBefore('/') != screenKey.substringBefore('/')) screenStates.removeState(shownKey)
                shownKey = screenKey
            }
        }
        screenStates.SaveableStateProvider(screenKey) {
        when {
            onboarding -> {
                fun finish(expected: SetupProgress) {
                    // A device can arrive between composition and the click. Read the live grants
                    // and coordinator rows again before committing either footer action.
                    val latest = repository.snapshot.value.copy(device = readDeviceSetup(context))
                    if (SettingsViewModel.map(latest, about).setupProgress != expected) {
                        settingsVm.refresh()
                        return
                    }
                    DevicePermissions.stop()
                    OnboardingPrefs.markDone(context)
                    onboarding = false
                }
                OnboardingScreen(
                    settings,
                    onSetup = ::requestSetup,
                    onSkip = { finish(SetupProgress.OptionalMissing) },
                    onDone = { finish(SetupProgress.Complete) },
                    onHowTo = { helpRow = it.name },
                )
                helpRow?.let { name ->
                    val row = SetupRow.valueOf(name)
                    HowToSheet(row, context.packageName, onDismiss = { helpRow = null }) {
                        helpRow = null
                        requestSetup(row)
                    }
                }
            }
            nav.top == Screen.Settings || nav.top == Screen.SettingsPage -> SecurityHost(securityVm, showMessage) { security, securityCallbacks ->
                SettingsScreen(
                    state = settings,
                    security = security,
                    callbacks = SettingsCallbacks(
                        onBack = { nav.back() },
                        onSetup = ::requestSetup,
                        onOpenDiagnostics = { nav.push(Screen.Diagnostics) },
                        // A phone opens the group as a page, a wide window shows it beside the hub.
                        onSelectGroup = { if (wide) nav.selectSettingsGroup(it) else nav.openSettings(it) },
                        onOpenServerSettings = { nav.push(Screen.ServerSettings) },
                        onOpenApiDocs = openApiDocs,
                        onHowTo = { helpRow = it.name },
                        onDismissHelp = { helpRow = null },
                        onTryAgain = { row -> helpRow = null; requestSetup(row) },
                        onWidgetShowRequests = settingsVm::setWidgetShowRequests,
                    ),
                    securityCallbacks = securityCallbacks,
                    shell = shell,
                    shellCallbacks = shellCallbacks,
                    group = nav.settingsGroup.takeIf { wide || nav.top == Screen.SettingsPage },
                    highlight = nav.highlight,
                    helpRow = helpRow?.let(SetupRow::valueOf),
                    packageName = context.packageName,
                    snackbarHostState = snackbar,
                )
            }
            nav.top == Screen.Diagnostics -> {
                val state by diagnosticsVm.uiState.collectAsStateWithLifecycle()
                DiagnosticsScreen(state, DiagnosticsCallbacks(onBack = { nav.back() }, onShare = { shareText(context, it) }))
            }
            nav.top == Screen.BroadcastEvents -> BroadcastEventsHost(nav, connectionsVm, shell, shellCallbacks, snackbar, onStart = shellVm::start)
            nav.top == Screen.ServerSettings -> ServerSettingsHost(nav, connectionsVm, shell, shellCallbacks, snackbar)
            nav.destination == MainDestination.Access && !wide && nav.accessOpened != null -> AccessDetailHost(
                nav, accessVm, shell, shellCallbacks, snackbar, onStart = shellVm::start, onOpenDeviceSetup = openDeviceSetup,
            )
            nav.destination == MainDestination.Hardware && !wide && nav.hardwareTop != null -> HardwareDetailHost(
                nav, hardwareVm, shell, shellCallbacks, snackbar, onStart = shellVm::start, onKeyboardSettings = openKeyboardSettings,
            )
            else -> HalMainScaffold(nav.destination, shell, shellCallbacks, snackbarHostState = snackbar) { padding ->
                when (nav.destination) {
                    MainDestination.Overview -> {
                        val state by overviewVm.uiState.collectAsStateWithLifecycle()
                        OverviewScreen(
                            state,
                            OverviewCallbacks(
                                onStart = shellVm::start,
                                onStop = shellVm::requestStop,
                                onNavigate = nav::open,
                                onOpenDiagnostics = { nav.push(Screen.Diagnostics) },
                                onOpenDemo = openWebDemo,
                            ),
                            padding,
                        )
                    }
                    MainDestination.Hardware -> HardwareListHost(nav, hardwareVm, padding, onStart = shellVm::start, onKeyboardSettings = openKeyboardSettings)
                    MainDestination.Connections -> ConnectionsListHost(nav, connectionsVm, padding, onStart = shellVm::start)
                    MainDestination.Access -> AccessListHost(
                        nav, accessVm, padding, wide, onStart = shellVm::start, onOpenDeviceSetup = openDeviceSetup, onOpenPolicies = openPolicies,
                    )
                }
            }
        }
        }
        AccessDialogs(accessVm)
        if (shell.stopDialogVisible) StopServiceDialog(onConfirm = shellVm::confirmStop, onDismiss = shellVm::dismissStop)
    }
}

/** Identity of the screen the top-level `when` shows; mirrors its branches. Detail pages carry what they show. */
private fun screenKey(nav: AppNavState, wide: Boolean, onboarding: Boolean): String = when {
    onboarding -> "onboarding"
    nav.top == Screen.SettingsPage -> "settings-page/${nav.settingsGroup}"
    nav.top == Screen.Settings -> "settings"
    nav.top == Screen.Diagnostics -> "diagnostics"
    nav.top == Screen.BroadcastEvents -> "broadcast"
    nav.top == Screen.ServerSettings -> "server"
    nav.destination == MainDestination.Access && !wide && nav.accessOpened != null -> "access-detail/${nav.accessOpened}"
    nav.destination == MainDestination.Hardware && !wide && nav.hardwareTop != null -> "hardware-detail/${nav.hardwareTop}"
    else -> "main/${nav.destination}"
}

/** Pushed pages whose state is dropped when they close; the hub, main destinations and onboarding stay. */
private fun isDetailKey(key: String) = !key.startsWith("main/") && key != "settings" && key != "onboarding"

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    SystemSettingsLauncher.launch(context, Intent.createChooser(send, context.getString(R.string.diagnostics_share_chooser)))
}
