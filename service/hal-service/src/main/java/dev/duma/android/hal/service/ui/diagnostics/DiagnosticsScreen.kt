@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.CodeBlock
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.overview.OverviewService

data class DiagnosticsUiState(
    val report: String = "",
    val appLine: String = "",
    val deviceLine: String = "",
    val service: OverviewService = OverviewService.Stopped,
    val address: String = "",
    val plugins: Int = 0,
    val pluginsWithIssues: Int = 0,
    val interfaces: Int = 0,
)

data class DiagnosticsCallbacks(
    val onBack: () -> Unit = {},
    val onCopy: (String) -> Unit = {},
    val onShare: (String) -> Unit = {},
)

/** Diagnostics report (improvement #1): summary, the JSON, Copy and Share. */
@Composable
fun DiagnosticsScreen(state: DiagnosticsUiState, callbacks: DiagnosticsCallbacks, modifier: Modifier = Modifier) {
    val copy = rememberCopyWithMessage()
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = callbacks.onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.shell_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                // Inside the Surface so its colour continues under the system navigation bar / Sunmi taskbar.
                CenteredColumn(840.dp, Modifier.navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        OutlinedButton(onClick = { copy(state.report) }, Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.diagnostics_copy), Modifier.padding(start = 8.dp))
                        }
                        Button(onClick = { callbacks.onShare(state.report) }, Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.diagnostics_share), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
    ) { pad ->
        CenteredColumn(840.dp, Modifier.padding(pad)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Banner(
                        Status.Neutral, stringResource(R.string.diagnostics_no_secrets_title),
                        stringResource(R.string.diagnostics_no_secrets_body), icon = Icons.Outlined.Info,
                    )
                }
                item { Summary(state) }
                item { CodeBlock(stringResource(R.string.diagnostics_report_label), state.report, onCopy = copy) }
            }
        }
    }
}

@Composable
private fun Summary(s: DiagnosticsUiState) {
    val serviceText = stringResource(
        when (s.service) {
            OverviewService.Running -> R.string.shell_status_running
            OverviewService.Stopped -> R.string.shell_status_stopped
            OverviewService.Starting -> R.string.shell_status_starting
            OverviewService.Failed -> R.string.shell_status_failed
            OverviewService.StoppedUnexpectedly -> R.string.shell_status_unexpected
        },
    )
    val hardware = listOf(
        pluralStringResource(R.plurals.diagnostics_plugins, s.plugins, s.plugins),
        pluralStringResource(R.plurals.diagnostics_with_issues, s.pluginsWithIssues, s.pluginsWithIssues),
        pluralStringResource(R.plurals.diagnostics_interfaces, s.interfaces, s.interfaces),
    ).joinToString(" · ")
    OutlinedCard(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Column {
            Line(R.string.diagnostics_label_app, s.appLine)
            Line(R.string.diagnostics_label_device, s.deviceLine)
            Line(R.string.diagnostics_label_service, if (s.service == OverviewService.Running) "$serviceText · ${s.address}" else serviceText)
            Line(R.string.diagnostics_label_hardware, hardware)
        }
    }
}

@Composable
private fun Line(label: Int, value: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = { Text(stringResource(label)) },
        headlineContent = { Text(value) },
    )
}
