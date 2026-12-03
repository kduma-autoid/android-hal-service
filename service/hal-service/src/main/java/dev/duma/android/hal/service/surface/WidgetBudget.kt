package dev.duma.android.hal.service.surface

import kotlin.math.ceil
import kotlin.math.floor

/**
 * How many rows the Medium and Large widget layouts can show in the height the launcher gave the widget
 * (`LocalSize` with `SizeMode.Exact`). Nothing in a widget scrolls and RemoteViews clip, so every section is
 * sized from here: what does not fit is replaced by "+N more", never cut mid-element.
 *
 * The heights are the fixed ones the composables use (`GlanceModifier.height`); [SAFETY] absorbs the rounding of
 * the launcher's size report and the header, whose button is taller than its text.
 */
internal object WidgetBudget {
    const val SAFETY = 12f
    const val HEADER = 56f
    const val HEADER_STARTING_EXTRA = 10f
    const val SECTION_TITLE = 24f
    const val MORE_LINK = 24f
    const val ATTENTION_ROW_FULL = 52f
    const val ATTENTION_ROW_MEDIUM = 44f
    const val REQUEST_ROW_FULL = 44f
    const val REQUEST_ROW_COMPACT = 26f
    const val LINE_ROW = 28f
    const val GRID_GAP = 8f
    const val STRIP = 32f

    private fun header(state: SurfaceState) = HEADER + if (state.status == SurfaceStatus.Starting) HEADER_STARTING_EXTRA else 0f

    /** How many items of [item] dp separated by [gap] dp fit in [avail] dp. */
    fun fit(avail: Float, item: Float, gap: Float = 0f): Int = if (avail < item) 0 else floor((avail + gap) / (item + gap)).toInt()

    // ------------------------------------------------------------------ Large

    data class Large(
        val attentionRows: Int,
        val requestRows: Int,
        val showRequests: Boolean,
        val maxTiles: Int,
        val tileHeight: Float,
        val plugins: Boolean,
        val tokens: Boolean,
    )

    fun large(state: SurfaceState, data: WidgetData, heightDp: Float): Large {
        // Surface padding 16 x 2, header, the 12 dp gap below it.
        val body = heightDp - 32f - header(state) - 12f - SAFETY
        val showRequests0 = data.showRequests

        // Left column: Needs attention (running only) and Recent requests, each at least one row.
        val attNeeded = if (state.running) minOf(data.attention.size, 3).coerceAtLeast(1) else 0
        val reqNeeded = if (showRequests0) minOf(data.requests.size, 3).coerceAtLeast(1) else 0
        fun attCost(a: Int) = if (a == 0) 0f else SECTION_TITLE + a * ATTENTION_ROW_FULL + if (data.attention.size > a) MORE_LINK else 0f
        fun reqCost(r: Int, running: Boolean) =
            if (r == 0) 0f else (if (running) 12f else 0f) + SECTION_TITLE + r * REQUEST_ROW_FULL + if (data.requests.size > r) MORE_LINK else 0f
        var a = if (attNeeded > 0) 1 else 0
        var r = reqNeeded.coerceAtMost(1)
        if (attCost(a) + reqCost(r, state.running) > body) r = 0 // requests are the first to go
        var grew = true
        while (grew) {
            grew = false
            if (a < attNeeded && attCost(a + 1) + reqCost(r, state.running) <= body) { a++; grew = true }
            if (r in 1 until reqNeeded && attCost(a) + reqCost(r + 1, state.running) <= body) { r++; grew = true }
        }

        // Right column: Hardware title, tile rows, then the plugins/tokens lines.
        var maxTiles = 0
        var tileHeight = 76f
        var plugins = false
        var tokens = false
        if (state.running) {
            val avail = body - SECTION_TITLE
            val pluginLine = data.plugins > 0
            val footerLines = (if (pluginLine) 1 else 0) + 1
            // The lines after the grid have an 8 dp gap above them. Keep as many as leave room for one tile row.
            fun footer(n: Int) = if (n == 0) 0f else 8f + n * LINE_ROW
            var lines = footerLines
            while (lines > 0 && avail - footer(lines) < 76f) lines--
            plugins = pluginLine && lines == footerLines
            tokens = lines >= 1
            // With one line left keep the one that says most: plugins issues, else tokens.
            if (lines == 1 && pluginLine) { plugins = data.pluginIssues > 0; tokens = !plugins }
            val gridAvail = avail - footer(lines)
            val neededRows = ceil(data.devices.size / 2f).toInt().coerceIn(1, MAX_GRID_ROWS)
            // Taller tiles while there is room (no Recent requests section), else the compact ones.
            val candidates = if (!showRequests0) listOf(100f, 76f) else listOf(76f)
            tileHeight = candidates.firstOrNull { fit(gridAvail, it, GRID_GAP) >= neededRows } ?: 76f
            val rows = fit(gridAvail, tileHeight, GRID_GAP).coerceAtMost(MAX_GRID_ROWS)
            maxTiles = rows * 2
        }
        return Large(a, r, r > 0, maxTiles, tileHeight, plugins, tokens)
    }

    const val MAX_GRID_ROWS = 3

    // ------------------------------------------------------------------ Medium

    data class Medium(
        val attentionRows: Int,
        val strip: Boolean,
        val pluginsRow: Boolean,
        val requestRows: Int,
        val tokens: Boolean,
    )

    fun medium(state: SurfaceState, data: WidgetData, heightDp: Float): Medium {
        // Surface padding 14 x 2, header, the 6 dp gap below it.
        val body = heightDp - 28f - header(state) - 6f - SAFETY
        if (!state.running) {
            val rows = if (data.showRequests) fit(body - HARDWARE_HINT - 8f - SECTION_TITLE, REQUEST_ROW_COMPACT) else 0
            return Medium(0, false, false, rows.coerceAtMost(2), false)
        }
        fun cost(p: Medium): Float {
            var c = SECTION_TITLE + p.attentionRows.coerceAtLeast(1) * ATTENTION_ROW_MEDIUM +
                if (data.attention.size > p.attentionRows && data.attention.isNotEmpty()) MORE_LINK else 0f
            if (p.strip) c += 4f + STRIP
            if (p.pluginsRow) c += LINE_ROW
            if (p.requestRows > 0) c += 8f + SECTION_TITLE + p.requestRows * REQUEST_ROW_COMPACT +
                if (data.requests.size > p.requestRows) MORE_LINK else 0f
            if (p.tokens) c += LINE_ROW
            return c
        }
        var plan = Medium(1, data.devices.isNotEmpty(), false, 0, false)
        val reqMax = if (data.showRequests) minOf(data.requests.size, 2).coerceAtLeast(1) else 0
        val wantPlugins = data.plugins > 0 && data.pluginIssues > 0
        // In priority order; each upgrade is taken only if the whole plan still fits.
        val upgrades = listOf<(Medium) -> Medium>(
            { if (reqMax >= 1) it.copy(requestRows = 1) else it },
            { if (data.attention.size >= 2) it.copy(attentionRows = 2) else it },
            { if (reqMax >= 2) it.copy(requestRows = 2) else it },
            { if (wantPlugins) it.copy(pluginsRow = true) else it },
            { it.copy(tokens = true) },
        )
        for (up in upgrades) {
            val next = up(plan)
            if (cost(next) <= body) plan = next
        }
        return plan
    }

    private const val HARDWARE_HINT = 64f
}
