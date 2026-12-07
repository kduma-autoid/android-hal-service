package dev.duma.android.hal.plugins.newland.bundle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.newland.cem200.NewlandCem200ScannerPlugin

/**
 * Android Service exposing [NewlandCem200ScannerPlugin] via AIDL for out-of-process usage. hal-service binds it while
 * running, which keeps this process, and the scanner's USB connection, alive. The USB permission is held by this app.
 */
class NewlandCem200ScannerService : Service() {
    private var wrapper: PluginServiceWrapper? = null

    override fun onBind(intent: Intent): IBinder {
        return PluginServiceWrapper(NewlandCem200ScannerPlugin(applicationContext), applicationContext)
            .also { wrapper = it }
    }

    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }
}
