package dev.duma.android.hal.service.ui.hardware

import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.duma.android.hal.contract.SetupCode
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.theme.HalType
import kotlin.math.floor
import kotlin.math.min

/** Quiet zone on each side of a Code 128 symbol, in modules (the standard asks for at least 10). */
private const val QUIET_MODULES = 10

/** Widest module drawn, in millimetres: a code of 160 modules is then about 8 cm. */
private const val MAX_MODULE_MM = 0.5f

/** The Setup codes tab: the plugin's codes grouped under their [SetupCode.group], in the plugin's order. */
@Composable
fun SetupCodeList(codes: List<SetupCode>, onShow: (String) -> Unit, modifier: Modifier = Modifier) {
    val groups = remember(codes) { codes.groupBy { it.group } }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        item(key = "intro") {
            Text(
                stringResource(R.string.hw_setup_intro),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = DetailTextMaxWidth),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        groups.forEach { (group, inGroup) ->
            if (group != null) item(key = "g-$group") { SectionHeader(group, top = 16.dp) }
            items(inGroup.size, key = { "c-" + inGroup[it].id }) { i ->
                val code = inGroup[i]
                ListItem(
                    modifier = Modifier.clickable(onClickLabel = stringResource(R.string.hw_setup_show)) { onShow(code.id) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.QrCode2, null) },
                    headlineContent = { Text(code.title) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (code.description.isNotEmpty()) Text(code.description, Modifier.widthIn(max = DetailTextMaxWidth))
                            Text(contentText(code), style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                )
            }
        }
    }
}

/** What the code encodes, with the FNC3 a reader-init code starts with spelled out. */
@Composable
private fun contentText(code: SetupCode): String =
    if (code.format == SetupCode.Format.CODE128 && code.readerInit) stringResource(R.string.hw_setup_fnc3, code.content) else code.content

/**
 * One setup code full screen, to be scanned off the display: black bars on white whatever the theme, an integer
 * number of pixels per module so every bar keeps its width, and quiet zones of at least [QUIET_MODULES]. The
 * screen stays on and at full brightness while it is shown. Back (or the arrow) closes it.
 */
@Composable
fun SetupCodeDialog(code: SetupCode, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val previous = window?.attributes?.screenBrightness
            view.keepScreenOn = true
            window?.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
            onDispose {
                view.keepScreenOn = false
                if (window != null && previous != null) window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
        Column(
            Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismiss, colors = IconButtonDefaults.iconButtonColors(contentColor = Color.Black)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.hw_setup_close))
                }
                Text(code.title, Modifier.weight(1f).padding(end = 16.dp), color = Color.Black, style = MaterialTheme.typography.titleLarge)
            }
            val modules = remember(code) {
                if (code.format == SetupCode.Format.CODE128 && Code128.canEncode(code.content)) Code128.modules(code.content, code.readerInit) else null
            }
            if (modules != null) {
                Code128Image(modules, Modifier.fillMaxWidth().padding(vertical = 24.dp).semantics { contentDescription = code.title })
            } else {
                Text(
                    stringResource(R.string.hw_setup_cannot_draw),
                    Modifier.padding(16.dp), color = Color.Black, style = MaterialTheme.typography.bodyLarge,
                )
            }
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (code.description.isNotEmpty()) {
                    Text(code.description, color = Color.Black, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = DetailTextMaxWidth))
                }
                Text(contentText(code), color = Color.Black, style = HalType.monoBody)
            }
        }
    }
}

/**
 * Draws [modules] (true = bar) across the full width: the widest whole number of pixels per module that still
 * leaves [QUIET_MODULES] free on each side, at most [MAX_MODULE_MM] wide (on a large screen a full-width code is wider
 * than a scanner's field of view) but never under 2 px, the symbol centred on whole pixels so the rest stays white.
 */
@Composable
private fun Code128Image(modules: BooleanArray, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth
        // The physical dpi when the display reports a believable one: the density bucket can be far off (a 27"
        // FLEX 3 reports 204 dpi for its 92 dpi panel).
        val xdpi = LocalContext.current.resources.displayMetrics.xdpi
        val pxPerMm = if (xdpi in 50f..1000f) xdpi / 25.4f else with(density) { 1.dp.toPx() } * 160f / 25.4f
        val maxModulePx = (pxPerMm * MAX_MODULE_MM).roundToInt().coerceAtLeast(2)
        val module = (widthPx / (modules.size + 2 * QUIET_MODULES)).coerceIn(1, maxModulePx)
        val symbolPx = modules.size * module
        val left = floor((widthPx - symbolPx) / 2f)
        // Tall enough to scan comfortably, short enough to leave the text visible (landscape especially).
        val screenPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
        val heightPx = min(symbolPx * 0.35f, screenPx * 0.4f).coerceAtLeast(module * 30f)
        Canvas(Modifier.fillMaxWidth().height(with(density) { heightPx.toDp() })) {
            var i = 0
            while (i < modules.size) {
                if (!modules[i]) { i++; continue }
                val start = i
                while (i < modules.size && modules[i]) i++
                drawRect(Color.Black, Offset(left + start * module, 0f), Size(((i - start) * module).toFloat(), size.height))
            }
        }
    }
}
