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
        assertEquals(TileModel(TileKind.Active, TileSubtitle.Running(8400)), SurfaceMapper.tile(map(true, attention = 1)))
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

    @Test fun `sizes pick the layout`() {
        assertEquals(WidgetLayout.Tiny, SurfaceMapper.layout(40f, 40f))
        assertEquals(WidgetLayout.Tiny, SurfaceMapper.layout(72f, 72f))
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(110f, 40f))
        assertEquals(WidgetLayout.Small, SurfaceMapper.layout(250f, 80f))
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(250f, 110f))
        assertEquals(WidgetLayout.Medium, SurfaceMapper.layout(360f, 180f))
    }
}
