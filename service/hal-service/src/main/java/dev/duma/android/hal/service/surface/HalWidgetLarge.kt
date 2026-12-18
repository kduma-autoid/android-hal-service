package dev.duma.android.hal.service.surface

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.ui.overview.AttentionKind
import dev.duma.android.hal.service.ui.shell.ShortcutTarget
import dev.duma.android.hal.service.ui.theme.halColors
import java.util.Calendar
import java.util.Date

/*
 * The four layouts above the 2x1 (improvement #13b): TallNarrow, WideShort, Medium and Large. No scrolling: every
 * section has a fixed maximum of rows and a "+N more" link, every row is a deep link into the app
 * ([HalSurfaces.deepLinkIntent]). Text is at least 11 sp and ellipsized by maxLines.
 */

// ---------------------------------------------------------------- texts and small mappings (testable)

/** Title and one-line body of an attention row, from the same strings the Overview uses. */
internal fun attentionTexts(context: Context, item: WidgetAttention): Pair<String, String> = when (item.kind) {
    AttentionKind.NotificationsOff ->
        context.getString(R.string.attention_notifications_title) to restrictedOr(context, item, R.string.attention_notifications_body)
    AttentionKind.OverlayOff ->
        context.getString(R.string.attention_overlay_title) to restrictedOr(context, item, R.string.attention_overlay_body)
    AttentionKind.KeyboardFilterOff -> context.getString(R.string.attention_keyboard_title) to when {
        item.restricted -> context.getString(R.string.attention_restricted)
        item.extraCount == 0 -> context.getString(R.string.attention_keyboard_one, item.args[0])
        else -> context.resources.getQuantityString(R.plurals.attention_keyboard_more, item.extraCount, item.args[0], item.extraCount)
    }
    AttentionKind.InterfaceProviderOff -> context.getString(R.string.attention_interface_off_title, item.args[0]) to
        context.getString(R.string.attention_interface_off_body, item.args[1], item.args[2])
    AttentionKind.InterfaceWanted -> context.getString(R.string.attention_interface_wanted_title, item.args[0]) to
        context.getString(R.string.attention_interface_wanted_body, item.args[1], item.args[2])
    AttentionKind.PermissionDenied -> context.getString(R.string.permission_denied) to item.args.joinToString(" · ")
    AttentionKind.PermissionBlocked -> context.getString(R.string.permission_settings_required) to item.args.joinToString(" · ")
    AttentionKind.PermissionTimedOut -> context.getString(R.string.permission_timed_out) to item.args.joinToString(" · ")
    AttentionKind.DriverError -> context.getString(R.string.permission_driver_error) to item.args.first()
    AttentionKind.PluginProblems -> {
        val n = item.args[0].toInt()
        context.resources.getQuantityString(R.plurals.attention_plugins_title, n, n) to context.getString(R.string.attention_plugins_body)
    }
    AttentionKind.LanReachable -> context.getString(R.string.attention_lan_title) to context.getString(R.string.attention_lan_body)
    AttentionKind.RequestsNotShown -> {
        val n = item.args[0].toIntOrNull() ?: 0
        context.resources.getQuantityString(R.plurals.attention_requests_title, n, n) to context.getString(R.string.attention_requests_body)
    }
}

private fun restrictedOr(context: Context, item: WidgetAttention, body: Int) =
    context.getString(if (item.restricted) R.string.attention_restricted else body)

internal fun deviceIconRes(interfaceId: String): Int = when (interfaceId) {
    "printer" -> R.drawable.widget_ic_dev_printer
    "barcodeScanner" -> R.drawable.widget_ic_dev_scanner
    "magneticCardReader" -> R.drawable.widget_ic_dev_card
    "scale" -> R.drawable.widget_ic_dev_scale
    "light" -> R.drawable.widget_ic_dev_light
    "demo" -> R.drawable.widget_ic_dev_demo
    else -> R.drawable.widget_ic_dev_generic
}

internal fun badgeRes(badge: DeviceBadge): Int = when (badge) {
    DeviceBadge.Ready -> R.drawable.widget_badge_running
    DeviceBadge.Partial -> R.drawable.widget_badge_attention
    DeviceBadge.Problem -> R.drawable.widget_badge_crashed
    DeviceBadge.Unavailable -> R.drawable.widget_badge_unavailable
}

internal fun deviceStatusText(context: Context, d: WidgetDevice): String =
    when (d.badge) {
        DeviceBadge.Problem -> context.getString(R.string.interfaces_provider_off)
        DeviceBadge.Unavailable -> context.getString(R.string.widget_device_unavailable)
        else -> context.getString(R.string.widget_device_ready, d.ready, d.total)
    }

/** Absolute time, because the widget is static between updates ("2 min ago" would soon be untrue): "09:12", other days "29 Nov". */
internal fun absoluteTime(context: Context, atMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val a = Calendar.getInstance().apply { timeInMillis = atMillis }
    val b = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) clock(context, atMillis)
    else DateUtils.formatDateTime(context, atMillis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
}

internal fun decisionTextRes(d: AccessDecision): Int = when (d) {
    AccessDecision.AllowedAlways -> R.string.access_rq_allowed_always
    AccessDecision.AllowedToday -> R.string.access_rq_allowed_today
    AccessDecision.Denied -> R.string.access_rq_denied
    AccessDecision.TimedOut -> R.string.access_rq_timed_out
    AccessDecision.Cancelled -> R.string.access_rq_cancelled
    AccessDecision.NotShown -> R.string.access_rq_not_shown
}

private fun decisionIconRes(d: AccessDecision): Int = when (d) {
    AccessDecision.AllowedAlways, AccessDecision.AllowedToday -> R.drawable.widget_ic_check
    AccessDecision.Denied -> R.drawable.widget_ic_block
    AccessDecision.TimedOut, AccessDecision.NotShown -> R.drawable.widget_ic_hourglass
    AccessDecision.Cancelled -> R.drawable.widget_ic_close
}

internal fun pluginsLine(context: Context, data: WidgetData): String {
    val plugins = context.resources.getQuantityString(R.plurals.widget_plugins, data.plugins, data.plugins)
    return if (data.pluginIssues > 0) {
        context.getString(R.string.widget_join, plugins, context.resources.getQuantityString(R.plurals.widget_plugins_issues, data.pluginIssues, data.pluginIssues))
    } else plugins
}

internal fun tokensLine(context: Context, data: WidgetData): String {
    val tokens = context.resources.getQuantityString(R.plurals.summary_tokens, data.tokens, data.tokens)
    return if (data.fullAccessTokens > 0) {
        context.getString(R.string.widget_join, tokens, context.resources.getQuantityString(R.plurals.summary_tokens_full, data.fullAccessTokens, data.fullAccessTokens))
    } else tokens
}

// ---------------------------------------------------------------- building blocks

@Composable
private fun link(key: String): Action = actionStartActivity(HalSurfaces.deepLinkIntent(LocalContext.current, key))

private fun ts(color: ColorProvider, size: Int, bold: Boolean = false, mono: Boolean = false) = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Medium else null,
    fontFamily = if (mono) FontFamily.Monospace else null,
)

@Composable
private fun icon(res: Int, size: Dp, tint: ColorProvider) =
    Image(ImageProvider(res), contentDescription = null, modifier = GlanceModifier.size(size), colorFilter = ColorFilter.tint(tint))

@Composable
private fun Gap(w: Dp) = Spacer(GlanceModifier.width(w))

@Composable
private fun VGap(h: Dp) = Spacer(GlanceModifier.height(h))

private fun top(dp: Dp) = GlanceModifier.fillMaxWidth().padding(top = dp)

private val SurfaceState.crashed get() = status == SurfaceStatus.Crashed

private val SurfaceState.stopped get() = status == SurfaceStatus.Stopped || status == SurfaceStatus.Crashed

@Composable
private fun foreground(state: SurfaceState) = if (state.crashed) GlanceTheme.colors.onErrorContainer else GlanceTheme.colors.onSurface

@Composable
private fun foregroundVariant(state: SurfaceState) = if (state.crashed) GlanceTheme.colors.onErrorContainer else GlanceTheme.colors.onSurfaceVariant

/** Icon + word, never colour alone. Running is green, Crashed red, Stopped and Starting neutral. */
@Composable
internal fun StatusChip(state: SurfaceState) {
    val context = LocalContext.current
    val (bg, fg) = when {
        state.running -> day(halColors(false).successContainer, halColors(true).successContainer) to
            day(halColors(false).onSuccessContainer, halColors(true).onSuccessContainer)
        state.crashed -> GlanceTheme.colors.error to GlanceTheme.colors.onError
        else -> GlanceTheme.colors.surfaceVariant to GlanceTheme.colors.onSurfaceVariant
    }
    val text = when {
        state.running -> R.string.widget_status_running
        state.crashed -> R.string.widget_status_crashed
        state.status == SurfaceStatus.Starting -> R.string.widget_status_starting
        else -> R.string.widget_status_stopped
    }
    val badge = if (state.status == SurfaceStatus.NeedsAttention) SurfaceStatus.Running else state.status
    Row(
        modifier = GlanceModifier.background(bg).cornerRadius(8.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(ImageProvider(badgeOf(badge)), contentDescription = null, modifier = GlanceModifier.size(16.dp))
        Gap(4.dp)
        Text(context.getString(text), style = ts(fg, 12, bold = true), maxLines = 1)
    }
}

/** "Open" while it runs, "Start service" when stopped or crashed, nothing while starting. */
@Composable
private fun PrimaryAction(state: SurfaceState) {
    val context = LocalContext.current
    when {
        state.running -> Button(
            context.getString(R.string.widget_open),
            onClick = link(ShortcutTarget.OVERVIEW),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
            ),
        )
        state.status == SurfaceStatus.Starting -> Unit
        else -> Button(context.getString(R.string.widget_start_service), onClick = startAction())
    }
}

/** Second line under the name: the address while running, why it is not otherwise. */
private fun subtitle(context: Context, state: SurfaceState): String = when {
    state.running || state.status == SurfaceStatus.Starting -> state.address
    state.crashed -> state.stoppedAtMillis?.let { context.getString(R.string.widget_stopped_unexpectedly_at, clock(context, it)) }
        ?: context.getString(R.string.widget_stopped_unexpectedly)
    else -> context.getString(R.string.widget_cant_reach)
}

/** Brand mark, "HAL Service", address (mono), status chip and the primary action. */
@Composable
private fun Header(state: SurfaceState, brand: Dp, titleSize: Int, withButton: Boolean = true) {
    val context = LocalContext.current
    // One Column so the parent counts a single child (RemoteViews allow at most 10 children per container).
    Column(modifier = GlanceModifier.fillMaxWidth()) {
    Row(modifier = GlanceModifier.fillMaxWidth().clickable(link(ShortcutTarget.OVERVIEW)), verticalAlignment = Alignment.CenterVertically) {
        BrandTile(brand, dimmed = !state.running)
        Gap(10.dp)
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(context.getString(R.string.tile_label), style = ts(foreground(state), titleSize, bold = true), maxLines = 1)
            Text(
                subtitle(context, state),
                style = ts(foregroundVariant(state), 12, mono = state.running || state.status == SurfaceStatus.Starting),
                maxLines = 1,
            )
        }
        Gap(8.dp)
        StatusChip(state)
        if (withButton && state.status != SurfaceStatus.Starting) {
            Gap(8.dp)
            PrimaryAction(state)
        }
    }
    if (state.status == SurfaceStatus.Starting) {
        LinearProgressIndicator(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp))
    }
    }
}

@Composable
private fun SectionTitle(text: String, key: String, withChevron: Boolean = true) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(24.dp).clickable(link(key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.primary, 12, bold = true), maxLines = 1)
        if (withChevron) icon(R.drawable.widget_ic_chevron, 16.dp, GlanceTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun MoreLink(count: Int, key: String) {
    val context = LocalContext.current
    Text(
        context.getString(R.string.widget_more, count),
        modifier = GlanceModifier.fillMaxWidth().height(24.dp).clickable(link(key)),
        style = ts(GlanceTheme.colors.primary, 12),
        maxLines = 1,
    )
}

/** One attention row, a deep link; [rowHeight] is fixed so the section never grows. */
@Composable
private fun AttentionRow(item: WidgetAttention, withBody: Boolean, rowHeight: Dp) {
    val context = LocalContext.current
    val (title, body) = attentionTexts(context, item)
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(rowHeight).clickable(link(item.target)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(R.drawable.widget_ic_warning, 20.dp, warningText)
        Gap(8.dp)
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(title, style = ts(GlanceTheme.colors.onSurface, if (withBody) 14 else 13), maxLines = 1)
            if (withBody) Text(body, style = ts(GlanceTheme.colors.onSurfaceVariant, 12), maxLines = 1)
        }
        icon(R.drawable.widget_ic_chevron, 18.dp, GlanceTheme.colors.onSurfaceVariant)
    }
}

/** Up to [max] attention rows, "+N more" to Overview, or the "Nothing needs attention" row so the section never vanishes. */
@Composable
private fun AttentionSection(data: WidgetData, max: Int, withBody: Boolean, rowHeight: Dp, title: Boolean = true) {
    val context = LocalContext.current
    // Title + at most 3 rows + "+N": always one Column, so it counts as one child of its parent.
    Column(modifier = GlanceModifier.fillMaxWidth()) {
    if (title) SectionTitle(context.getString(R.string.attention_title), ShortcutTarget.OVERVIEW, withChevron = false)
    if (data.attention.isEmpty()) {
        Row(modifier = GlanceModifier.fillMaxWidth().height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
            icon(R.drawable.widget_ic_check, 20.dp, successText)
            Gap(8.dp)
            Text(context.getString(R.string.attention_empty), style = ts(GlanceTheme.colors.onSurface, 14), maxLines = 1)
        }
    } else {
        data.attention.take(max).forEach { AttentionRow(it, withBody, rowHeight) }
        if (data.attention.size > max) MoreLink(data.attention.size - max, ShortcutTarget.OVERVIEW)
    }
    }
}

@Composable
private fun DeviceBadgeImage(d: WidgetDevice, size: Dp) =
    Image(ImageProvider(badgeRes(d.badge)), contentDescription = null, modifier = GlanceModifier.size(size))

/** Icon-only device with the shape badge bottom-end; a 32 dp touch target. */
@Composable
private fun DeviceIcon(d: WidgetDevice) {
    val context = LocalContext.current
    val description = context.getString(R.string.widget_cd_device, d.name, deviceStatusText(context, d))
    Box(
        modifier = GlanceModifier.size(32.dp).clickable(link(ShortcutTarget.interfaceKey(d.id))).semantics { contentDescription = description },
    ) {
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            icon(deviceIconRes(d.id), 22.dp, GlanceTheme.colors.onSurface)
        }
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) { DeviceBadgeImage(d, 14.dp) }
    }
}

/** The strip of device icons (problems first); more than [max] ends in "+N". */
@Composable
private fun DeviceStrip(devices: List<WidgetDevice>, max: Int = 8) {
    val overflow = devices.size > max
    val shown = if (overflow) devices.take(max - 1) else devices
    Row(modifier = GlanceModifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        // Spacing is padding, not Spacers (they count toward the 10-children limit): at most 8 children.
        shown.forEach { d -> Box(modifier = GlanceModifier.padding(end = 8.dp)) { DeviceIcon(d) } }
        if (overflow) {
            MoreLinkInline(devices.size - shown.size)
        }
    }
}

@Composable
private fun MoreLinkInline(count: Int) {
    val context = LocalContext.current
    Text(
        context.getString(R.string.widget_more, count),
        modifier = GlanceModifier.clickable(link(ShortcutTarget.HARDWARE_INTERFACES)),
        style = ts(GlanceTheme.colors.primary, 12),
        maxLines = 1,
    )
}

@Composable
private fun DeviceRow(d: WidgetDevice) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(36.dp).clickable(link(ShortcutTarget.interfaceKey(d.id))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(deviceIconRes(d.id), 20.dp, GlanceTheme.colors.onSurface)
        Gap(8.dp)
        Text(d.name, modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.onSurface, 13), maxLines = 1)
        DeviceBadgeImage(d, 16.dp)
    }
}

/** Device tile of the Large grid: icon + badge, name, "3 of 5 ready" / "No provider". */
@Composable
private fun DeviceTile(d: WidgetDevice, modifier: GlanceModifier, height: Dp, iconSize: Dp) {
    val context = LocalContext.current
    val status = deviceStatusText(context, d)
    val description = context.getString(R.string.widget_cd_device, d.name, status)
    Column(
        modifier = modifier.height(height).background(GlanceTheme.colors.surfaceVariant).cornerRadius(12.dp).padding(8.dp)
            .clickable(link(ShortcutTarget.interfaceKey(d.id))).semantics { contentDescription = description },
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            icon(deviceIconRes(d.id), iconSize, GlanceTheme.colors.onSurfaceVariant)
            Spacer(GlanceModifier.defaultWeight())
            DeviceBadgeImage(d, 16.dp)
        }
        Spacer(GlanceModifier.defaultWeight())
        Text(d.name, style = ts(GlanceTheme.colors.onSurface, 13, bold = true), maxLines = 1)
        Text(
            status,
            style = ts(if (d.ready <= 0) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant, 11),
            maxLines = 1,
        )
    }
}

@Composable
private fun MoreTile(count: Int, modifier: GlanceModifier, height: Dp) {
    val context = LocalContext.current
    Box(
        modifier = modifier.height(height).background(GlanceTheme.colors.surfaceVariant).cornerRadius(12.dp)
            .clickable(link(ShortcutTarget.HARDWARE_INTERFACES)),
        contentAlignment = Alignment.Center,
    ) {
        Text(context.getString(R.string.widget_more, count), style = ts(GlanceTheme.colors.primary, 13, bold = true), maxLines = 1)
    }
}

/** 2 columns, up to [maxTiles] tiles; above that the last tile is "+N more". */
@Composable
private fun DeviceGrid(devices: List<WidgetDevice>, maxTiles: Int, tileHeight: Dp, iconSize: Dp) {
    val overflow = devices.size > maxTiles
    val shown = if (overflow) devices.take(maxTiles - 1) else devices
    val cells: List<Pair<WidgetDevice?, Int>> = shown.map { it to 0 } + if (overflow) listOf(null to (devices.size - shown.size)) else emptyList()
    // A Column of at most 3 Rows of at most 5 children.
    Column(modifier = GlanceModifier.fillMaxWidth()) {
    cells.chunked(2).forEachIndexed { row, pair ->
        Row(modifier = GlanceModifier.fillMaxWidth().padding(top = if (row > 0) 8.dp else 0.dp)) {
            pair.forEachIndexed { i, (device, more) ->
                if (i > 0) Gap(8.dp)
                val cell = GlanceModifier.defaultWeight()
                if (device != null) DeviceTile(device, cell, tileHeight, iconSize) else MoreTile(more, cell, tileHeight)
            }
            if (pair.size == 1) {
                Gap(8.dp)
                Spacer(GlanceModifier.defaultWeight())
            }
        }
    }
    }
}

@Composable
private fun PluginsRow(data: WidgetData) {
    val context = LocalContext.current
    val key = ShortcutTarget.HARDWARE_PLUGINS
    Row(modifier = GlanceModifier.fillMaxWidth().height(28.dp).clickable(link(key)), verticalAlignment = Alignment.CenterVertically) {
        icon(R.drawable.widget_ic_memory, 18.dp, GlanceTheme.colors.onSurfaceVariant)
        Gap(8.dp)
        Text(pluginsLine(context, data), modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.onSurface, 12), maxLines = 1)
    }
}

@Composable
private fun TokensRow(data: WidgetData) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(28.dp).clickable(link(ShortcutTarget.ACCESS_TOKENS)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(R.drawable.widget_ic_key, 18.dp, GlanceTheme.colors.onSurfaceVariant)
        Gap(8.dp)
        Text(tokensLine(context, data), modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.onSurface, 12), maxLines = 1)
        icon(R.drawable.widget_ic_chevron, 16.dp, GlanceTheme.colors.onSurfaceVariant)
    }
}

/** Placeholder for hardware and tokens while the service is not running (the registries are gone). */
@Composable
private fun HardwareUnavailable(state: SurfaceState) {
    val context = LocalContext.current
    Text(
        context.getString(if (state.status == SurfaceStatus.Starting) R.string.widget_hardware_starting else R.string.widget_hardware_stopped),
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 8.dp).clickable(link(ShortcutTarget.OVERVIEW)),
        style = ts(foregroundVariant(state), 13),
        maxLines = 3,
    )
}

@Composable
private fun RequestRow(r: WidgetRequest, compact: Boolean) {
    val context = LocalContext.current
    val tint = when (r.decision) {
        AccessDecision.AllowedAlways, AccessDecision.AllowedToday -> successText
        AccessDecision.Denied -> GlanceTheme.colors.error
        AccessDecision.TimedOut, AccessDecision.NotShown -> warningText
        AccessDecision.Cancelled -> GlanceTheme.colors.onSurfaceVariant
    }
    val decision = context.getString(decisionTextRes(r.decision))
    val time = absoluteTime(context, r.atMillis)
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(if (compact) 26.dp else 44.dp).clickable(link(ShortcutTarget.ACCESS_REQUESTS)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(decisionIconRes(r.decision), if (compact) 16.dp else 18.dp, tint)
        Gap(8.dp)
        if (compact) {
            Text(r.client, modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.onSurface, 13), maxLines = 1)
            Gap(8.dp)
            Text(decision, style = ts(GlanceTheme.colors.onSurfaceVariant, 12), maxLines = 1)
        } else {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(r.client, style = ts(GlanceTheme.colors.onSurface, 14), maxLines = 1)
                Text(decision, style = ts(GlanceTheme.colors.onSurfaceVariant, 12), maxLines = 1)
            }
        }
        Gap(8.dp)
        Text(time, style = ts(GlanceTheme.colors.onSurfaceVariant, 12, mono = true), maxLines = 1)
    }
}

/** Title + the last [max] requests (or "No requests yet"). Nothing at all when the privacy switch is off. */
@Composable
private fun RequestsSection(data: WidgetData, max: Int, compact: Boolean) {
    if (!data.showRequests || max <= 0) return
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxWidth()) {
    SectionTitle(context.getString(R.string.widget_recent_requests), ShortcutTarget.ACCESS_REQUESTS)
    if (data.requests.isEmpty()) {
        Text(
            context.getString(R.string.widget_no_requests),
            modifier = GlanceModifier.fillMaxWidth().height(if (compact) 26.dp else 44.dp).clickable(link(ShortcutTarget.ACCESS_REQUESTS)),
            style = ts(GlanceTheme.colors.onSurfaceVariant, 13),
            maxLines = 1,
        )
    } else {
        data.requests.take(max).forEach { RequestRow(it, compact) }
        if (data.requests.size > max) MoreLink(data.requests.size - max, ShortcutTarget.ACCESS_REQUESTS)
    }
    }
}

/** Root with the widget background (error container when crashed) and a tap-anywhere that opens the app. */
@Composable
private fun Surface(state: SurfaceState, padding: Dp, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val description = contentDescriptionOf(context, state)
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .widgetSurface(if (state.crashed) GlanceTheme.colors.errorContainer else GlanceTheme.colors.widgetBackground)
            .padding(padding)
            .clickable(link(ShortcutTarget.OVERVIEW))
            .semantics { contentDescription = description },
    ) { content() }
}

// ---------------------------------------------------------------- TallNarrow (1x2: 177x365)

/*
 * RemoteViews allow at most 10 direct children per Row/Column/Box and Spacers count. Every layout below is a short
 * list of section Columns (each with its own bounded children), spacing is padding, and leftover height stays at the
 * bottom instead of a weighted Spacer. HalWidgetTranslationTest translates every layout to real RemoteViews.
 */

@Composable
internal fun TallNarrowContent(state: SurfaceState, data: WidgetData) {
    val context = LocalContext.current
    Surface(state, 12.dp) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Row(modifier = GlanceModifier.fillMaxWidth().clickable(link(ShortcutTarget.OVERVIEW)), verticalAlignment = Alignment.CenterVertically) {
                BrandTile(28.dp, dimmed = !state.running)
                Gap(8.dp)
                Text(context.getString(R.string.tile_label), style = ts(foreground(state), 14, bold = true), maxLines = 1)
            }
            Box(modifier = GlanceModifier.padding(top = 8.dp)) { StatusChip(state) }
            Text(
                subtitle(context, state),
                modifier = GlanceModifier.padding(top = 4.dp),
                style = ts(foregroundVariant(state), 12, mono = state.running || state.status == SurfaceStatus.Starting),
                maxLines = 1,
            )
            if (state.status == SurfaceStatus.Starting) {
                LinearProgressIndicator(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        if (state.running) {
            // At most: attention row, 4 devices, "+N".
            Column(modifier = top(8.dp)) {
                if (data.attention.isNotEmpty()) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().height(28.dp).clickable(link(ShortcutTarget.OVERVIEW)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        icon(R.drawable.widget_ic_warning, 18.dp, warningText)
                        Gap(6.dp)
                        Text(
                            attentionText(context, data.attention.size),
                            modifier = GlanceModifier.defaultWeight(),
                            style = ts(GlanceTheme.colors.onSurface, 13),
                            maxLines = 1,
                        )
                    }
                }
                data.devices.take(MAX_ROWS_TALL).forEach { DeviceRow(it) }
                if (data.devices.size > MAX_ROWS_TALL) MoreLink(data.devices.size - MAX_ROWS_TALL, ShortcutTarget.HARDWARE_INTERFACES)
            }
        }
        Box(modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp)) { PrimaryAction(state, fillWidth = true) }
    }
}

private const val MAX_ROWS_TALL = 4

/** Full-width variant for the narrow layout. */
@Composable
private fun PrimaryAction(state: SurfaceState, fillWidth: Boolean) {
    val context = LocalContext.current
    val modifier = if (fillWidth) GlanceModifier.fillMaxWidth() else GlanceModifier
    when {
        state.running -> Button(
            context.getString(R.string.widget_open),
            onClick = link(ShortcutTarget.OVERVIEW),
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
            ),
        )
        state.status == SurfaceStatus.Starting -> Unit
        else -> Button(context.getString(R.string.widget_start_service), onClick = startAction(), modifier = modifier)
    }
}

// ---------------------------------------------------------------- WideShort (2x1: 397x133)

@Composable
internal fun WideShortContent(state: SurfaceState, data: WidgetData, withStrip: Boolean) {
    val context = LocalContext.current
    Surface(state, 12.dp) {
        Header(state, brand = 28.dp, titleSize = 14)
        Column(modifier = top(6.dp)) {
            when {
                state.running -> {
                    val first = data.attention.firstOrNull()
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().height(24.dp).clickable(link(first?.target ?: ShortcutTarget.OVERVIEW)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (first != null) {
                            icon(R.drawable.widget_ic_warning, 18.dp, warningText)
                            Gap(8.dp)
                            Text(attentionTexts(context, first).first, modifier = GlanceModifier.defaultWeight(), style = ts(GlanceTheme.colors.onSurface, 13), maxLines = 1)
                            if (data.attention.size > 1) {
                                Gap(8.dp)
                                Text("+${data.attention.size - 1}", style = ts(GlanceTheme.colors.primary, 12), maxLines = 1)
                            }
                            icon(R.drawable.widget_ic_chevron, 16.dp, GlanceTheme.colors.onSurfaceVariant)
                        } else {
                            icon(R.drawable.widget_ic_check, 18.dp, successText)
                            Gap(8.dp)
                            Text(context.getString(R.string.attention_empty), style = ts(GlanceTheme.colors.onSurface, 13), maxLines = 1)
                        }
                    }
                    if (withStrip && data.devices.isNotEmpty()) {
                        Box(modifier = GlanceModifier.padding(top = 6.dp)) { DeviceStrip(data.devices) }
                    }
                }
                // Stopped, crashed, starting: the header already says why; one hint instead of hardware.
                else -> if (withStrip) HardwareUnavailable(state)
            }
        }
    }
}

// ---------------------------------------------------------------- Medium (2x2: 397x365)

@Composable
internal fun MediumContent(state: SurfaceState, data: WidgetData, heightDp: Float) {
    // The height decides how many rows fit; what does not is "+N more" (WidgetBudget).
    val plan = WidgetBudget.medium(state, data, heightDp)
    Surface(state, 14.dp) {
        Header(state, brand = 28.dp, titleSize = 14)
        Column(modifier = top(6.dp)) {
            if (state.running) {
                AttentionSection(data, max = plan.attentionRows.coerceAtLeast(1), withBody = true, rowHeight = 44.dp)
                if (plan.strip) Box(modifier = GlanceModifier.padding(top = 4.dp)) { DeviceStrip(data.devices) }
                if (plan.pluginsRow) PluginsRow(data)
            } else {
                HardwareUnavailable(state)
            }
        }
        if (plan.requestRows > 0) Box(modifier = top(8.dp)) { RequestsSection(data, max = plan.requestRows, compact = true) }
        if (plan.tokens) TokensRow(data)
    }
}

// ---------------------------------------------------------------- Large (3x2: 616x598)

@Composable
internal fun LargeContent(state: SurfaceState, data: WidgetData, heightDp: Float) {
    val context = LocalContext.current
    // Rows are budgeted from the real height (WidgetBudget); what does not fit is "+N more".
    val plan = WidgetBudget.large(state, data, heightDp)
    val iconSize = if (plan.tileHeight >= 100f) 32.dp else 24.dp
    Surface(state, 16.dp) {
        Header(state, brand = 32.dp, titleSize = 16)
        Row(modifier = top(12.dp)) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (state.running) AttentionSection(data, max = plan.attentionRows.coerceAtLeast(1), withBody = true, rowHeight = 52.dp)
                if (plan.showRequests) Box(modifier = top(if (state.running) 12.dp else 0.dp)) { RequestsSection(data, max = plan.requestRows, compact = false) }
            }
            Gap(16.dp)
            Column(modifier = GlanceModifier.defaultWeight()) {
                SectionTitle(context.getString(R.string.widget_hardware), ShortcutTarget.HARDWARE_INTERFACES)
                if (state.running) {
                    if (plan.maxTiles > 0) DeviceGrid(data.devices, maxTiles = plan.maxTiles, tileHeight = plan.tileHeight.dp, iconSize = iconSize)
                    if (plan.plugins || plan.tokens) {
                        Column(modifier = top(8.dp)) {
                            if (plan.plugins) PluginsRow(data)
                            if (plan.tokens) TokensRow(data)
                        }
                    }
                } else {
                    HardwareUnavailable(state)
                }
            }
        }
    }
}
