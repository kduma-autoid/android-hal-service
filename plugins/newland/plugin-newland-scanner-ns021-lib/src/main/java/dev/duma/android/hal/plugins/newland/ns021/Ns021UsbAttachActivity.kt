package dev.duma.android.hal.plugins.newland.ns021

import android.app.Activity
import android.os.Bundle

/**
 * Target of `USB_DEVICE_ATTACHED` for the NS021. It shows nothing and closes at once: its only purpose is Android's
 * "always open with" choice, which grants this app USB access on every later attach. Each USB mode is its own device
 * to Android, so the choice is made once per mode.
 */
class Ns021UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
