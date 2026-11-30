package dev.duma.android.hal.service.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.state.SetupRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class SettingsViewModel(private val repository: HalStateRepository, private val about: AboutInfo) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = repository.snapshot
        .map { map(it, about) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(about = about))

    /** The Android settings screen for [row] could not be opened; the row becomes "Restricted". */
    fun markRestricted(row: SetupRow) = repository.markRestricted(row)

    /** Re-read permission state, e.g. on resume after the user came back from Android settings. */
    fun refresh() = repository.refresh()

    companion object {
        fun map(s: HalSnapshot, about: AboutInfo): SettingsUiState {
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
                about = about,
            )
        }
    }
}
