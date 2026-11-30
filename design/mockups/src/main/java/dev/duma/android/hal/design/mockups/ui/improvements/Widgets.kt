@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.improvements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

// ================================================================ illustration scaffolding

/** Neutral launcher wallpaper (spec #13: light #E9EBF2 -> #D5D9E6, dark #1B1C22 -> #101116). */
@Composable
private fun LauncherBackground(dark: Boolean, content: @Composable BoxScope.() -> Unit) {
    val colors = if (dark) listOf(Color(0xFF1B1C22), Color(0xFF101116)) else listOf(Color(0xFFE9EBF2), Color(0xFFD5D9E6))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colors)), content = content)
}

@Composable
private fun IllustrationCaption(modifier: Modifier = Modifier) {
    Text(
        "Illustration — not an app screen",
        modifier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Generic launcher icon: 56dp circle (surfaceContainerHigh) with a generic glyph and a label. No real logos. */
@Composable
private fun AppIcon(label: String, glyph: ImageVector?, letter: String? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.width(72.dp)) {
        val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        Box(
            Modifier.size(56.dp).background(
                if (letter != null) MaterialTheme.colorScheme.tertiaryContainer
                else if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest,
                CircleShape,
            ),
            Alignment.Center,
        ) {
            if (glyph != null) Icon(glyph, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (letter != null) Text(letter, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppIconRow(modifier: Modifier = Modifier, spacing: androidx.compose.ui.unit.Dp = 16.dp) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        AppIcon("Phone", Icons.Outlined.Call)
        AppIcon("Browser", Icons.Outlined.Language)
        AppIcon("Acme Cashier", null, letter = "A")
        AppIcon("Settings", Icons.Outlined.Settings)
    }
}

/** Android 12+ widget background: system_app_widget_background_radius = 28dp. */
@Composable
private fun WidgetSurface(modifier: Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable () -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = color, tonalElevation = 0.dp, shadowElevation = 2.dp, content = content)
}

// ================================================================ small widget (about 2x1, 180 x 72 dp)

private enum class SmallState { Running, Stopped, StoppedUnexpectedly, NeedsAttention }

@Composable
private fun SmallWidget(state: SmallState) {
    val h = HalTheme.colors
    val s = MaterialTheme.colorScheme
    val bg = if (state == SmallState.StoppedUnexpectedly) s.errorContainer else s.surfaceContainerLow
    WidgetSurface(Modifier.size(width = 180.dp, height = 72.dp), color = bg) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val (circle, glyphColor, icon, desc) = when (state) {
                SmallState.Running -> Quad(h.successContainer, h.onSuccessContainer, Icons.Outlined.CheckCircle, "Running")
                SmallState.Stopped -> Quad(s.surfaceContainerHighest, s.onSurfaceVariant, Icons.Outlined.StopCircle, "Stopped")
                SmallState.StoppedUnexpectedly -> Quad(s.error, s.onError, Icons.Outlined.Error, "Stopped unexpectedly")
                SmallState.NeedsAttention -> Quad(h.warningContainer, h.onWarningContainer, Icons.Outlined.Warning, "Needs attention")
            }
            Box(Modifier.size(40.dp).background(circle, CircleShape), Alignment.Center) {
                Icon(icon, desc, Modifier.size(24.dp), tint = glyphColor)
            }
            Column(Modifier.weight(1f)) {
                Text("HAL Service", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = if (state == SmallState.StoppedUnexpectedly) s.onErrorContainer else s.onSurface, maxLines = 1)
                when (state) {
                    SmallState.Running -> Text("Running", fontSize = 12.sp, lineHeight = 14.sp, color = s.onSurfaceVariant)
                    SmallState.Stopped -> Text("Stopped · Tap to start", fontSize = 12.sp, lineHeight = 14.sp, color = s.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    SmallState.StoppedUnexpectedly -> Text(
                        "Stopped unexpectedly · Tap to start", fontSize = 12.sp, lineHeight = 14.sp,
                        color = s.onErrorContainer, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    SmallState.NeedsAttention -> Text("Running · 2 to check", fontSize = 12.sp, lineHeight = 14.sp, color = s.onSurfaceVariant, maxLines = 2)
                }
            }
        }
    }
}

private data class Quad(val a: Color, val b: Color, val c: ImageVector, val d: String)

@Composable
fun WidgetSmallStatesIllustration() {
    LauncherBackground(dark = false) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Running" to SmallState.Running,
                "Stopped" to SmallState.Stopped,
                "Stopped unexpectedly" to SmallState.StoppedUnexpectedly,
                "Needs attention" to SmallState.NeedsAttention,
            ).forEach { (label, st) ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SmallWidget(st)
                Spacer(Modifier.height(14.dp))
            }
            Spacer(Modifier.height(8.dp))
            AppIconRow(spacing = 12.dp)
        }
        IllustrationCaption(Modifier.align(Alignment.BottomStart).padding(24.dp))
    }
}

// ================================================================ medium widget (about 4x2 / 3x2)

@Composable
private fun WidgetHeader(status: @Composable () -> Unit, nameColor: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BrandTile(24.dp)
        Text("HAL Service", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = nameColor)
        status()
    }
}

/** Running + needs attention (I-07). */
@Composable
private fun MediumWidgetRunning(modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    WidgetSurface(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            WidgetHeader({ StatusLabel(Status.Ok, "Running") }, s.onSurface)
            Text(FakeData.LOCAL_ADDRESS, style = HalType.monoBody.copy(fontSize = 16.sp), color = s.onSurface)
            Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Warning, null, Modifier.size(20.dp), tint = HalTheme.colors.warning)
                Text("2 things need attention", Modifier.weight(1f), fontSize = 14.sp, color = s.onSurface)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = s.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = {}, Modifier.height(36.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Open") }
            }
        }
    }
}

/** Stopped / stopped unexpectedly (I-08). */
@Composable
private fun MediumWidgetStopped(modifier: Modifier, unexpected: Boolean) {
    val s = MaterialTheme.colorScheme
    WidgetSurface(modifier, color = if (unexpected) s.errorContainer else s.surfaceContainerLow) {
        val fg = if (unexpected) s.onErrorContainer else s.onSurface
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            WidgetHeader(
                { if (unexpected) StatusLabel(Status.Error, "Stopped") else StatusLabel(Status.Neutral, "Stopped") },
                fg,
            )
            if (unexpected) {
                Text("Stopped unexpectedly · 08:52", fontSize = 16.sp, color = fg)
                Text("Apps can't reach hardware.", fontSize = 12.sp, color = fg)
            } else {
                Text("Apps can't reach hardware.", fontSize = 14.sp, color = fg, modifier = Modifier.padding(vertical = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = {}, Modifier.height(36.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("Start service", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** I-07: terminal home screen (FLEX 3, 1506x847dp), light. */
@Composable
fun WidgetMediumTerminalIllustration() {
    LauncherBackground(dark = false) {
        AppIconRow(Modifier.padding(start = 48.dp, top = 48.dp), spacing = 40.dp)
        MediumWidgetRunning(Modifier.offset(x = 48.dp, y = 200.dp).size(width = 360.dp, height = 160.dp))
        IllustrationCaption(Modifier.align(Alignment.BottomEnd).padding(24.dp))
    }
}

/** I-08: phone home screen, dark: stopped unexpectedly, then plain stopped. */
@Composable
fun WidgetMediumPhoneIllustration() {
    LauncherBackground(dark = true) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            AppIconRow(spacing = 12.dp)
            MediumWidgetStopped(Modifier.size(width = 363.dp, height = 160.dp), unexpected = true)
            MediumWidgetStopped(Modifier.size(width = 363.dp, height = 160.dp), unexpected = false)
        }
        IllustrationCaption(Modifier.align(Alignment.BottomStart).padding(24.dp))
    }
}
