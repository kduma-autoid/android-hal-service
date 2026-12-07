package dev.duma.android.hal.plugins.newland.cem200

import android.app.Activity
import android.os.Bundle

/**
 * Target of `USB_DEVICE_ATTACHED` for the CEM200. It shows nothing and closes at once: its only purpose is Android's
 * "always open with" choice, which grants this app USB access on every later attach.
 */
class Cem200UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
