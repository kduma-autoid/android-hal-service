package dev.duma.android.hal.plugins.sunmi.card

import android.app.Activity
import android.os.Bundle

/**
 * Started by the system when the card reader is attached and this app is its default handler.
 * It exists only so the USB permission dialog can offer "always"; the plugin picks the reader up
 * through its own attach receiver, so this just closes.
 */
class SunmiCardUsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
