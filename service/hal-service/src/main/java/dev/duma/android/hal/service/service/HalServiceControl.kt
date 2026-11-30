package dev.duma.android.hal.service.service

import android.content.Context
import android.content.Intent
import android.os.Build
import java.net.NetworkInterface
import java.net.Inet4Address
import java.util.Collections

/**
 * Start/stop of [HalService] and the LAN lookup, shared by the classic DashboardActivity and the new
 * Compose UI so both drive the service the same way.
 */
object HalServiceControl {

    /** Starts the service as a foreground service (plain start below API 26). Idempotent. */
    fun start(context: Context) {
        val intent = Intent(context, HalService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
        else context.startService(intent)
    }

    /** Stops the service and records that the user asked for it (the Overview then shows a neutral "Stopped"). */
    fun stop(context: Context) {
        ServiceStopLog.of(context).recordUserStop()
        context.stopService(Intent(context, HalService::class.java))
    }

    /**
     * Non-loopback IPv4 addresses of this device, used to show reachable URLs when the server is
     * bound to all interfaces (development "LAN access" mode). Empty on any lookup error.
     */
    fun deviceLanAddresses(): List<String> =
        try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback }
                .flatMap { Collections.list(it.inetAddresses) }
                .filterIsInstance<Inet4Address>()
                .filterNot { it.isLoopbackAddress }
                .mapNotNull { it.hostAddress }
                .distinct()
        } catch (_: Exception) {
            emptyList()
        }
}
