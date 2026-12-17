package dev.duma.android.hal.service.ui.settings

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.permissions.PermissionRow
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
    val permissions: List<PermissionRow> = emptyList(),
    val notificationState: PermissionState = PermissionState.Missing,
) {
    val rows: List<SetupRowUi> get() = listOfNotNull(notifications, overlay, keyboardFilter)

    fun visibleSetupRows(missingOnly: Boolean) = if (missingOnly) rows.filter { it.status != SetupStatus.Granted } else rows

    fun visiblePermissions(missingOnly: Boolean) = if (missingOnly) permissions.filter {
        it.state != PermissionState.Granted && it.state != PermissionState.NotApplicable && it.state != PermissionState.Unknown
    } else permissions

    val missing: Int get() = visibleSetupRows(true).size + visiblePermissions(true).size

    val notificationInQueue: Boolean get() = notifications?.status == SetupStatus.Missing &&
        (notificationState == PermissionState.Queued || notificationState == PermissionState.Pending)

    val hasQueued: Boolean get() = (notificationInQueue && notificationState == PermissionState.Queued) ||
        permissions.any { it.state == PermissionState.Queued }

    val queueActive: Boolean get() = hasQueued || notificationInQueue || permissions.any { it.state == PermissionState.Pending }

    val canRequestAll: Boolean get() = (notifications?.status == SetupStatus.Missing && notificationState != PermissionState.SettingsRequired) ||
        permissions.any { it.actionable && !it.settingsOnly && it.state != PermissionState.SettingsRequired }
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
