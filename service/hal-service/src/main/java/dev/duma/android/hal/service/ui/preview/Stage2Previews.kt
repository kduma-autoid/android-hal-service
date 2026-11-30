package dev.duma.android.hal.service.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.duma.android.hal.service.ui.onboarding.OnboardingScreen
import dev.duma.android.hal.service.ui.overview.OverviewCallbacks
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.overview.OverviewScreen
import dev.duma.android.hal.service.ui.settings.SettingsCallbacks
import dev.duma.android.hal.service.ui.settings.SettingsScreen
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.theme.HalTheme

@Composable
internal fun OverviewPreviewContent(snapshot: dev.duma.android.hal.service.ui.state.HalSnapshot = PreviewHalState.running) {
    val state = OverviewMapper.map(snapshot, PreviewHalState.NOW, java.util.TimeZone.getTimeZone("UTC"))
    val shell = ShellUiState(state.service, attentionBadge = state.attention.isNotEmpty())
    HalMainScaffold(MainDestination.Overview, shell, ShellCallbacks()) { pad ->
        OverviewScreen(state, OverviewCallbacks(), pad)
    }
}

@Preview(name = "Overview running", widthDp = 411, heightDp = 891)
@Composable
private fun OverviewRunningPreview() = HalTheme { OverviewPreviewContent() }

@Preview(name = "Overview stopped unexpectedly", widthDp = 411, heightDp = 891)
@Composable
private fun OverviewUnexpectedPreview() = HalTheme { OverviewPreviewContent(PreviewHalState.stoppedUnexpectedly) }

@Preview(name = "Overview flex3", widthDp = 1506, heightDp = 847)
@Composable
private fun OverviewWidePreview() = HalTheme { OverviewPreviewContent() }

@Preview(name = "Settings", widthDp = 411, heightDp = 891)
@Composable
private fun SettingsPreview() = HalTheme {
    SettingsScreen(
        SettingsViewModel.map(PreviewHalState.setupNeeded, PreviewHalState.about),
        SettingsCallbacks(), ShellUiState(), ShellCallbacks(),
    )
}

@Preview(name = "Onboarding", widthDp = 411, heightDp = 891)
@Composable
private fun OnboardingPreview() = HalTheme {
    OnboardingScreen(SettingsViewModel.map(PreviewHalState.setupNeeded, PreviewHalState.about), {}, {}, {})
}
