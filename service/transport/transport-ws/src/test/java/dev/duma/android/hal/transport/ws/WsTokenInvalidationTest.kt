package dev.duma.android.hal.transport.ws

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WsTokenInvalidationTest {

    private class Handler : CommandHandler {
        /** Runs inside validateToken, before it answers: models a revocation landing mid-authenticate. */
        @Volatile var duringValidate: ((String) -> Unit)? = null
        val tokens: MutableMap<String, Long?> = java.util.Collections.synchronizedMap(HashMap<String, Long?>())
        val listeners = CopyOnWriteArrayList<(String, String) -> Unit>()

        override suspend fun validateToken(token: String, callerContext: CallerContext): CommandResult {
            val ok = tokens.containsKey(token)
            duringValidate?.invoke(token)
            return validated(ok, token)
        }

        private fun validated(ok: Boolean, token: String): CommandResult =
            if (ok) CommandResult.Success("""{"authenticated":true,"expires_at":${tokens[token] ?: "null"}}""")
            else CommandResult.unauthorized("Invalid token")

        override suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext) =
            CommandResult.Success("{}")
        override suspend fun requestToken(request: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override suspend fun subscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override fun addTokenInvalidationListener(listener: (String, String) -> Unit): AutoCloseable {
            listeners.add(listener)
            return AutoCloseable { listeners.remove(listener) }
        }
        override fun getStatus() = "{}"
        override fun describeApi() = "{}"
    }

    private suspend fun io.ktor.client.plugins.websocket.DefaultClientWebSocketSession.next(): String =
        withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() }

    private suspend fun io.ktor.client.plugins.websocket.DefaultClientWebSocketSession.expectNoFrame() {
        delay(250)
        assertTrue(incoming.tryReceive().getOrNull() == null)
    }

    @Test
    fun `authenticating with a different token drops the previous subscriptions`() = testApplication {
        val handler = Handler().apply { tokens["a"] = null; tokens["b"] = null }
        val transport = WsTransport()
        application { with(transport) { installWs(handler) } }
        val client = createClient { install(ClientWebSockets) }

        client.webSocket("/ws") {
            send(Frame.Text("""{"id":"1","type":"authenticate","token":"a"}"""))
            send(Frame.Text("""{"id":"2","type":"subscribe","events":["x.*"]}"""))
            next(); next()
            transport.pushEvent("x.one", "{}", "p")
            assertTrue(next().contains("x.one"))

            // same token again keeps them
            send(Frame.Text("""{"id":"3","type":"authenticate","token":"a"}"""))
            next()
            transport.pushEvent("x.two", "{}", "p")
            assertTrue(next().contains("x.two"))

            send(Frame.Text("""{"id":"4","type":"authenticate","token":"b"}"""))
            next()
            transport.pushEvent("x.three", "{}", "p")
            expectNoFrame()
        }
    }

    @Test
    fun `revocation stops events without changing the wire protocol`() = testApplication {
        val handler = Handler().apply { tokens["a"] = null }
        val transport = WsTransport()
        application { with(transport) { installWs(handler) } }
        val client = createClient { install(ClientWebSockets) }

        client.webSocket("/ws") {
            send(Frame.Text("""{"id":"1","type":"authenticate","token":"a"}"""))
            send(Frame.Text("""{"id":"2","type":"subscribe","events":["x.*"]}"""))
            next(); next()

            assertEquals(1, handler.listeners.size)
            handler.listeners.forEach { it("a", "token_revoked") }
            transport.pushEvent("x.one", "{}", "p")
            expectNoFrame() // no extra frame types: the socket just goes quiet

            send(Frame.Text("""{"id":"3","type":"command","method":"m","params":{}}"""))
            assertTrue(next().contains("Not authenticated"))
        }
    }

    @Test
    fun `revoking another token leaves the session alone`() = testApplication {
        val handler = Handler().apply { tokens["a"] = null }
        val transport = WsTransport()
        application { with(transport) { installWs(handler) } }
        val client = createClient { install(ClientWebSockets) }

        client.webSocket("/ws") {
            send(Frame.Text("""{"id":"1","type":"authenticate","token":"a"}"""))
            send(Frame.Text("""{"id":"2","type":"subscribe","events":["x.*"]}"""))
            next(); next()
            handler.listeners.forEach { it("other", "token_revoked") }
            transport.pushEvent("x.one", "{}", "p")
            assertTrue(next().contains("x.one"))
        }
    }

    @Test
    fun `an expired token stops events`() = testApplication {
        val handler = Handler().apply { tokens["a"] = 5_000L }
        val transport = WsTransport()
        var now = 1_000L
        transport.clock = { now }
        application { with(transport) { installWs(handler) } }
        val client = createClient { install(ClientWebSockets) }

        client.webSocket("/ws") {
            send(Frame.Text("""{"id":"1","type":"authenticate","token":"a"}"""))
            send(Frame.Text("""{"id":"2","type":"subscribe","events":["x.*"]}"""))
            next(); next()
            transport.pushEvent("x.one", "{}", "p")
            assertTrue(next().contains("x.one"))

            now = 6_000L
            transport.pushEvent("x.two", "{}", "p")
            expectNoFrame()
        }
    }

    @Test
    fun `a revocation landing between validation and storing the token is not lost`() = testApplication {
        val handler = Handler().apply { tokens["a"] = null }
        val transport = WsTransport()
        application { with(transport) { installWs(handler) } }
        val client = createClient { install(ClientWebSockets) }
        handler.duringValidate = { t -> handler.listeners.forEach { it(t, "token_revoked") } }

        client.webSocket("/ws") {
            send(Frame.Text("""{"id":"1","type":"authenticate","token":"a"}"""))
            assertTrue(next().contains("unauthorized"))
            handler.duringValidate = null
            send(Frame.Text("""{"id":"2","type":"subscribe","events":["x.*"]}"""))
            assertTrue(next().contains("Not authenticated"))
            transport.pushEvent("x.one", "{}", "p")
            expectNoFrame()
        }
    }
}
