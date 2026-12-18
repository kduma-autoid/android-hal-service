package dev.duma.android.hal.service.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.state.SetupRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class SettingsViewModel(
    private val repository: HalStateRepository,
    private val about: AboutInfo,
    /** Reads the stored widget privacy switch. */
    initialWidgetRequests: Boolean = true,
    /** Stores the switch and refreshes the widget. */
    private val storeWidgetRequests: (Boolean) -> Unit = {},
    /** The saved server settings (port, network access); read again with every snapshot. */
    private val readServer: () -> Pair<Int, Boolean> = { 8400 to false },
) : ViewModel() {

    private val widgetRequests = MutableStateFlow(initialWidgetRequests)

    val uiState: StateFlow<SettingsUiState> = combine(repository.snapshot, widgetRequests) { s, widget -> map(s, about, widget, readServer()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(about = about, widgetShowRequests = initialWidgetRequests))

    fun setWidgetShowRequests(show: Boolean) {
        widgetRequests.value = show
        storeWidgetRequests(show)
    }

    /** The Android settings screen for [row] could not be opened; the row becomes "Restricted". */
    fun markRestricted(row: SetupRow) = repository.markRestricted(row)

    /** Re-read permission state, e.g. on resume after the user came back from Android settings. */
    fun refresh() = repository.refresh()

    companion object {
        fun map(s: HalSnapshot, about: AboutInfo, widgetShowRequests: Boolean = true, server: Pair<Int, Boolean> = 8400 to false): SettingsUiState {
            val d = s.device
            fun ui(row: SetupRow, granted: Boolean) = SetupRowUi(
                row,
                when {
                    granted -> SetupStatus.Granted
                    row in d.restricted -> SetupStatus.Restricted
                    else -> SetupStatus.Missing
                },
            )
            val keyboardUsers = s.keyboardFilterPluginNames
            return SettingsUiState(
                notifications = if (d.notificationsRequired) ui(SetupRow.Notifications, d.notificationsGranted) else null,
                overlay = ui(SetupRow.Overlay, d.overlayGranted),
                keyboardFilter = if (keyboardUsers.isEmpty()) null else ui(SetupRow.KeyboardFilter, d.keyboardFilterEnabled),
                keyboardPlugins = keyboardUsers,
                permissions = d.permissions,
                notificationState = d.notificationState,
                overlayState = d.overlayState,
                keyboardState = d.keyboardState,
                setupReady = d.setupReady,
                about = about,
                widgetShowRequests = widgetShowRequests,
                serverPort = server.first,
                serverNetwork = server.second,
            )
        }
    }
}
