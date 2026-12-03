package dev.duma.android.hal.service.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType
import org.json.JSONArray
import org.json.JSONObject

/**
 * Returns a callback that puts text on the system clipboard. Android 13+ shows its own confirmation;
 * older versions show nothing, which callers may complement with a snackbar.
 */
@Composable
fun rememberCopyToClipboard(label: String = "HAL Service"): (String) -> Unit {
    val context = LocalContext.current
    return remember(context, label) {
        { text: String ->
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }
}

/** Icon + text on a tonal container (spec 5.7). Not interactive (not a chip). */
@Composable
fun StatusLabel(
    status: Status,
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = defaultStatusIcon(status),
    primary: Boolean = false,
) {
    val colors = if (primary) {
        StatusColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    } else {
        statusColors(status)
    }
    Surface(
        modifier.semantics(mergeDescendants = true) { contentDescription = text },
        shape = MaterialTheme.shapes.small,
        color = colors.container,
        contentColor = colors.content,
    ) {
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
    color: Color = MaterialTheme.colorScheme.primary,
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
            color = color,
            modifier = Modifier.semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** Marks the development build / dev-only features (spec 5.6). Constant colours in both themes. */
@Composable
fun DevBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = Color(0xFFFFD43B),
        contentColor = Color(0xFF1A1A1A),
    ) {
        Text(
            stringResource(R.string.ui_dev_badge),
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Pretty-printed (2-space indent) JSON in a monospace, wrapping, selectable block with a copy button.
 * Input that is not JSON is shown as-is. Copy gives the pretty-printed text.
 */
@Composable
fun CodeBlock(
    label: String,
    code: String,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit = rememberCopyToClipboard(),
) {
    val pretty = remember(code) { prettyJson(code) }
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 12.dp, end = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { onCopy(pretty) }) {
                    Icon(Icons.Outlined.ContentCopy, stringResource(R.string.ui_copy_named, label), Modifier.size(20.dp))
                }
            }
            SelectionContainer {
                Text(
                    pretty,
                    Modifier.padding(end = 8.dp),
                    style = HalType.code,
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                )
            }
        }
    }
}

/** Label (overline) over a monospace value, with a copy button (spec 5.7). */
@Composable
fun CopyableRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    onCopy: (String) -> Unit = rememberCopyToClipboard(),
) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = { Text(label) },
        headlineContent = {
            Text(
                value,
                style = when {
                    !mono -> MaterialTheme.typography.bodyLarge
                    value.length > 26 -> HalType.monoSmall
                    else -> HalType.monoBody
                },
            )
        },
        trailingContent = {
            IconButton(onClick = { onCopy(value) }) {
                Icon(Icons.Outlined.ContentCopy, stringResource(R.string.ui_copy_named, label))
            }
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

/** One component for Hardware, Connections and Access/Tokens when the service is not running. */
@Composable
fun ServiceStoppedState(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    body: String = stringResource(R.string.ui_service_stopped_body),
) {
    EmptyState(Icons.Outlined.StopCircle, stringResource(R.string.ui_service_stopped_title), body, modifier) {
        Button(onClick = onStart) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
            Text(stringResource(R.string.ui_service_start), Modifier.padding(start = 8.dp))
        }
    }
}

/** M3 has no Banner: a tonal Card with icon, text and an optional text action (spec 5.7). */
@Composable
fun Banner(
    status: Status,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = defaultStatusIcon(status),
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val c = statusColors(status)
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = c.container, contentColor = c.content)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (actionLabel != null) {
                    TextButton(onClick = onAction, colors = ButtonDefaults.textButtonColors(contentColor = c.content)) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

/** Round tonal container behind a leading icon (list rows). Decorative. */
@Composable
fun IconCircle(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    size: Dp = 40.dp,
) {
    Box(modifier.size(size).background(container, CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.6f), tint = content)
    }
}

/**
 * The real brand mark: the launcher icon's background and foreground layers, composed like an adaptive icon.
 * The 108 dp canvas shows its central 72 dp, so the layers are drawn 1.5x the tile and clipped to a rounded square.
 */
@Composable
fun BrandTile(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
        Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(size * 1.5f))
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}

/** Centres [content] and caps its width (spec 5.4). */
@Composable
fun CenteredColumn(maxWidth: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

/** Compact read-only label/value pair (overline + value). */
@Composable
fun LabeledValue(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** Pretty-prints JSON with a 2-space indent (like the old UI's `JSONObject.toString(2)`); falls back to the raw text. */
fun prettyJson(s: String): String = try {
    if (s.trimStart().startsWith("[")) JSONArray(s).toString(2) else JSONObject(s).toString(2)
} catch (_: Exception) {
    s
}

// ---------------------------------------------------------------------------------------------
// Previews
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, widthDp = 411)
@Composable
private fun BasicsPreview() = HalTheme {
    Surface {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusLabel(Status.Ok, "Running")
                StatusLabel(Status.Warning, "Needs attention")
                StatusLabel(Status.Error, "Failed")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusLabel(Status.Neutral, "Stopped")
                StatusLabel(Status.Info, "Built-in", icon = Icons.Outlined.Memory)
                DevBadge()
            }
            Banner(Status.Warning, "Overlay permission missing", "Grant requests cannot appear over other apps.", actionLabel = "Open settings")
            CopyableRow("Local address", "127.0.0.1:8400", onCopy = {})
            CodeBlock("Result", """{"status":"ok","items":[1,2]}""", onCopy = {})
        }
    }
}
