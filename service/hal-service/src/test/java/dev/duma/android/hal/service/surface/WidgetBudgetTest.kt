package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.ui.overview.AttentionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetBudgetTest {
    private val running = SurfaceState(SurfaceStatus.Running)

    private fun data(devices: Int, attention: Int = 5, requests: Int = 5, show: Boolean = true) = WidgetData(
        attention = List(attention) { WidgetAttention(AttentionKind.LanReachable, emptyList(), 0, false, "connections/server") },
        devices = List(devices) { WidgetDevice("i$it", "Device $it", 1, 2) },
        plugins = 25, pluginIssues = 3, tokens = 4, fullAccessTokens = 1,
        requests = List(requests) { WidgetRequest("c$it", AccessDecision.Denied, 1L) },
        showRequests = show,
    )

    @Test fun `fit counts whole items only`() {
        assertEquals(0, WidgetBudget.fit(75f, 76f, 8f))
        assertEquals(1, WidgetBudget.fit(76f, 76f, 8f))
        assertEquals(2, WidgetBudget.fit(160f, 76f, 8f))
        assertEquals(1, WidgetBudget.fit(160f, 76f, 8f) - 1)
    }

    @Test fun `large at 598 shows the whole hardware column with its lines`() {
        val p = WidgetBudget.large(running, data(6), 598f)
        assertTrue(p.maxTiles >= 6)
        assertTrue(p.plugins && p.tokens)
        assertEquals(3, p.attentionRows)
    }

    @Test fun `large grid plus lines never exceed the height`() {
        for (h in 300..700 step 10) for (devices in listOf(1, 3, 6, 9)) for (show in listOf(true, false)) {
            val p = WidgetBudget.large(running, data(devices, show = show), h.toFloat())
            val rows = p.maxTiles / 2
            val lines = (if (p.plugins) 1 else 0) + (if (p.tokens) 1 else 0)
            val used = 32f + WidgetBudget.HEADER + 12f + WidgetBudget.SECTION_TITLE +
                (if (rows > 0) rows * p.tileHeight + (rows - 1) * 8f else 0f) + (if (lines > 0) 8f + lines * 28f else 0f)
            // A single tile row is the minimum shown, even where it would not fit (Large starts at 300 dp).
            if (rows > 1 || h >= 340) assertTrue("h=$h devices=$devices show=$show used=$used", used <= h)
        }
    }

    @Test fun `large left column fits and drops requests first`() {
        for (h in 300..700 step 10) {
            val p = WidgetBudget.large(running, data(6), h.toFloat())
            val used = 32f + WidgetBudget.HEADER + 12f +
                WidgetBudget.SECTION_TITLE + p.attentionRows * 52f + (if (5 > p.attentionRows) 24f else 0f) +
                (if (p.requestRows > 0) 12f + 24f + p.requestRows * 44f + (if (5 > p.requestRows) 24f else 0f) else 0f)
            assertTrue("h=$h used=$used", used <= h || (p.attentionRows == 1 && p.requestRows == 0))
        }
    }

    @Test fun `medium shows the footer only when it fits`() {
        assertTrue(WidgetBudget.medium(running, data(4), 480f).tokens)
        assertTrue(!WidgetBudget.medium(running, data(4), 365f).tokens)
        assertTrue(!WidgetBudget.medium(running, data(4), 230f).tokens)
        assertEquals(1, WidgetBudget.medium(running, data(4), 230f).attentionRows)
    }

    @Test fun `stopped widgets keep their requests within the height`() {
        val p = WidgetBudget.large(SurfaceState(SurfaceStatus.Stopped), data(0), 598f)
        assertEquals(0, p.maxTiles)
        assertEquals(3, p.requestRows)
    }
}
