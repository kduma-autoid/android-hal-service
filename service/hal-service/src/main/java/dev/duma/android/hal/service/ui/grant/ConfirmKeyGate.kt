package dev.duma.android.hal.service.ui.grant

import android.view.KeyEvent

/**
 * Keeps a barcode scanner that "types" (and ends the code with Enter) from confirming the grant dialog
 * (improvement #6). Policy, documented here because it is a security decision:
 *
 *  - Touch is never affected. Only hardware keys are.
 *  - Enter / Numpad Enter / D-pad centre / Space ("confirm keys") are CONSUMED, i.e. never reach a button,
 *    unless the user has deliberately moved focus first: a navigation key (Tab, D-pad arrows) arrived at
 *    least [dwellMs] ago and nothing but navigation keys has been pressed since.
 *  - Any other key (a character typed by a scanner) cancels that, so "Tab, scan, Enter" cannot confirm,
 *    and neither can a scanner that sends Tab as a prefix/suffix, because its Enter follows within
 *    milliseconds (< dwellMs).
 *  - Auto-repeat of a confirm key is always consumed.
 *
 * The initial focus is on the title (no button focused), so a plain Enter does nothing at all. The gate is
 * pure (no clock, no Android state) so the rules are unit-tested.
 */
class ConfirmKeyGate(private val dwellMs: Long = DWELL_MS) {
    private var navAtMs: Long? = null
    private var consumedDown = false

    /** Returns true when the event must be swallowed. Call for every hardware key event, down and up. */
    fun consume(keyCode: Int, isDown: Boolean, isRepeat: Boolean, nowMs: Long): Boolean {
        return when {
            isConfirm(keyCode) -> {
                if (isDown) {
                    val nav = navAtMs
                    consumedDown = isRepeat || nav == null || nowMs - nav < dwellMs
                }
                consumedDown // the up event follows its down
            }
            isNavigation(keyCode) -> {
                if (isDown && !isRepeat) navAtMs = nowMs
                false
            }
            isModifierOrSystem(keyCode) -> false
            else -> {
                if (isDown) navAtMs = null // typing: whatever comes next is not a deliberate confirmation
                false
            }
        }
    }

    /** For platform dialogs: `dialog.setOnKeyListener(gate::onDialogKey)`; true = swallowed. */
    fun onDialogKey(event: KeyEvent): Boolean =
        consume(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount > 0, event.eventTime)

    companion object {
        /** A human who just tabbed to a button needs longer than this to press Enter on purpose; a scanner needs far less. */
        const val DWELL_MS = 400L

        fun isConfirm(keyCode: Int) = keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_SPACE

        fun isNavigation(keyCode: Int) = keyCode == KeyEvent.KEYCODE_TAB || keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

        private val MODIFIERS = setOf(
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
            KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK, KeyEvent.KEYCODE_FUNCTION,
        )

        private fun isModifierOrSystem(keyCode: Int) = keyCode in MODIFIERS || keyCode == KeyEvent.KEYCODE_BACK
    }
}
