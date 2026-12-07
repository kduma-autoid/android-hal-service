package dev.duma.android.hal.service.ui.settings

import dev.duma.android.hal.service.ui.state.SetupRow

enum class SetupStatus { Granted, Missing, Restricted }

data class SetupRowUi(val row: SetupRow, val status: SetupStatus)

/** Version, variant and DEV flag, resolved once from the package (not from the service). */
data class AboutInfo(val version: String, val flavorDevice: String, val development: Boolean) {
    /** "Generic · Development" label parts are resolved by the screen from [flavorDevice]/[development]. */
    val variantIsSunmi: Boolean get() = flavorDevice.equals("sunmi", ignoreCase = true)
}

data class SettingsUiState(
    /** Null below Android 13 (no permission to grant). */
    val notifications: SetupRowUi? = null,
    val overlay: SetupRowUi = SetupRowUi(SetupRow.Overlay, SetupStatus.Missing),
    /** Null when no plugin declares keyboard filter rules. */
    val keyboardFilter: SetupRowUi? = null,
    val keyboardPlugins: List<String> = emptyList(),
    val about: AboutInfo = AboutInfo("", "generic", false),
    /** "Show recent access requests on the widget" (privacy switch, default on). */
    val widgetShowRequests: Boolean = true,
    /** Saved server settings, for the Developer group's summary. */
    val serverPort: Int = 8400,
    val serverNetwork: Boolean = false,
) {
    val rows: List<SetupRowUi> get() = listOfNotNull(notifications, overlay, keyboardFilter)

    /** Rows that are not granted (restricted ones included): what "Device and permissions" summarises. */
    val missing: Int get() = rows.count { it.status != SetupStatus.Granted }
}

data class SettingsCallbacks(
    val onBack: () -> Unit = {},
    /** Open the Android screen for the row (or request the permission). */
    val onSetup: (SetupRow) -> Unit = {},
    val onOpenDiagnostics: () -> Unit = {},
    /** A group of the hub was picked (a page on a phone, the detail pane on a wide window). */
    val onSelectGroup: (SettingsGroup) -> Unit = {},
    /** Developer -> Server settings, a screen of its own. */
    val onOpenServerSettings: () -> Unit = {},
    /** Developer -> API documentation, in the browser. */
    val onOpenApiDocs: () -> Unit = {},
    /** Opens the "How to turn it on" sheet for a restricted row. */
    val onHowTo: (SetupRow) -> Unit = {},
    val onDismissHelp: () -> Unit = {},
    val onTryAgain: (SetupRow) -> Unit = {},
    val onWidgetShowRequests: (Boolean) -> Unit = {},
)
