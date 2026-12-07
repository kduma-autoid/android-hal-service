@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.BrandTile
import dev.duma.android.hal.service.ui.components.DevBadge
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.overview.OverviewService

data class ShellCallbacks(
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onSelect: (MainDestination) -> Unit = {},
)

private val MainDestination.label: Int
    get() = when (this) {
        MainDestination.Overview -> R.string.shell_nav_overview
        MainDestination.Hardware -> R.string.shell_nav_hardware
        MainDestination.Connections -> R.string.shell_nav_connections
        MainDestination.Access -> R.string.shell_nav_access
    }

private fun MainDestination.icon(selected: Boolean): ImageVector = when (this) {
    MainDestination.Overview -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
    MainDestination.Hardware -> if (selected) Icons.Filled.Memory else Icons.Outlined.Memory
    MainDestination.Connections -> if (selected) Icons.Filled.Lan else Icons.Outlined.Lan
    MainDestination.Access -> if (selected) Icons.Filled.Key else Icons.Outlined.Key
}

/**
 * Frame of the four main destinations: NavigationBar below 600dp, NavigationRail from 600dp (chosen
 * from the window width, not from the content width), small top app bar, snackbar host. Insets are
 * handled by the Scaffold, bar and rail (safeDrawing), so content only has to apply the padding it gets.
 */
@Composable
fun HalMainScaffold(
    selected: MainDestination,
    shell: ShellUiState,
    callbacks: ShellCallbacks,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = SnackbarHostState(),
    content: @Composable (PaddingValues) -> Unit,
) {
    val width = windowWidthDp()
    val rail = width >= Breakpoints.Rail
    val title = if (selected == MainDestination.Overview) stringResource(R.string.shell_app_title) else stringResource(selected.label)

    @Composable
    fun NavIcon(d: MainDestination) {
        val icon = @Composable { Icon(d.icon(d == selected), contentDescription = null) }
        if (d == MainDestination.Overview && shell.attentionBadge) {
            val badgeCd = stringResource(R.string.shell_nav_attention_badge)
            BadgedBox(badge = { Badge(Modifier.semantics { contentDescription = badgeCd }) }) { icon() }
        } else icon()
    }

    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        val scaffold = @Composable { m: Modifier ->
            Scaffold(
                modifier = m,
                containerColor = MaterialTheme.colorScheme.surface,
                topBar = { HalTopBar(title, shell, callbacks, showDev = !rail && BuildConfig.DEVELOPMENT) },
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!rail) {
                        NavigationBar {
                            MainDestination.entries.forEach { d ->
                                NavigationBarItem(
                                    selected = d == selected,
                                    onClick = { callbacks.onSelect(d) },
                                    icon = { NavIcon(d) },
                                    label = { Text(stringResource(d.label)) },
                                )
                            }
                        }
                    }
                },
                content = content,
            )
        }
        if (rail) {
            Row(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                NavigationRail(
                    header = {
                        Column(
                            Modifier.padding(top = 12.dp, bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BrandTile(size = 48.dp)
                            if (BuildConfig.DEVELOPMENT) DevBadge()
                        }
                    },
                ) {
                    MainDestination.entries.forEach { d ->
                        NavigationRailItem(
                            selected = d == selected,
                            onClick = { callbacks.onSelect(d) },
                            icon = { NavIcon(d) },
                            label = { Text(stringResource(d.label)) },
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { scaffold(Modifier.fillMaxSize()) }
            }
        } else {
            scaffold(modifier.fillMaxSize())
        }
    }
}

/**
 * Small top app bar. From 840dp wide it carries status and Start/Stop (v2/A 0.3); [back] swaps the
 * settings action for a back arrow (second-level screens).
 */
@Composable
fun HalTopBar(
    title: String,
    shell: ShellUiState,
    callbacks: ShellCallbacks,
    showDev: Boolean = false,
    back: (() -> Unit)? = null,
    /** Small decorative icon before the title (interface detail shows its device). */
    titleIcon: ImageVector? = null,
) {
    val wide = windowWidthDp() >= Breakpoints.AppBarStatus
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (titleIcon != null) Icon(titleIcon, null, Modifier.size(24.dp))
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (showDev) DevBadge()
            }
        },
        navigationIcon = {
            if (back != null) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.shell_back)) }
            }
        },
        actions = {
            if (wide) ServiceActions(shell.service, callbacks)
            if (back == null) {
                IconButton(onClick = callbacks.onSettings) { Icon(Icons.Outlined.Settings, stringResource(R.string.shell_settings)) }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** Status label and the one action that fits the state, for the app bar. */
@Composable
private fun ServiceActions(service: OverviewService, callbacks: ShellCallbacks) {
    val (status, text) = when (service) {
        OverviewService.Running -> Status.Ok to R.string.shell_status_running
        OverviewService.Stopped -> Status.Neutral to R.string.shell_status_stopped
        OverviewService.Starting -> Status.Neutral to R.string.shell_status_starting
        OverviewService.Failed -> Status.Error to R.string.shell_status_failed
        OverviewService.StoppedUnexpectedly -> Status.Error to R.string.shell_status_unexpected
    }
    StatusLabel(status, stringResource(text))
    val buttonModifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)
    when (service) {
        OverviewService.Running -> OutlinedButton(onClick = callbacks.onStop, modifier = buttonModifier) {
            Icon(Icons.Filled.Stop, null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.shell_action_stop), Modifier.padding(start = ButtonDefaults.IconSpacing))
        }
        OverviewService.Starting -> Button(onClick = {}, enabled = false, modifier = buttonModifier) {
            Text(stringResource(R.string.shell_status_starting))
        }
        OverviewService.Failed -> Button(onClick = callbacks.onStart, modifier = buttonModifier) {
            Text(stringResource(R.string.shell_action_retry))
        }
        else -> Button(onClick = callbacks.onStart, modifier = buttonModifier) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.ui_service_start), Modifier.padding(start = ButtonDefaults.IconSpacing))
        }
    }
}
