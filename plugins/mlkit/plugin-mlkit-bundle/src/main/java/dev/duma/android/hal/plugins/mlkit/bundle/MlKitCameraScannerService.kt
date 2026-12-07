package dev.duma.android.hal.plugins.mlkit.bundle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.plugins.mlkit.scanner.camera.MlKitCameraScannerPlugin

/**
 * Android Service exposing [MlKitCameraScannerPlugin] via AIDL for out-of-process usage. The CAMERA and
 * "display over other apps" permissions, and the camera foreground service, belong to this app.
 */
class MlKitCameraScannerService : Service() {
    private var wrapper: PluginServiceWrapper? = null

    override fun onBind(intent: Intent): IBinder {
        return PluginServiceWrapper(MlKitCameraScannerPlugin(applicationContext), applicationContext)
            .also { wrapper = it }
    }

    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }
}
