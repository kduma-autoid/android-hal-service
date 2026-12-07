package dev.duma.android.hal.service.service

import android.content.Context
import kotlinx.coroutines.delay
import java.net.NetworkInterface
import java.net.Inet4Address
import java.util.Collections

/**
 * Start/stop of [HalService] and the LAN lookup, used by the Compose UI.
 */
object HalServiceControl {

    /** Starts the service as a foreground service. Idempotent; see [HalServiceLauncher]. */
    fun start(context: Context) = HalServiceLauncher.start(context)

    /**
     * Stops the service and records that the user asked for it (the Overview then shows a neutral
     * "Stopped"). A Stop that comes before the service reached the foreground is deferred by
     * [HalServiceLauncher]; the service records the user stop itself when it carries it out.
     */
    fun stop(context: Context) {
        // Stopping a service that is not running must not overwrite why it stopped earlier (Error, System).
        if (HalService.isServiceRunning) ServiceStopLog.of(context).recordUserStop()
        HalServiceLauncher.stop(context)
    }

    /**
     * Stops the service and starts a fresh instance, so configuration read once at start (bind address,
     * port) takes effect. Waits up to 3 s for the old instance to tear down.
     */
    suspend fun restart(context: Context) {
        stop(context)
        var waited = 0
        while (HalService.isServiceRunning && waited < 3000) {
            delay(100)
            waited += 100
        }
        delay(200)
        start(context)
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
