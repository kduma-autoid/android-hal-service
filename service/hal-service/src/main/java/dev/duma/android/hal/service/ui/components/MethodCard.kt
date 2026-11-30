package dev.duma.android.hal.service.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType

/** Display model of one method (descriptor data as the UI needs it). */
data class MethodDocUi(
    val id: String,
    val description: String,
    val permission: String,
    val params: String,
    val result: String,
    val group: String = "",
    val isSuper: Boolean = false,
    val experimental: Boolean = false,
    /** Human-readable precondition, e.g. a capability the method needs. */
    val needs: String? = null,
)

data class EventDocUi(
    val id: String,
    val description: String,
    val payload: String,
    val experimental: Boolean = false,
    val group: String = "",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocCard(
    title: String,
    description: String,
    expanded: Boolean,
    onToggle: (() -> Unit)?,
    modifier: Modifier,
    labels: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val cardModifier = modifier.fillMaxWidth()
    val content: @Composable () -> Unit = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    Modifier.weight(1f),
                    style = HalType.monoBody,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    stringResource(if (expanded) R.string.ui_collapse else R.string.ui_expand),
                )
            }
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) 5 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { labels() }
            if (expanded) body()
        }
    }
    if (onToggle != null) OutlinedCard(onToggle, cardModifier) { content() } else OutlinedCard(cardModifier) { content() }
}

@Composable
fun MethodCard(
    method: MethodDocUi,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    hidePermission: Boolean = false,
    title: String = method.id,
) {
    DocCard(title, method.description, expanded, onToggle, modifier, labels = {
        if (method.isSuper) StatusLabel(Status.Info, stringResource(R.string.ui_label_super), icon = Icons.Outlined.AdminPanelSettings)
        if (method.experimental) StatusLabel(Status.Warning, stringResource(R.string.ui_label_experimental), icon = Icons.Outlined.Science)
        if (method.needs != null) StatusLabel(Status.Neutral, stringResource(R.string.ui_label_needs, method.needs), icon = null)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != method.id) CopyableRow(stringResource(R.string.ui_method), method.id)
            if (!hidePermission) CopyableRow(stringResource(R.string.ui_permission), method.permission)
            // An empty example is left out (the old UI did too); "{}" is an explicit "nothing".
            if (method.params == "{}") {
                Text(stringResource(R.string.ui_no_parameters), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (method.params.isNotEmpty()) {
                CodeBlock(stringResource(R.string.ui_parameters), method.params)
            }
            if (method.result == "{}") {
                Text(stringResource(R.string.ui_returns_nothing), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (method.result.isNotEmpty()) {
                CodeBlock(stringResource(R.string.ui_result), method.result)
            }
        }
    }
}

@Composable
fun EventCard(
    event: EventDocUi,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    title: String = event.id,
) {
    DocCard(title, event.description, expanded, onToggle, modifier, labels = {
        if (event.experimental) StatusLabel(Status.Warning, stringResource(R.string.ui_label_experimental), icon = Icons.Outlined.Science)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != event.id) CopyableRow(stringResource(R.string.ui_event), event.id)
            if (event.payload.isNotEmpty()) CodeBlock(stringResource(R.string.ui_example_payload), event.payload)
        }
    }
}

@Preview(showBackground = true, widthDp = 411)
@Composable
private fun MethodCardPreview() = HalTheme {
    Surface {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val m = MethodDocUi(
                "sunmi.printer.printEscPos", "Sends raw ESC/POS commands to the printer.", "sunmi.printer.raw",
                """{"data":"G0AbYQFIQUwgQ2FmZQ0K"}""", """{"jobId":"j-1043","status":"queued"}""", isSuper = true, experimental = true,
            )
            MethodCard(m, expanded = true)
            MethodCard(m.copy(id = "sunmi.printer.cut"), expanded = false)
        }
    }
}
