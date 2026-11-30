@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class Status { Ok, Warning, Error, Neutral, Info }

/** True for the Expanded/Large window size class (pos 1280x800). */
@Composable
fun isExpanded(): Boolean = LocalConfiguration.current.screenWidthDp >= 840

data class StatusColors(val container: Color, val content: Color)

@Composable
fun statusColors(status: Status): StatusColors {
    val h = HalTheme.colors
    val s = MaterialTheme.colorScheme
    return when (status) {
        Status.Ok -> StatusColors(h.successContainer, h.onSuccessContainer)
        Status.Warning -> StatusColors(h.warningContainer, h.onWarningContainer)
        Status.Error -> StatusColors(s.errorContainer, s.onErrorContainer)
        Status.Neutral -> StatusColors(s.surfaceContainerHighest, s.onSurfaceVariant)
        Status.Info -> StatusColors(s.secondaryContainer, s.onSecondaryContainer)
    }
}

fun defaultStatusIcon(status: Status): ImageVector = when (status) {
    Status.Ok -> Icons.Outlined.CheckCircle
    Status.Warning -> Icons.Outlined.Warning
    Status.Error -> Icons.Outlined.Error
    Status.Neutral -> Icons.Outlined.StopCircle
    Status.Info -> Icons.Outlined.Info
}

/** icon + text on a tonal container (spec 5.1 / 5.7). Not interactive. */
@Composable
fun StatusLabel(
    status: Status,
    text: String,
    icon: ImageVector? = defaultStatusIcon(status),
    primary: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = if (primary) {
        StatusColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    } else statusColors(status)
    Surface(modifier, shape = MaterialTheme.shapes.small, color = colors.container, contentColor = colors.content) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    top: Dp = 24.dp,
    horizontal: Dp = 16.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = horizontal, end = horizontal, top = top, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        trailing?.invoke()
    }
}

@Composable
fun DevBadge(modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = Color(0xFFFFD43B), contentColor = Color(0xFF1A1A1A)) {
        Text(
            "DEV",
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun CodeBlock(label: String, code: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 12.dp, end = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label, Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = {}) { Icon(Icons.Outlined.ContentCopy, "Copy $label", Modifier.size(20.dp)) }
            }
            Text(
                prettyJson(code),
                Modifier.padding(end = 8.dp),
                style = HalType.monoSmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun CopyableRow(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = true) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = { Text(label) },
        headlineContent = { Text(value, style = if (!mono) MaterialTheme.typography.bodyLarge else if (value.length > 26) HalType.monoSmall else HalType.monoBody) },
        trailingContent = {
            IconButton(onClick = {}) { Icon(Icons.Outlined.ContentCopy, "Copy $label") }
        },
    )
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            Modifier.widthIn(max = 320.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) Box(Modifier.padding(top = 8.dp)) { action() }
    }
}

@Composable
fun ServiceStoppedState(body: String = "Start the service to see the hardware it provides.", modifier: Modifier = Modifier) {
    EmptyState(Icons.Outlined.StopCircle, "Service is stopped", body, modifier) {
        Button(onClick = {}) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
            Text("Start service", Modifier.padding(start = 8.dp))
        }
    }
}

/** M3 has no Banner component: a tonal Card with icon, text and optional action (spec 5.7). */
@Composable
fun Banner(
    status: Status,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = defaultStatusIcon(status),
    action: String? = null,
) {
    val c = statusColors(status)
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = c.container, contentColor = c.content)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (action != null) {
                    TextButton(onClick = {}, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = c.content)) {
                        Text(action)
                    }
                }
            }
        }
    }
}

/** Round tonal container behind a leading icon (list rows). */
@Composable
fun IconCircle(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    size: Dp = 40.dp,
) {
    Box(modifier.size(size).background(container, CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(size / 40 * 24), tint = content)
    }
}

/** Brand tile: gradient square with the "H" chip mark (spec 5.1 / 5.5). */
@Composable
fun BrandTile(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF7C8CFF), Color(0xFF4C5CF5), Color(0xFF2F33C9))),
            RoundedCornerShape(size * 0.22f),
        ),
        Alignment.Center,
    ) {
        Text("H", color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.5f).sp)
    }
}

/** Centers [content] and caps its width (spec 5.4). */
@Composable
fun CenteredColumn(maxWidth: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

/** Compact read-only label/value pair (overline + value), 6dp vertical padding. */
@Composable
fun LabeledValue(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Pretty-prints JSON with a 2-space indent (like the app's `JSONObject.toString(2)`); falls back to the raw text. */
fun prettyJson(s: String): String = try {
    if (s.trimStart().startsWith("[")) org.json.JSONArray(s).toString(2) else org.json.JSONObject(s).toString(2)
} catch (e: Exception) {
    s
}

/**
 * A still frame of an indeterminate linear progress bar (a real one is empty at t=0 in a screenshot):
 * track plus a visible moving segment.
 */
@Composable
fun IndeterminateStill(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
    ) {
        Box(Modifier.weight(0.25f))
        Box(Modifier.weight(0.4f).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape))
        Box(Modifier.weight(0.35f))
    }
}
