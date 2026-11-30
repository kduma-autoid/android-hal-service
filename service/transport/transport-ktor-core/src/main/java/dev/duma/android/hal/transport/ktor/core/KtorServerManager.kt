package dev.duma.android.hal.transport.ktor.core

import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import java.net.BindException
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * Response header naming the interface provider that handled a call. Shared so the transport that
 * writes it and the CORS config that exposes it cannot drift apart — they did, and the browser
 * silently read `undefined` for every HTTP call.
 */
const val HAL_PROVIDER_HEADER = "X-Hal-Provider"

/**
 * Manages a single shared Ktor embedded server for all Ktor-based transports.
 * transport-ws and transport-http register their routing modules via [addModule],
 * then hal-service calls [start] after all modules are registered.
 * This avoids multiple Ktor servers on different ports.
 */
class KtorServerManager {
    private var server: ApplicationEngine? = null

    /** Parent of every call of [server]. Not its application's job: calls are not children of that. */
    private var calls: Job? = null
    private val modules = mutableListOf<Application.() -> Unit>()
    private var started = false

    val isRunning: Boolean get() = started
    val hasModules: Boolean get() = modules.isNotEmpty()

    /**
     * Register a Ktor application module (routing, WebSocket, etc.).
     * Must be called before [start].
     */
    fun addModule(module: Application.() -> Unit) {
        check(!started) { "Cannot add modules after server started" }
        modules.add(module)
    }

    /**
     * Start the Ktor server with all registered modules.
     * Called by hal-service after all transports have registered their modules.
     *
     * @param host bind address. Defaults to all interfaces; hal-service passes localhost for
     *   production builds and the configured address for development builds.
     */
    fun start(port: Int, host: String = "0.0.0.0") {
        check(!started) { "Server already started" }
        var attempt = 1
        while (true) {
            try {
                val job = SupervisorJob()
                server = createServer(port, host, job).start(wait = false)
                calls = job
                break
            } catch (e: BindException) {
                // A server stopped a moment ago may still be closing its socket, see [stop].
                if (attempt++ == BIND_ATTEMPTS) throw e
                Thread.sleep(BIND_RETRY_MS)
            }
        }
        started = true
    }

    private fun createServer(port: Int, host: String, parent: Job): ApplicationEngine =
        CoroutineScope(parent).embeddedServer(Netty, host = host, port = port) {
            install(ContentNegotiation) { json() }
            install(CORS) {
                anyHost()
                allowHeader(HttpHeaders.ContentType)
                allowHeader(HttpHeaders.Authorization)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Get)
                // Fetch hides every non-safelisted response header cross-origin, so without this the
                // browser reads `undefined` and an interface call over HTTP never reports which
                // provider handled it — the WS path does. That is the demo's exact setup.
                exposeHeader(HAL_PROVIDER_HEADER)
            }
            modules.forEach { it(this) }
        }

    /**
     * Stops the Ktor server without waiting for it. Called on the main thread when the service is
     * destroyed: running calls are cancelled and the listening socket closes right away, the rest
     * finishes in the background (connections drop after about 1 s). Waiting would freeze the UI for over 2 s, because Ktor's grace
     * period is Netty's *quiet* period, which each event loop group sits out in full even when idle.
     *
     * The calls (an open WebSocket is one) are cancelled first and the grace period kept, so that
     * their coroutines finish while the event loops still run. One that resumes on a terminated loop
     * fails with an uncaught RejectedExecutionException, which kills the process.
     */
    fun stop() {
        val stopping = server ?: return
        server = null
        started = false
        calls?.cancel()
        calls = null
        thread(name = "hal-ktor-stop", isDaemon = true) {
            try {
                stopping.stop(gracePeriodMillis = 1000, timeoutMillis = 2000)
            } catch (e: Exception) {
                stopping.environment.log.warn("Server did not stop cleanly", e)
            }
        }
    }

    private companion object {
        const val BIND_ATTEMPTS = 20
        const val BIND_RETRY_MS = 50L
    }
}
