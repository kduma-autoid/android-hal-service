package dev.duma.android.hal.plugins.newland.ns021

import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.SetupCode

/**
 * The NS021's setup codes HAL offers, from the scanner manual. Each is Code 128 starting with FNC3: without it the
 * scanner types the text like any code. A setting changes only between Enter Setup and Exit Setup, and is stored.
 */
internal object Ns021SetupCodes {
    const val ENTER = "enterSetup"
    const val EXIT = "exitSetup"
    const val HID_POS = "hidPos"
    const val KEYBOARD = "keyboard"

    private const val SETUP = "Setup mode"
    private const val INTERFACE = "USB interface (scan Enter setup first; the scanner switches and reconnects at once)"

    val all: List<SetupCode> = listOf(
        SetupCode(ENTER, "Enter setup", "Scan first: the scanner then accepts setup codes.", "@SETUPE1", readerInit = true, group = SETUP),
        SetupCode(EXIT, "Exit setup", "Scan last: stores the settings and returns to reading codes. After a USB interface code it is optional: the scanner has already switched.", "@SETUPE0", readerInit = true, group = SETUP),
        SetupCode(
            HID_POS, "USB HID POS (for HAL)",
            "HAL controls the scanner fully: triggering, settings, symbology ids. The scanner reconnects as 324F:0043; " +
                "apps without HAL no longer receive its codes as typed text.",
            "@INTERF5", readerInit = true, group = INTERFACE,
        ),
        SetupCode(
            KEYBOARD, "USB keyboard (factory)",
            "The scanner types its codes (324F:0041). HAL can still receive them, but cannot trigger or configure it.",
            "@INTERF3", readerInit = true, group = INTERFACE,
        ),
    )

    /** Shown while the scanner is attached in keyboard mode. */
    val keyboardModeNotice = PluginNotice(
        id = "keyboardMode",
        level = PluginNotice.Level.WARNING,
        title = "The NS021 is in USB keyboard mode",
        description = "HAL receives its codes, but cannot trigger it, change its settings or tell symbologies apart. " +
            "To fix it, scan these setup codes in order with the scanner: Enter setup, then USB HID POS; the scanner reconnects at once. Exit setup afterwards is optional.",
        setupCodes = listOf(ENTER, HID_POS, EXIT),
    )
}
