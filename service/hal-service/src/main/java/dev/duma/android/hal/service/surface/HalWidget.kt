package dev.duma.android.hal.service.surface

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home-screen widget (improvement #13): one [GlanceAppWidget] with three layouts picked by size (1x1, 2x1,
 * 4x2). It never polls; [HalSurfaces.refresh] pushes a new state whenever the service changes.
 */
class HalWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(TINY, SMALL, MEDIUM))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val reader = SurfaceStateReader.get(context)
        val state = runCatching { withContext(Dispatchers.IO) { reader.read() } }
            .getOrElse { reader.readCheap() }
        provideContent { HalWidgetContent(state) }
    }

    companion object {
        val TINY = DpSize(40.dp, 40.dp)
        val SMALL = DpSize(SurfaceMapper.SMALL_MIN_WIDTH_DP.dp, 40.dp)
        val MEDIUM = DpSize(SurfaceMapper.MEDIUM_MIN_WIDTH_DP.dp, SurfaceMapper.MEDIUM_MIN_HEIGHT_DP.dp)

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
private val HalGlanceColors = ColorProviders(light = halColorScheme(dark = false), dark = halColorScheme(dark = true))

private fun day(color: Color, night: Color) = DayNightColorProvider(day = color, night = night)

private val successText get() = day(halColors(false).success, halColors(true).success)
private val warningText get() = day(halColors(false).warning, halColors(true).warning)

/** The widget body for one [state]; the layout follows [LocalSize]. */
@Composable
fun HalWidgetContent(state: SurfaceState) {
    GlanceTheme(colors = HalGlanceColors) {
        val size = LocalSize.current
        when (SurfaceMapper.layout(size.width.value, size.height.value)) {
            WidgetLayout.Tiny -> TinyContent(state, size.height.value >= SurfaceMapper.LABEL_MIN_HEIGHT_DP)
            WidgetLayout.Small -> SmallContent(state, wide = size.width.value >= SurfaceMapper.SMALL_WIDE_MIN_WIDTH_DP)
            WidgetLayout.Medium -> MediumContent(state, roomy = size.height.value >= SurfaceMapper.MEDIUM_ROOMY_HEIGHT_DP)
        }
    }
}

// ---------------------------------------------------------------- helpers

private fun badgeOf(status: SurfaceStatus) = when (status) {
    SurfaceStatus.Running -> R.drawable.widget_badge_running
    SurfaceStatus.NeedsAttention -> R.drawable.widget_badge_attention
    SurfaceStatus.Stopped, SurfaceStatus.Starting -> R.drawable.widget_badge_stopped
    SurfaceStatus.Crashed -> R.drawable.widget_badge_crashed
}

/** Widget background with the system radius (Android 12+), 16 dp before that. */
private fun GlanceModifier.widgetSurface(color: ColorProvider): GlanceModifier {
    val m = background(color)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) m.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    else m.cornerRadius(16.dp)
}

/** Tap on the whole 1x1 / 2x1 widget: start when stopped or crashed, open the app while it runs. */
@Composable
private fun tapAction(state: SurfaceState): Action =
    if (state.running || state.status == SurfaceStatus.Starting) openAction() else startAction()

@Composable
private fun openAction(): Action = actionStartActivity(HalSurfaces.openAppIntent(LocalContext.current))

@Composable
private fun startAction(): Action {
    val context = LocalContext.current
    return if (HalWidget.START_VIA_TRAMPOLINE) {
        actionStartActivity(android.content.Intent(context, ServiceStartActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } else {
        actionStartService(android.content.Intent(context, HalService::class.java), isForegroundService = true)
    }
}

private fun contentDescriptionOf(context: Context, state: SurfaceState): String {
    return when (state.status) {
        SurfaceStatus.Running -> context.getString(R.string.widget_cd_running)
        SurfaceStatus.NeedsAttention -> context.getString(R.string.widget_cd_attention, attentionText(context, state.attention))
        SurfaceStatus.Stopped -> context.getString(R.string.widget_cd_stopped)
        SurfaceStatus.Starting -> context.getString(R.string.widget_cd_starting)
        SurfaceStatus.Crashed -> context.getString(R.string.widget_cd_crashed)
    }
}

private fun attentionText(context: Context, count: Int) =
    context.resources.getQuantityString(R.plurals.widget_attention, count, count)

/** "08:52" in the user's 12/24 h format. */
private fun clock(context: Context, millis: Long) = DateFormat.getTimeFormat(context).format(Date(millis))

/** Brand tile: indigo gradient with the H mark; grey and translucent while the service is not running. */
@Composable
private fun BrandTile(size: androidx.compose.ui.unit.Dp, dimmed: Boolean) {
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
private fun BrandWithBadge(state: SurfaceState) {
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

// ---------------------------------------------------------------- 4x2

@Composable
internal fun MediumContent(state: SurfaceState, roomy: Boolean = true) {
    val context = LocalContext.current
    val crashed = state.status == SurfaceStatus.Crashed
    val fg = if (crashed) GlanceTheme.colors.onErrorContainer else GlanceTheme.colors.onSurface
    val statusText = when {
        state.running -> context.getString(R.string.widget_status_running)
        crashed -> context.getString(R.string.widget_status_crashed)
        state.status == SurfaceStatus.Starting -> context.getString(R.string.widget_status_starting)
        else -> context.getString(R.string.widget_status_stopped)
    }
    val statusColor = if (state.running) successText else fg
    val description = contentDescriptionOf(context, state)
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .widgetSurface(if (crashed) GlanceTheme.colors.errorContainer else GlanceTheme.colors.widgetBackground)
            .padding(if (roomy) 16.dp else 12.dp)
            .clickable(openAction())
            .semantics { contentDescription = description },
    ) {
        // Header: brand mark, name, status (icon + word, never colour alone).
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandTile(24.dp, dimmed = !state.running)
            Spacer(GlanceModifier.width(8.dp))
            Text(
                context.getString(R.string.tile_label),
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            val badge = if (state.status == SurfaceStatus.NeedsAttention) SurfaceStatus.Running else state.status
            Image(ImageProvider(badgeOf(badge)), contentDescription = null, modifier = GlanceModifier.size(18.dp))
            Spacer(GlanceModifier.width(4.dp))
            Text(statusText, style = TextStyle(color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
        Spacer(GlanceModifier.height(if (roomy) 4.dp else 2.dp))
        when {
            state.running -> {
                // Short medium (about 120 dp): one detail line only, and what needs attention beats the address.
                if (roomy || state.attention == 0) {
                    Text(state.address, style = TextStyle(color = fg, fontSize = 16.sp, fontFamily = FontFamily.Monospace), maxLines = 1)
                }
                if (state.attention > 0) {
                    if (roomy) Spacer(GlanceModifier.height(4.dp))
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Image(ImageProvider(R.drawable.widget_badge_attention), contentDescription = null, modifier = GlanceModifier.size(20.dp))
                        Spacer(GlanceModifier.width(8.dp))
                        Text(
                            attentionText(context, state.attention),
                            style = TextStyle(color = fg, fontSize = 14.sp),
                            maxLines = 1,
                        )
                    }
                }
            }
            crashed -> {
                val at = state.stoppedAtMillis
                Text(
                    if (at != null) context.getString(R.string.widget_stopped_unexpectedly_at, clock(context, at))
                    else context.getString(R.string.widget_stopped_unexpectedly),
                    style = TextStyle(color = fg, fontSize = 16.sp),
                    maxLines = 1,
                )
                if (roomy) Text(context.getString(R.string.widget_cant_reach), style = TextStyle(color = fg, fontSize = 12.sp), maxLines = 1)
            }
            else -> Text(context.getString(R.string.widget_cant_reach), style = TextStyle(color = fg, fontSize = 14.sp), maxLines = if (roomy) 2 else 1)
        }
        Spacer(GlanceModifier.defaultWeight())
        Row(modifier = GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (state.running) {
                Button(
                    context.getString(R.string.widget_open),
                    onClick = openAction(),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = GlanceTheme.colors.secondaryContainer,
                        contentColor = GlanceTheme.colors.onSecondaryContainer,
                    ),
                )
            } else if (state.status == SurfaceStatus.Starting) {
                Button(context.getString(R.string.widget_status_starting), onClick = openAction(), enabled = false)
            } else {
                Button(context.getString(R.string.widget_start_service), onClick = startAction())
            }
        }
    }
}
