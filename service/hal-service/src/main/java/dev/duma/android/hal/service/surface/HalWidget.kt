package dev.duma.android.hal.service.surface

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.unit.ColorProvider
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.theme.halColorScheme
import dev.duma.android.hal.service.ui.theme.halColors
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home-screen widget (improvements #13 and #13b): one [GlanceAppWidget] with six layouts (Tiny, Small, TallNarrow,
 * WideShort, Medium, Large) picked from width AND height by [SurfaceMapper.layout]. It never polls;
 * [HalSurfaces.refresh] pushes a new state whenever the service, the needs-attention list or the access log changes.
 *
 * Size mode: [SizeMode.Exact]. `Responsive` picks one of a few declared sizes and reports that declared size in
 * `LocalSize`, and how Glance chooses between sizes that fit in two dimensions is not documented (spike #19). With
 * `Exact` `LocalSize` is the size the launcher really gave the widget (177x133 .. 616x598 dp on the Sunmi FLEX 3), so
 * the table in #13b is applied to real numbers and cannot be skewed by the nearest declared size.
 */
class HalWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val reader = SurfaceStateReader.get(context)
        val firstRevision = HalSurfaces.revision.value
        // Room (the latest access requests) and the registries are read here, off the main thread.
        val first = load(reader)
        provideContent {
            // A session that is already running is recomposed by updateAll, not restarted: re-read the model then.
            var model by remember { mutableStateOf(first) }
            val revision by HalSurfaces.revision.collectAsState()
            LaunchedEffect(revision) {
                if (revision != firstRevision) model = load(reader)
            }
            HalWidgetContent(model.state, model.data)
        }
    }

    private suspend fun load(reader: SurfaceStateReader): WidgetModel =
        try {
            withContext(Dispatchers.IO) { reader.readWidget() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            WidgetModel(reader.readCheap(), WidgetData.Empty)
        }

    companion object {

        /**
         * true = a tap on Start goes through the invisible [ServiceStartActivity], which starts the service
         * and records "starting since" so the widget shows "Starting…" at once (the service itself only
         * reports in after onCreate). false = `actionStartService(isForegroundService = true)` straight
         * from the widget: no feedback until the service is up (spike #16).
         */
        const val START_VIA_TRAMPOLINE = true
    }
}

/** Fixed brand scheme, no dynamic colour (same reasons as in the app); light/dark follows the system. */
internal val HalGlanceColors = ColorProviders(light = halColorScheme(dark = false), dark = halColorScheme(dark = true))

internal fun day(color: Color, night: Color) = DayNightColorProvider(day = color, night = night)

internal val successText get() = day(halColors(false).success, halColors(true).success)
internal val warningText get() = day(halColors(false).warning, halColors(true).warning)

/** The widget body for one [state]; the layout follows [LocalSize]. */
@Composable
fun HalWidgetContent(state: SurfaceState, data: WidgetData = WidgetData.Empty) {
    GlanceTheme(colors = HalGlanceColors) {
        val size = LocalSize.current
        val height = size.height.value
        when (SurfaceMapper.layout(size.width.value, height)) {
            WidgetLayout.Tiny -> TinyContent(state, height >= SurfaceMapper.LABEL_MIN_HEIGHT_DP)
            WidgetLayout.Small -> SmallContent(state, wide = size.width.value >= SurfaceMapper.SMALL_WIDE_MIN_WIDTH_DP)
            WidgetLayout.TallNarrow -> TallNarrowContent(state, data)
            WidgetLayout.WideShort -> WideShortContent(state, data, withStrip = height >= SurfaceMapper.STRIP_MIN_HEIGHT_DP)
            WidgetLayout.Medium -> MediumContent(state, data, height)
            WidgetLayout.Large -> LargeContent(state, data, height)
        }
    }
}

// ---------------------------------------------------------------- helpers

internal fun badgeOf(status: SurfaceStatus) = when (status) {
    SurfaceStatus.Running -> R.drawable.widget_badge_running
    SurfaceStatus.NeedsAttention -> R.drawable.widget_badge_attention
    SurfaceStatus.Stopped, SurfaceStatus.Starting -> R.drawable.widget_badge_stopped
    SurfaceStatus.Crashed -> R.drawable.widget_badge_crashed
}

/** Widget background with the system radius (Android 12+), 16 dp before that. */
internal fun GlanceModifier.widgetSurface(color: ColorProvider): GlanceModifier {
    val m = background(color)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) m.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    else m.cornerRadius(16.dp)
}

/** Tap on the whole 1x1 / 2x1 widget: start when stopped or crashed, open the app while it runs. */
@Composable
internal fun tapAction(state: SurfaceState): Action =
    if (state.running || state.status == SurfaceStatus.Starting) openAction() else startAction()

@Composable
internal fun openAction(): Action = actionStartActivity(HalSurfaces.openAppIntent(LocalContext.current))

@Composable
internal fun startAction(): Action {
    val context = LocalContext.current
    return if (HalWidget.START_VIA_TRAMPOLINE) {
        actionStartActivity(android.content.Intent(context, ServiceStartActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } else {
        actionStartService(android.content.Intent(context, HalService::class.java), isForegroundService = true)
    }
}

internal fun contentDescriptionOf(context: Context, state: SurfaceState): String {
    return when (state.status) {
        SurfaceStatus.Running -> context.getString(R.string.widget_cd_running)
        SurfaceStatus.NeedsAttention -> context.getString(R.string.widget_cd_attention, attentionText(context, state.attention))
        SurfaceStatus.Stopped -> context.getString(R.string.widget_cd_stopped)
        SurfaceStatus.Starting -> context.getString(R.string.widget_cd_starting)
        SurfaceStatus.Crashed -> context.getString(R.string.widget_cd_crashed)
    }
}

internal fun attentionText(context: Context, count: Int) =
    context.resources.getQuantityString(R.plurals.widget_attention, count, count)

/** "08:52" in the user's 12/24 h format. */
internal fun clock(context: Context, millis: Long) = DateFormat.getTimeFormat(context).format(Date(millis))

/** Brand tile: indigo gradient with the H mark; grey and translucent while the service is not running. */
@Composable
internal fun BrandTile(size: androidx.compose.ui.unit.Dp, dimmed: Boolean) {
    Box(
        modifier = GlanceModifier.size(size)
            .background(ImageProvider(if (dimmed) R.drawable.widget_brand_bg_dim else R.drawable.widget_brand_bg)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_stat_hal),
            contentDescription = null,
            modifier = GlanceModifier.size(size * 0.62f),
            colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
        )
    }
}

/** Brand tile with the state badge bottom-end: shape and symbol say the state, colour only adds to it. */
@Composable
internal fun BrandWithBadge(state: SurfaceState) {
    Box(modifier = GlanceModifier.size(48.dp, 46.dp)) {
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            BrandTile(40.dp, dimmed = !state.running)
        }
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
            Image(ImageProvider(badgeOf(state.status)), contentDescription = null, modifier = GlanceModifier.size(22.dp))
        }
    }
}

// ---------------------------------------------------------------- 1x1

@Composable
internal fun TinyContent(state: SurfaceState, showLabel: Boolean) {
    val context = LocalContext.current
    val label = when (state.status) {
        SurfaceStatus.Running -> context.getString(R.string.widget_status_running)
        SurfaceStatus.NeedsAttention -> context.getString(R.string.widget_label_check)
        SurfaceStatus.Stopped -> context.getString(R.string.widget_label_start)
        SurfaceStatus.Starting -> context.getString(R.string.widget_status_starting)
        SurfaceStatus.Crashed -> context.getString(R.string.widget_status_crashed)
    }
    val description = contentDescriptionOf(context, state)
    Box(
        modifier = GlanceModifier.fillMaxSize()
            .widgetSurface(GlanceTheme.colors.widgetBackground)
            .clickable(tapAction(state))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            BrandWithBadge(state)
            if (showLabel) {
                Spacer(GlanceModifier.height(2.dp))
                Text(label, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 11.sp), maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- 2x1

@Composable
internal fun SmallContent(state: SurfaceState, wide: Boolean = false) {
    val context = LocalContext.current
    val crashed = state.status == SurfaceStatus.Crashed
    val (line1, line2) = when (state.status) {
        SurfaceStatus.Running -> context.getString(R.string.tile_label) to context.getString(R.string.widget_status_running)
        SurfaceStatus.NeedsAttention ->
            context.getString(R.string.tile_label) to context.getString(R.string.widget_running_to_check, state.attention)
        SurfaceStatus.Stopped -> context.getString(R.string.widget_status_stopped) to context.getString(R.string.widget_tap_to_start)
        SurfaceStatus.Crashed -> context.getString(R.string.widget_status_crashed) to context.getString(R.string.widget_tap_to_start)
        SurfaceStatus.Starting -> context.getString(R.string.tile_label) to context.getString(R.string.widget_status_starting)
    }
    // A wide-but-short widget (2x1 on a wide-celled launcher) has room for one more line; no button, the whole widget is the tap target.
    val detail = if (!wide) null else when (state.status) {
        SurfaceStatus.Running, SurfaceStatus.NeedsAttention -> state.address
        SurfaceStatus.Crashed -> state.stoppedAtMillis?.let { context.getString(R.string.widget_stopped_unexpectedly_at, clock(context, it)) }
            ?: context.getString(R.string.widget_stopped_unexpectedly)
        SurfaceStatus.Stopped -> context.getString(R.string.widget_cant_reach)
        SurfaceStatus.Starting -> null
    }
    val onBackground = if (crashed) GlanceTheme.colors.onErrorContainer else GlanceTheme.colors.onSurface
    val secondary = when (state.status) {
        SurfaceStatus.Stopped -> GlanceTheme.colors.primary
        SurfaceStatus.Crashed -> GlanceTheme.colors.onErrorContainer
        else -> GlanceTheme.colors.onSurfaceVariant
    }
    val description = contentDescriptionOf(context, state)
    Row(
        modifier = GlanceModifier.fillMaxSize()
            .widgetSurface(if (crashed) GlanceTheme.colors.errorContainer else GlanceTheme.colors.widgetBackground)
            .padding(12.dp)
            .clickable(tapAction(state))
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandWithBadge(state)
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(line1, style = TextStyle(color = onBackground, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text(line2, style = TextStyle(color = secondary, fontSize = 12.sp), maxLines = if (detail != null) 1 else 2)
            if (detail != null) {
                Text(detail, style = TextStyle(color = onBackground, fontSize = 12.sp), maxLines = 1)
            }
        }
    }
}
