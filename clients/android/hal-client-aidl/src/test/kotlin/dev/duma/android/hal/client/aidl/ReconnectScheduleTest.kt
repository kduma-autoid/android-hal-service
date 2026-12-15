package dev.duma.android.hal.client.aidl

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ReconnectScheduleTest {
    @Test
    fun `doubles from 500 ms and stops at the cap`() {
        val s = ReconnectSchedule.exponential(30_000)
        assertEquals(listOf(500L, 1000, 2000, 4000, 8000, 16_000, 30_000, 30_000), (0..7).map { s.delayMs(it) })
    }

    @Test
    fun `huge attempt numbers do not overflow`() {
        assertEquals(30_000L, ReconnectSchedule.exponential(30_000).delayMs(10_000))
    }

    @Test
    fun `cap below the initial delay wins`() {
        assertEquals(200L, ReconnectSchedule.exponential(200).delayMs(0))
    }
}
