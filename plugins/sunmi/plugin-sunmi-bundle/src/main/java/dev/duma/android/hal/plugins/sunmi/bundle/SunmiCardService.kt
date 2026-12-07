package dev.duma.android.hal.plugins.sunmi.bundle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.sunmi.card.SunmiCardPlugin

/**
 * Android Service exposing [SunmiCardPlugin] via AIDL for out-of-process usage
 * in the main sunmi bundle.
 *
 * One plugin per service, disposed with it: the plugin force-claims the card reader, so a second
 * live instance would keep taking the reader away from the first.
 */
class SunmiCardService : Service() {
    private var wrapper: PluginServiceWrapper? = null

    override fun onBind(intent: Intent): IBinder = wrapper ?: PluginServiceWrapper(
        SunmiCardPlugin(applicationContext), applicationContext
    ).also { wrapper = it }

    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }
}
