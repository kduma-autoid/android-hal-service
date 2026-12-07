package dev.duma.android.hal.service.ui.grant

import android.view.KeyEvent.KEYCODE_A
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import android.view.KeyEvent.KEYCODE_SHIFT_LEFT
import android.view.KeyEvent.KEYCODE_SPACE
import android.view.KeyEvent.KEYCODE_TAB
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmKeyGateTest {
    private val gate = ConfirmKeyGate(dwellMs = 400)

    private fun press(key: Int, at: Long, repeat: Boolean = false): Boolean {
        val down = gate.consume(key, true, repeat, at)
        val up = gate.consume(key, false, false, at + 20)
        assertTrue("down and up must agree", down == up || repeat)
        return down
    }

    @Test fun `enter with no navigation is swallowed`() {
        assertTrue(press(KEYCODE_ENTER, 10_000))
        assertTrue(press(KEYCODE_NUMPAD_ENTER, 10_100))
        assertTrue(press(KEYCODE_DPAD_CENTER, 10_200))
    }

    @Test fun `enter after a deliberate tab goes through`() {
        assertFalse(press(KEYCODE_TAB, 1_000))
        assertFalse(press(KEYCODE_ENTER, 1_900))
    }

    @Test fun `dpad navigation arms centre`() {
        assertFalse(press(KEYCODE_DPAD_DOWN, 1_000))
        assertFalse(press(KEYCODE_DPAD_CENTER, 2_000))
    }

    @Test fun `enter right after tab is a scanner and is swallowed`() {
        assertFalse(press(KEYCODE_TAB, 1_000))
        assertTrue(press(KEYCODE_ENTER, 1_005))
    }

    @Test fun `typed characters disarm a previous navigation`() {
        press(KEYCODE_TAB, 1_000)
        press(KEYCODE_A, 5_000)
        assertTrue(press(KEYCODE_ENTER, 5_005))
        // the user has to navigate again
        press(KEYCODE_TAB, 6_000)
        assertFalse(press(KEYCODE_ENTER, 7_000))
    }

    @Test fun `modifier keys do not disarm`() {
        press(KEYCODE_TAB, 1_000)
        press(KEYCODE_SHIFT_LEFT, 1_500)
        assertFalse(press(KEYCODE_ENTER, 2_000))
    }

    @Test fun `key repeat of a confirm key is swallowed`() {
        press(KEYCODE_TAB, 1_000)
        assertTrue(gate.consume(KEYCODE_ENTER, true, true, 3_000))
    }

    @Test fun `space is gated like enter`() {
        assertTrue(press(KEYCODE_SPACE, 5_000))
        press(KEYCODE_TAB, 6_000)
        assertFalse(press(KEYCODE_SPACE, 7_000))
    }

    @Test fun `back is never consumed here`() {
        assertFalse(press(KEYCODE_BACK, 1_000))
    }
}
