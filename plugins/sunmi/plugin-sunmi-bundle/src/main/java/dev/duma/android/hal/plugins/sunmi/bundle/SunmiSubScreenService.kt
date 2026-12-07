package dev.duma.android.hal.plugins.sunmi.bundle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.sunmi.subscreen.SunmiSubScreenPlugin

/**
 * Android Service exposing [SunmiSubScreenPlugin] via AIDL for out-of-process usage
 * in the main sunmi bundle.
 */
class SunmiSubScreenService : Service() {
    private var wrapper: PluginServiceWrapper? = null

    override fun onBind(intent: Intent): IBinder {
        return PluginServiceWrapper(SunmiSubScreenPlugin(applicationContext), applicationContext)
            .also { wrapper = it }
    }

    // Unregisters the plugin's Settings observer.
    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }
}
