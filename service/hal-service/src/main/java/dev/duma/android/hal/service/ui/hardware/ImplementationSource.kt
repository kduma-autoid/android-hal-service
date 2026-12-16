package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.routing.SelectionReason
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.theme.HalType

/**
 * "Implementation source" of a plugin's Overview: Automatic plus one radio row per candidate. The radio shows
 * what the registry answered ([ImplementationUi.choice]); a tap only asks, the next refresh shows the result.
 * Candidates that cannot serve stay selectable: the registry remembers the pin and uses it once it works.
 */
@Composable
fun ImplementationSection(pluginId: String, impl: ImplementationUi, onChoose: (pluginId: String, choice: ImplementationChoice) -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.hw_impl_title), top = 24.dp)
        if (impl.preferredUnavailable) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                Banner(
                    Status.Info,
                    stringResource(R.string.hw_impl_pref_unavailable_title),
                    if (impl.activeName != null || impl.activeBuiltIn) {
                        stringResource(R.string.hw_impl_pref_unavailable_body, implementationName(impl.activeName, impl.activeBuiltIn))
                    } else {
                        stringResource(R.string.hw_impl_pref_unavailable_none)
                    },
                )
            }
        }
        Column(Modifier.selectableGroup()) {
            AutomaticRow(impl, onChoose = { onChoose(pluginId, ImplementationChoice.Automatic) })
            impl.candidates.forEach { c ->
                CandidateRow(
                    c,
                    selected = impl.choice == ImplementationChoice.Specific(c.sourceId),
                    onClick = { onChoose(pluginId, ImplementationChoice.Specific(c.sourceId)) },
                )
            }
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.hw_impl_reason, selectionReasonText(impl.reason)),
                Modifier.widthIn(max = DetailTextMaxWidth), style = MaterialTheme.typography.bodyMedium,
            )
            if (impl.hasIneligible) {
                Text(
                    stringResource(R.string.hw_impl_hint_ineligible),
                    Modifier.widthIn(max = DetailTextMaxWidth), style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
    }
}

@Composable
private fun AutomaticRow(impl: ImplementationUi, onChoose: () -> Unit) {
    val selected = impl.choice == ImplementationChoice.Automatic
    ListItem(
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onChoose),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(stringResource(R.string.hw_impl_auto)) },
        supportingContent = {
            val now = if (impl.automaticName != null || impl.automaticBuiltIn) {
                stringResource(R.string.hw_impl_auto_now, implementationName(impl.automaticName, impl.automaticBuiltIn))
            } else {
                stringResource(R.string.hw_impl_auto_none)
            }
            Text(now, Modifier.widthIn(max = DetailTextMaxWidth))
        },
    )
}

@Composable
private fun CandidateRow(c: ImplementationCandidateUi, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(implementationName(c.name, c.source == SourceKind.BuiltIn)) },
        trailingContent = c.version.takeIf { it.isNotEmpty() }?.let { v -> { Text(stringResource(R.string.hw_impl_version, v), style = MaterialTheme.typography.labelLarge) } },
        supportingContent = {
            Column(Modifier.widthIn(max = DetailTextMaxWidth), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                c.packageName?.takeIf { it != c.name }?.let { Text(it, style = HalType.monoSmall) }
                if (c.state != ImplementationState.Missing) Text(implementationSourceText(c.source))
                // The marker and the state are text with an icon; colour only adds to them.
                if (c.active) {
                    StatusLabel(Status.Ok, stringResource(R.string.hw_impl_active), Modifier.padding(top = 4.dp))
                } else {
                    ImplementationStateLabel(c.state, Modifier.padding(top = 4.dp))
                }
                if (!c.active) c.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}

/** The label of a candidate that is not serving; nothing for one that is simply usable. */
@Composable
private fun ImplementationStateLabel(state: ImplementationState, modifier: Modifier) {
    val text = when (state) {
        ImplementationState.Ready -> return
        ImplementationState.Standby -> stringResource(R.string.hw_impl_state_standby)
        ImplementationState.Connecting -> stringResource(R.string.hw_app_state_connecting)
        ImplementationState.Inspecting -> stringResource(R.string.hw_impl_state_inspecting)
        ImplementationState.Failed -> stringResource(R.string.hw_impl_state_failed)
        ImplementationState.Unsupported -> stringResource(R.string.hw_status_not_supported)
        ImplementationState.ContractIncompatible -> stringResource(R.string.hw_impl_state_incompatible)
        ImplementationState.NotConnected -> stringResource(R.string.hw_impl_state_not_connected)
        ImplementationState.Missing -> stringResource(R.string.hw_impl_state_missing)
    }
    when (state) {
        ImplementationState.Failed -> StatusLabel(Status.Error, text, modifier, icon = Icons.Outlined.ErrorOutline)
        ImplementationState.ContractIncompatible -> StatusLabel(Status.Warning, text, modifier, icon = Icons.Outlined.Warning)
        ImplementationState.Unsupported -> StatusLabel(Status.Neutral, text, modifier, icon = Icons.Outlined.Block)
        ImplementationState.NotConnected, ImplementationState.Missing -> StatusLabel(Status.Neutral, text, modifier, icon = Icons.Outlined.LinkOff)
        ImplementationState.Connecting, ImplementationState.Inspecting -> StatusLabel(Status.Info, text, modifier, icon = Icons.Outlined.Sync)
        else -> StatusLabel(Status.Neutral, text, modifier, icon = null)
    }
}

/** The app label, or "HAL Service" for the implementation built into the service. */
@Composable
private fun implementationName(name: String?, builtIn: Boolean): String =
    if (builtIn || name == null) stringResource(R.string.hw_impl_builtin_name) else name

@Composable
private fun implementationSourceText(kind: SourceKind): String = stringResource(
    when (kind) {
        SourceKind.BuiltIn -> R.string.hw_impl_source_builtin
        SourceKind.External -> R.string.hw_impl_source_external
        SourceKind.AppEmbedded -> R.string.hw_impl_source_app
        SourceKind.Unknown -> R.string.hw_source_unknown
    },
)

@Composable
private fun selectionReasonText(reason: SelectionReason): String = stringResource(
    when (reason) {
        SelectionReason.NONE -> R.string.hw_impl_reason_none
        SelectionReason.ONLY_CANDIDATE -> R.string.hw_impl_reason_only
        SelectionReason.PREFERRED -> R.string.hw_impl_reason_preferred
        SelectionReason.NEWEST_BUILD -> R.string.hw_impl_reason_newest_build
        SelectionReason.HAS_BUILD_METADATA -> R.string.hw_impl_reason_build_metadata
        SelectionReason.NEWEST_LEGACY_VERSION -> R.string.hw_impl_reason_legacy_version
        SelectionReason.SOURCE_PRIORITY -> R.string.hw_impl_reason_source_priority
        SelectionReason.SOURCE_ID_ORDER -> R.string.hw_impl_reason_source_id
    },
)
