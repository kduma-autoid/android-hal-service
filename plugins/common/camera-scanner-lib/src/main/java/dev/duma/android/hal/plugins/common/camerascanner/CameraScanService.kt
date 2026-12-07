package dev.duma.android.hal.plugins.common.camerascanner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A foreground service of type `camera`: while it runs, Android lets the app use the camera with no window of its own.
 * It gets the camera only if started while the app has a visible window (Android may start it from the background, as
 * HAL runs a foreground service already, but with no camera), so it is started while [CameraScanActivity] is shown. It runs until [stop] (the plugin is disposed), with a low-importance notification.
 */
class CameraScanService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val started = try {
            val notification = notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException, or a SecurityException: not allowed in the background now.
            Log.i(TAG, "The camera service may not run now: $e")
            false
        }
        running = started
        waiting?.complete(started)
        if (!started) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        waiting?.complete(false)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Camera scanner", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "HAL may read barcodes with the camera"
                },
            )
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Camera scanner")
            .setContentText("HAL may read barcodes with the camera")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }

    internal companion object {
        private const val TAG = "CameraScanner"
        private const val CHANNEL_ID = "hal_camera_scanner"
        private const val NOTIFICATION_ID = 0x5ca7
        @Volatile var running = false
            private set
        @Volatile private var waiting: CompletableDeferred<Boolean>? = null

        /** Starts the service and waits until it is in the foreground; false if Android does not allow it now. */
        suspend fun start(context: Context, timeoutMs: Long): Boolean {
            if (running) return true
            val result = CompletableDeferred<Boolean>()
            waiting = result
            try {
                val intent = Intent(context, CameraScanService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
            } catch (e: Exception) {
                // ForegroundServiceStartNotAllowedException (Android 12+, in the background) or IllegalStateException.
                Log.i(TAG, "The camera service could not be started: $e")
                return false
            }
            return withTimeoutOrNull(timeoutMs) { result.await() } ?: false
        }

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, CameraScanService::class.java))
        }
    }
}
