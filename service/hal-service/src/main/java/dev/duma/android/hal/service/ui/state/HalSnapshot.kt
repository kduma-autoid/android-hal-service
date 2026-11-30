package dev.duma.android.hal.service.ui.state

/** Lifecycle of the service as the UI sees it. "Stopped unexpectedly" is derived from [LastStop]. */
enum class ServiceState { Running, Stopped, Starting, Failed }

enum class StopReason { User, System, Error }

/** Why and when the service last stopped (improvement #2). Null while the backend records nothing. */
data class LastStop(val reason: StopReason, val atMillis: Long, val error: String? = null)

enum class PluginKind { Active, Experimental, ExperimentalOff, NotConnected, NotSupported, InterfaceDefiner }

data class PluginFact(
    val id: String,
    val name: String,
    val kind: PluginKind,
    /** The plugin declares keyboard filter rules. */
    val usesKeyboardFilter: Boolean = false,
)

data class InterfaceFact(
    val id: String,
    val name: String,
    /** Providers that exist for this interface, working or not. */
    val total: Int,
    /** Providers that are present, supported and switched on. */
    val ready: Int,
    val defaultProviderName: String? = null,
    /** Name of a provider that exists but is not connected (explains "no working provider"). */
    val brokenProviderName: String? = null,
)

/** Rows of Settings -> Device setup, also the targets of "Needs attention". */
enum class SetupRow { Notifications, Overlay, KeyboardFilter }

data class DeviceSetup(
    /** False below Android 13: notifications need no permission and the row is hidden. */
    val notificationsRequired: Boolean = true,
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val keyboardFilterEnabled: Boolean = false,
    /** Rows whose Android settings screen could not be opened (kiosk/MDM), improvement #4. */
    val restricted: Set<SetupRow> = emptySet(),
)

/** Everything the UI knows about HAL at one moment. Raw facts only; texts and ordering are the mappers' job. */
data class HalSnapshot(
    val service: ServiceState = ServiceState.Stopped,
    val host: String = "127.0.0.1",
    val port: Int = 8400,
    /** Device LAN addresses; only filled while bound to all interfaces. */
    val lanAddresses: List<String> = emptyList(),
    val device: DeviceSetup = DeviceSetup(),
    val plugins: List<PluginFact> = emptyList(),
    val interfaces: List<InterfaceFact> = emptyList(),
    val tokenCount: Int = 0,
    val fullAccessTokenCount: Int = 0,
    val transportsOn: Int = 0,
    val transportsTotal: Int = 0,
    /** Null when there is no broadcast transport. */
    val broadcastOn: Boolean? = null,
    val lastStop: LastStop? = null,
    /** Access requests of the last 24 hours that nobody could see (improvement #11). */
    val requestsNotShown: Int = 0,
) {
    val boundToAllInterfaces: Boolean get() = host == ALL_INTERFACES

    /** Names of plugins that need the keyboard filter, in registration order. */
    val keyboardFilterPluginNames: List<String>
        get() = plugins.filter { it.usesKeyboardFilter }.map { it.name }

    companion object {
        const val ALL_INTERFACES = "0.0.0.0"
    }
}
