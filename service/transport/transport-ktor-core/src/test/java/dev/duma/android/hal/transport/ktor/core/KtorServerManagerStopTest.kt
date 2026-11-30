package dev.duma.android.hal.transport.ktor.core

import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [KtorServerManager.stop] runs on Android's main thread: it must be quick whatever the clients do. */
class KtorServerManagerStopTest {
    private val port = ServerSocket(0).use { it.localPort }
    private val requestStarted = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val manager = newManager()

    @After
    fun tearDown() {
        release.countDown()
        manager.stop()
    }

    @Test
    fun `stops quickly without clients`() {
        manager.start(port, HOST)
        assertQuick { manager.stop() }
    }

    @Test
    fun `stops quickly and disconnects an open WebSocket`() {
        manager.start(port, HOST)
        openWebSocket().use { socket ->
            assertQuick { manager.stop() }
            assertDisconnected(socket)
        }
    }

    @Test
    fun `stops quickly while a request is suspended`() {
        manager.start(port, HOST)
        request("/suspended").use { socket ->
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
            assertQuick { manager.stop() }
            assertDisconnected(socket)
        }
    }

    @Test
    fun `stops quickly while a handler blocks its thread`() {
        manager.start(port, HOST)
        request("/blocking").use {
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
            assertQuick { manager.stop() }
            // The old handler is still stuck, yet a fresh instance starts and serves on the same port.
            val next = newManager()
            next.start(port, HOST)
            openWebSocket().close()
            assertQuick { next.stop() }
        }
    }

    @Test
    fun `the port can be bound again at once, repeatedly`() {
        repeat(5) {
            val next = newManager()
            next.start(port, HOST)
            openWebSocket().use { assertQuick { next.stop() } }
        }
    }

    private fun newManager() = KtorServerManager().apply {
        addModule {
            install(WebSockets)
            routing {
                webSocket("/ws") { for (frame in incoming) Unit }
                get("/suspended") {
                    requestStarted.countDown()
                    delay(60_000)
                    call.respondText("late")
                }
                get("/blocking") {
                    requestStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    call.respondText("late")
                }
            }
        }
    }

    private fun request(path: String, headers: String = "") = Socket(HOST, port).apply {
        soTimeout = 5_000
        getOutputStream().write("GET $path HTTP/1.1\r\nHost: $HOST\r\n$headers\r\n".toByteArray())
    }

    private fun openWebSocket(): Socket = request(
        "/ws",
        "Upgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n",
    ).apply {
        val status = ByteArray(12).also { getInputStream().readNBytes(it, 0, it.size) }
        assertEquals("HTTP/1.1 101", String(status))
    }

    /** Reads to the end of the stream; a connection left open fails with a read timeout instead. */
    private fun assertDisconnected(socket: Socket) {
        try {
            socket.getInputStream().readBytes()
        } catch (e: java.net.SocketTimeoutException) {
            throw AssertionError("the client was not disconnected", e)
        } catch (_: java.net.SocketException) {
            // reset: disconnected as well
        }
    }

    private fun assertQuick(block: () -> Unit) {
        val startedAt = System.nanoTime()
        block()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        println("stop took $elapsedMs ms")
        assertTrue("stop took $elapsedMs ms", elapsedMs < 1_000)
    }

    private companion object {
        const val HOST = "127.0.0.1"
    }
}
