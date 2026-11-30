@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.improvements

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.text.style.TextAlign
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
private fun AppIcon(label: String, glyph: ImageVector?, letter: String? = null, width: androidx.compose.ui.unit.Dp = 72.dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.width(width)) {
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
private fun AppIconRow(modifier: Modifier = Modifier, spacing: androidx.compose.ui.unit.Dp = 16.dp, iconWidth: androidx.compose.ui.unit.Dp = 72.dp) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        AppIcon("Phone", Icons.Outlined.Call, width = iconWidth)
        AppIcon("Browser", Icons.Outlined.Language, width = iconWidth)
        AppIcon("Acme Cashier", null, letter = "A", width = iconWidth)
        AppIcon("Settings", Icons.Outlined.Settings, width = iconWidth)
    }
}

/** Android 12+ widget background: system_app_widget_background_radius = 28dp. */
@Composable
private fun WidgetSurface(modifier: Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable () -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = color, tonalElevation = 0.dp, shadowElevation = 2.dp, content = content)
}

// ================================================================ small widgets (1x1 = 72 x 72 dp, 2x1 = 180 x 72 dp)

/** The four states shown in I-06. */
private enum class SmallState { Running, NeedsAttention, Stopped, Crashed }

private val TriangleShape = GenericShape { size, _ ->
    moveTo(size.width / 2f, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
}

private val OctagonShape = GenericShape { size, _ ->
    val w = size.width; val h = size.height; val c = 0.29f
    moveTo(w * c, 0f); lineTo(w * (1 - c), 0f); lineTo(w, h * c); lineTo(w, h * (1 - c))
    lineTo(w * (1 - c), h); lineTo(w * c, h); lineTo(0f, h * (1 - c)); lineTo(0f, h * c); close()
}

/** Brand tile, desaturated and at 60% alpha for Stopped / Crashed (spec #13: third, independent signal). */
@Composable
private fun DimmedBrandTile(size: androidx.compose.ui.unit.Dp, dimmed: Boolean) {
    if (!dimmed) { BrandTile(size); return }
    Box(
        Modifier.drawWithContent {
            drawIntoCanvas { canvas ->
                val paint = Paint().apply {
                    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    alpha = 0.6f
                }
                canvas.saveLayer(Rect(Offset.Zero, this.size), paint)
                drawContent()
                canvas.restore()
            }
        },
    ) { BrandTile(size) }
}

/** State badge: shape + symbol differ per state (colour is secondary). 22dp outer = 18dp fill + 2dp white ring. */
@Composable
private fun StateBadge(state: SmallState, modifier: Modifier = Modifier) {
    val h = HalTheme.colors
    val s = MaterialTheme.colorScheme
    val shape: Shape = when (state) {
        SmallState.Running -> CircleShape
        SmallState.NeedsAttention -> TriangleShape
        SmallState.Stopped -> RoundedCornerShape(5.dp)
        SmallState.Crashed -> OctagonShape
    }
    val fill = when (state) {
        SmallState.Running -> h.success
        SmallState.NeedsAttention -> h.warning
        SmallState.Stopped -> s.surfaceContainerHighest
        SmallState.Crashed -> s.error
    }
    val fg = when (state) {
        SmallState.Running -> h.onSuccess
        SmallState.NeedsAttention -> h.onWarning
        SmallState.Stopped -> s.onSurface
        SmallState.Crashed -> s.onError
    }
    val outer = if (state == SmallState.NeedsAttention) 26.dp else 22.dp
    Box(modifier.size(outer).background(fill, shape).border(2.dp, Color.White, shape), Alignment.Center) {
        val icon = Modifier.size(14.dp)
        when (state) {
            SmallState.Running -> Icon(Icons.Outlined.Check, "Running", icon, tint = fg)
            SmallState.NeedsAttention -> Text(
                "!", Modifier.offset(y = 2.dp), color = fg, fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.ExtraBold,
            )
            SmallState.Stopped -> Icon(Icons.Outlined.PlayArrow, "Stopped", icon, tint = fg)
            SmallState.Crashed -> Icon(Icons.Outlined.Close, "Crashed", Modifier.size(13.dp), tint = fg)
        }
    }
}

/** 1x1 launcher cell: brand tile (40dp) with state badge bottom-end, and a self-drawn 11sp label. */
@Composable
private fun TinyWidget(state: SmallState) {
    val s = MaterialTheme.colorScheme
    val label = when (state) {
        SmallState.Running -> "Running"
        SmallState.NeedsAttention -> "Check"
        SmallState.Stopped -> "Start"
        SmallState.Crashed -> "Crashed"
    }
    Surface(Modifier.size(72.dp), shape = RoundedCornerShape(20.dp), color = s.surfaceContainerLow, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(width = 48.dp, height = 46.dp)) {
                DimmedBrandTile(40.dp, dimmed = state == SmallState.Stopped || state == SmallState.Crashed)
                StateBadge(state, Modifier.align(Alignment.BottomEnd))
            }
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = s.onSurface, maxLines = 1)
        }
    }
}

/** 2x1 widget. Stopped / Crashed: line 1 is the state name, line 2 is the call to action. */
@Composable
private fun SmallWidget(state: SmallState) {
    val h = HalTheme.colors
    val s = MaterialTheme.colorScheme
    val crashed = state == SmallState.Crashed
    WidgetSurface(Modifier.size(width = 180.dp, height = 72.dp), color = if (crashed) s.errorContainer else s.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val (circle, glyphColor, icon, desc) = when (state) {
                SmallState.Running -> Quad(h.successContainer, h.onSuccessContainer, Icons.Outlined.CheckCircle, "Running")
                SmallState.NeedsAttention -> Quad(h.warningContainer, h.onWarningContainer, Icons.Outlined.Warning, "Needs attention")
                SmallState.Stopped -> Quad(s.surfaceContainerHighest, s.onSurfaceVariant, Icons.Outlined.StopCircle, "Stopped")
                SmallState.Crashed -> Quad(s.error, s.onError, Icons.Outlined.Error, "Crashed")
            }
            Box(Modifier.size(40.dp).background(circle, CircleShape), Alignment.Center) {
                Icon(icon, desc, Modifier.size(24.dp), tint = glyphColor)
            }
            val (line1, line2) = when (state) {
                SmallState.Running -> "HAL Service" to "Running"
                SmallState.NeedsAttention -> "HAL Service" to "Running · 2 to check"
                SmallState.Stopped -> "Stopped" to "Tap to start"
                SmallState.Crashed -> "Crashed" to "Tap to start"
            }
            val c1 = if (crashed) s.onErrorContainer else s.onSurface
            val c2 = when (state) {
                SmallState.Stopped -> s.primary
                SmallState.Crashed -> s.onErrorContainer
                else -> s.onSurfaceVariant
            }
            Column(Modifier.weight(1f)) {
                Text(line1, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = c1, maxLines = 1)
                Text(line2, fontSize = 12.sp, lineHeight = 14.sp, color = c2, maxLines = 2)
            }
        }
    }
}

private data class Quad(val a: Color, val b: Color, val c: ImageVector, val d: String)

@Composable
fun WidgetSmallStatesIllustration() {
    LauncherBackground(dark = false) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val st = MaterialTheme.typography.labelMedium
                val c = MaterialTheme.colorScheme.onSurfaceVariant
                Spacer(Modifier.width(80.dp))
                Text("1×1", Modifier.width(72.dp), style = st, color = c, textAlign = TextAlign.Center)
                Text("2×1", Modifier.width(180.dp), style = st, color = c, textAlign = TextAlign.Center)
            }
            listOf(
                "Running" to SmallState.Running,
                "Needs attention" to SmallState.NeedsAttention,
                "Stopped" to SmallState.Stopped,
                "Crashed" to SmallState.Crashed,
            ).forEach { (label, st) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.width(80.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    TinyWidget(st)
                    SmallWidget(st)
                }
            }
            Spacer(Modifier.height(8.dp))
            AppIconRow(spacing = 0.dp, iconWidth = 84.dp)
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
