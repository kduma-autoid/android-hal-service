package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceMapperTest {
    private fun map(running: Boolean, lastStop: LastStop? = null, attention: Int = 0) =
        SurfaceMapper.map(running, "127.0.0.1", 8400, lastStop, attention)

    @Test fun `running without attention items is plain Running`() {
        val s = map(running = true)
        assertEquals(SurfaceStatus.Running, s.status)
        assertTrue(s.running)
        assertEquals("127.0.0.1:8400", s.address)
    }

    @Test fun `running with attention items is NeedsAttention and still running`() {
        val s = map(running = true, attention = 2)
        assertEquals(SurfaceStatus.NeedsAttention, s.status)
        assertEquals(2, s.attention)
        assertTrue(s.running)
    }

    @Test fun `stopped by the user or with no record is plain Stopped`() {
        assertEquals(SurfaceStatus.Stopped, map(false).status)
        assertEquals(SurfaceStatus.Stopped, map(false, LastStop(StopReason.User, 5)).status)
    }

    @Test fun `any stop that was not the users is Crashed and carries the time`() {
        for (reason in listOf(StopReason.Error, StopReason.System)) {
            val s = map(false, LastStop(reason, 1234L, "boom"))
            assertEquals(SurfaceStatus.Crashed, s.status)
            assertEquals(1234L, s.stoppedAtMillis)
            assertFalse(s.running)
        }
        assertNull(map(false, LastStop(StopReason.Error, 0L)).stoppedAtMillis)
    }

    @Test fun `attention is ignored while stopped`() {
        assertEquals(0, map(false, attention = 3).attention)
    }

    @Test fun `tile follows the spec table`() {
        assertEquals(TileModel(TileKind.Active, TileSubtitle.Running(8400)), SurfaceMapper.tile(map(true)))
        assertEquals(TileModel(TileKind.Active, TileSubtitle.NeedsAttention), SurfaceMapper.tile(map(true, attention = 1)))
        assertEquals(TileModel(TileKind.Inactive, TileSubtitle.TapToStart), SurfaceMapper.tile(map(false)))
        assertEquals(
            TileModel(TileKind.Inactive, TileSubtitle.CrashedTapToStart),
            SurfaceMapper.tile(map(false, LastStop(StopReason.Error, 1))),
        )
    }

    @Test fun `tile is unavailable while starting, but never once running`() {
        assertEquals(TileModel(TileKind.Unavailable, TileSubtitle.Starting), SurfaceMapper.tile(map(false), starting = true))
        assertEquals(TileKind.Active, SurfaceMapper.tile(map(true), starting = true).kind)
    }

    @Test fun `Sunmi FLEX 3 sizes measured on the launcher`() {
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(177f, 133f)) // 1x1
        assertEquals(WidgetLayout.WideShort, SurfaceMapper.layout(397f, 133f)) // 2x1
        assertEquals(WidgetLayout.TallNarrow, SurfaceMapper.layout(177f, 365f)) // 1x2
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(397f, 365f)) // 2x2
        assertEquals(WidgetLayout.Large, SurfaceMapper.layout(616f, 598f)) // 3x2
    }

    @Test fun `phone sizes`() {
        assertEquals(WidgetLayout.Tiny, SurfaceMapper.layout(57f, 102f)) // 1x1
        assertEquals(WidgetLayout.Tiny, SurfaceMapper.layout(73f, 73f))
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(150f, 80f)) // 2x1
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(180f, 90f))
        assertEquals(WidgetLayout.TallNarrow, SurfaceMapper.layout(160f, 250f)) // 2x2, 2x3
        assertEquals(WidgetLayout.WideShort, SurfaceMapper.layout(330f, 90f)) // 4x1
        assertEquals(WidgetLayout.WideShort, SurfaceMapper.layout(360f, 190f)) // 4x2
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(330f, 300f)) // 4x3
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(360f, 420f)) // 4x4
    }

    @Test fun `breakpoints are inclusive at the lower edge`() {
        assertEquals(WidgetLayout.Tiny, SurfaceMapper.layout(129f, 500f))
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(130f, 199f))
        assertEquals(WidgetLayout.TallNarrow, SurfaceMapper.layout(130f, 200f))
        assertEquals(WidgetLayout.TallNarrow, SurfaceMapper.layout(279f, 900f))
        assertEquals(WidgetLayout.WideShort, SurfaceMapper.layout(280f, 199f))
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(280f, 200f))
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(519f, 900f))
        assertEquals(WidgetLayout.Large, SurfaceMapper.layout(520f, 300f))
    }

    @Test fun `wide but not tall enough stays medium or wide-short, never large`() {
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(616f, 299f)) // tablet in landscape
        assertEquals(WidgetLayout.WideShort, SurfaceMapper.layout(900f, 150f))
    }

    @Test fun `a recent tap shows Starting until the service is up or the timeout passes`() {
        val stopped = map(false)
        val t0 = 1_000_000L
        assertEquals(SurfaceStatus.Starting, SurfaceMapper.withStarting(stopped, t0, t0 + 1).status)
        assertEquals(SurfaceStatus.Starting, SurfaceMapper.withStarting(stopped, t0, t0 + 9_999).status)
        assertEquals(SurfaceStatus.Stopped, SurfaceMapper.withStarting(stopped, t0, t0 + 10_000).status)
        assertEquals(SurfaceStatus.Stopped, SurfaceMapper.withStarting(stopped, 0, t0).status)
        assertEquals(SurfaceStatus.Stopped, SurfaceMapper.withStarting(stopped, t0, t0 - 1).status) // clock went back
        assertEquals(SurfaceStatus.Running, SurfaceMapper.withStarting(map(true), t0, t0 + 1).status)
    }

    @Test fun `a failure recorded after the tap beats Starting, an older crash does not`() {
        val t0 = 1_000_000L
        val failedAfter = map(false, LastStop(StopReason.Error, t0 + 500))
        assertEquals(SurfaceStatus.Crashed, SurfaceMapper.withStarting(failedAfter, t0, t0 + 600).status)
        val older = map(false, LastStop(StopReason.Error, t0 - 5_000))
        val s = SurfaceMapper.withStarting(older, t0, t0 + 600)
        assertEquals(SurfaceStatus.Starting, s.status)
        assertFalse(s.running)
    }

    @Test fun `starting state makes the tile unavailable`() {
        val starting = SurfaceMapper.withStarting(map(false), 10, 11)
        assertEquals(TileModel(TileKind.Unavailable, TileSubtitle.Starting), SurfaceMapper.tile(starting))
    }
}
