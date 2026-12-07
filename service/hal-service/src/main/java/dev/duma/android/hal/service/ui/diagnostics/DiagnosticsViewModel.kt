package dev.duma.android.hal.service.ui.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.settings.AboutInfo
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.HalStateRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class DiagnosticsViewModel(
    repository: HalStateRepository,
    private val about: AboutInfo,
    private val device: DeviceInfo,
) : ViewModel() {
    val uiState: StateFlow<DiagnosticsUiState> = repository.snapshot
        .map { map(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiagnosticsUiState())

    fun map(s: HalSnapshot) = mapSnapshot(s, about, device)

    companion object {
        /** For previews and screenshots, with the fixed preview app/device info. */
        fun mapFor(s: HalSnapshot) = mapSnapshot(s, dev.duma.android.hal.service.ui.preview.PreviewHalState.about, dev.duma.android.hal.service.ui.preview.PreviewHalState.deviceInfo)

        fun mapSnapshot(s: HalSnapshot, about: AboutInfo, device: DeviceInfo) = DiagnosticsUiState(
        report = DiagnosticsReport.build(s, about, device),
        appLine = "HAL Service ${about.version} · ${about.flavorDevice.replaceFirstChar { it.uppercase() }} · ${if (about.development) "Development" else "Stable"}",
        deviceLine = "Android ${device.androidRelease} · ${device.model}",
        service = OverviewMapper.map(s).service,
        address = "${s.host}:${s.port}",
        plugins = DiagnosticsReport.realPlugins(s).size,
        pluginsWithIssues = DiagnosticsReport.pluginsWithIssues(s),
        interfaces = s.interfaces.size,
    )
    }
}
