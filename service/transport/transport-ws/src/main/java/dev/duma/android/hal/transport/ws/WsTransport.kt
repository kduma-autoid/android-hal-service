package dev.duma.android.hal.transport.ws

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.CommandTransport
import dev.duma.android.hal.transport.core.EventTransport
import dev.duma.android.hal.transport.core.InvalidatedTokens
import dev.duma.android.hal.transport.core.TokenInvalidation
import dev.duma.android.hal.transport.core.TransportConfig
import dev.duma.android.hal.transport.ktor.core.KtorServerManager
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicReference

/**
 * WebSocket transport implementing both command and event channels.
 * Registers WebSocket routing in [KtorServerManager] — does NOT start the server.
 * Manages per-session state (token, subscriptions) with thread-safe collections.
 */
class WsTransport : CommandTransport, EventTransport {

    override val transportId = "ws"
    override val displayName = "WebSocket"
    override val isToggleable = false
    override var isEnabled = true

    private var running = false
    override val isRunning: Boolean get() = running

    private class WsAuth(val token: String, val expiresAt: Long?)

    private data class WsSession(
        val sessionId: String,
        // Token and expiry as ONE immutable object, swapped atomically: the frame loop, the revocation
        // listener and pushEvent (expiry) all write it, and two separate fields let a clear wipe a fresh token.
        val auth: AtomicReference<WsAuth?> = AtomicReference(null),
        val subscribedEvents: CopyOnWriteArraySet<String> = CopyOnWriteArraySet(),
        val wsSession: WebSocketServerSession,
        val origin: String? = null,
        val remoteAddress: String? = null
    )

    private val sessions = ConcurrentHashMap<String, WsSession>()
    private var invalidationSubscription: AutoCloseable? = null
    private val invalidated = InvalidatedTokens()

    /** Wall clock; replaceable in tests. */
    internal var clock: () -> Long = System::currentTimeMillis

    /**
     * Revocation (dashboard, API) must stop a session's events at once, not at its next command: the
     * session keeps the token and pushes events without asking the handler. Expiry is checked on
     * delivery in [pushEvent]. The wire protocol is unchanged — the socket stays open, unauthenticated.
     */
    private fun listenForInvalidation(handler: CommandHandler) {
        invalidationSubscription?.close()
        invalidationSubscription = handler.addTokenInvalidationListener { token, _ ->
            invalidated.add(token) // before clearing: an authenticate in flight re-checks this
            for ((_, session) in sessions) {
                val a = session.auth.get()
                if (a?.token == token) clearAuth(session, a)
            }
        }
    }

    /** Clears [observed] only if it is still the session's current auth (a fresh token is never wiped). */
    private fun clearAuth(session: WsSession, observed: WsAuth?) {
        if (session.auth.compareAndSet(observed, null)) session.subscribedEvents.clear()
    }

    override fun start(handler: CommandHandler, config: TransportConfig) {
        val manager = config.ktorServerManager as? KtorServerManager
            ?: throw IllegalStateException("WsTransport requires KtorServerManager in TransportConfig")

        manager.addModule { installWs(handler) }
        running = true
    }

    /** The `/ws` endpoint; separate from [start] so tests can mount it on a test application. */
    internal fun Application.installWs(handler: CommandHandler) {
        listenForInvalidation(handler)
        install(WebSockets) {
            pingPeriodMillis = 15_000
            timeoutMillis = 30_000
        }
        routing {
            webSocket("/ws") {
                handleSession(handler, this)
            }
        }
    }

    override fun start(config: TransportConfig) {
        // Event transport start — already handled by command start
    }

    override fun stop() {
        invalidationSubscription?.close()
        invalidationSubscription = null
        sessions.clear()
        running = false
    }

    override fun pushEvent(eventName: String, jsonData: String, source: String) {
        val eventJson = WsProtocol.serializeEvent(eventName, jsonData, source)
        for ((_, session) in sessions) {
            val a = session.auth.get() ?: continue
            val expiresAt = a.expiresAt
            if (expiresAt != null && expiresAt < clock()) {
                // The token ran out while the socket stayed open: no more events until a new authenticate.
                clearAuth(session, a)
                continue
            }
            if (WsProtocol.matchesAnySubscription(session.subscribedEvents, eventName, source)) {
                try {
                    session.wsSession.outgoing.trySend(Frame.Text(eventJson))
                } catch (_: Exception) { }
            }
        }
    }

    private suspend fun handleSession(handler: CommandHandler, ws: WebSocketServerSession) {
        val sessionId = UUID.randomUUID().toString()
        val origin = ws.call.request.header("Origin")
        val remoteAddr = ws.call.request.local.remoteAddress
        val session = WsSession(
            sessionId = sessionId,
            wsSession = ws,
            origin = origin,
            remoteAddress = remoteAddr
        )
        sessions[sessionId] = session

        try {
            ws.incoming.consumeEach { frame ->
                if (frame !is Frame.Text) return@consumeEach
                val msg = WsProtocol.parse(frame.readText())
                if (msg is WsMessage.Command || msg is WsMessage.RequestToken) {
                    // Commands run concurrently: a long one (e.g. a read waiting for a card swipe) must
                    // not hold up the rest of the session, least of all the `cancel` meant to abort it.
                    // So does requestToken, which can wait up to a minute for the permission dialog —
                    // meanwhile the session must keep answering (e.g. the client's heartbeat probe).
                    // Responses carry the request id, so they may go out in any order. Each is a child
                    // of the session, so closing the socket cancels it.
                    ws.launch { respond(ws, executeConcurrently(handler, session, msg)) }
                } else {
                    // Auth and subscription changes stay in order: a command sent right after
                    // `authenticate` must already see the token.
                    respond(ws, handleMessage(handler, session, msg))
                }
            }
        } finally {
            sessions.remove(sessionId)
        }
    }

    private suspend fun respond(ws: WebSocketServerSession, response: String?) {
        if (response != null) ws.send(Frame.Text(response))
    }

    private suspend fun executeConcurrently(handler: CommandHandler, session: WsSession, msg: WsMessage): String =
        try {
            handleMessage(handler, session, msg)!!
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failing command must not take the whole session (its parent scope) down with it.
            WsProtocol.serializeError(msg.id, "internal_error", e.message ?: "Command failed")
        }

    private suspend fun handleMessage(handler: CommandHandler, session: WsSession, msg: WsMessage): String? {
        val callerContext = CallerContext(
            transport = "ws",
            origin = session.origin,
            remoteAddress = session.remoteAddress
        )

        return when (msg) {
            is WsMessage.RequestToken -> {
                val request = buildString {
                    append("""{"clientId":"${msg.clientId}"""")
                    if (msg.serviceKey != null) {
                        append(""","serviceKey":"${msg.serviceKey}"""")
                    }
                    append("}")
                }
                val result = handler.requestToken(request, callerContext)
                serializeCommandResult(msg.id, result)
            }

            is WsMessage.Authenticate -> {
                // Validated up front, so a client re-authenticating after a reconnect learns at once
                // that its token expired or was revoked — not only on its next command. A rejected
                // token also drops the session's previous one rather than leaving it in use.
                when (val result = handler.validateToken(msg.token, callerContext)) {
                    is CommandResult.Success -> {
                        // A different token is a different principal (narrower permissions, other
                        // binding): what the old one subscribed to must not carry over.
                        if (session.auth.get()?.token != msg.token) session.subscribedEvents.clear()
                        val mine = WsAuth(msg.token, TokenInvalidation.expiresAtOf(result.body))
                        session.auth.set(mine)
                        if (invalidated.contains(msg.token)) {
                            // Revoked between validateToken and now: the notification found nothing to clear.
                            clearAuth(session, mine)
                            WsProtocol.serializeError(msg.id, "unauthorized", "Invalid token")
                        } else {
                            WsProtocol.serializeResponse(msg.id, result.body ?: """{"authenticated":true}""")
                        }
                    }
                    is CommandResult.Failure -> {
                        session.auth.set(null)
                        session.subscribedEvents.clear()
                        WsProtocol.serializeError(msg.id, result.code, result.message)
                    }
                }
            }

            is WsMessage.Command -> {
                val token = session.auth.get()?.token
                    ?: return WsProtocol.serializeError(msg.id, "unauthorized", "Not authenticated")
                val result = handler.execute(token, msg.method, msg.params, callerContext)
                serializeCommandResult(msg.id, result)
            }

            is WsMessage.Subscribe -> {
                val token = session.auth.get()?.token
                    ?: return WsProtocol.serializeError(msg.id, "unauthorized", "Not authenticated")
                // Ask first, record second: the handler is the permission gate, and adding the events
                // before it answered let a denied subscription still deliver.
                val result = handler.subscribe(token, msg.events.joinToString(","), callerContext)
                if (result is CommandResult.Success && session.auth.get()?.token == token) {
                    session.subscribedEvents.addAll(msg.events)
                }
                serializeCommandResult(msg.id, result)
            }

            is WsMessage.Unsubscribe -> {
                val token = session.auth.get()?.token
                    ?: return WsProtocol.serializeError(msg.id, "unauthorized", "Not authenticated")
                session.subscribedEvents.removeAll(msg.events.toSet())
                val result = handler.unsubscribe(token, msg.events.joinToString(","), callerContext)
                serializeCommandResult(msg.id, result)
            }

            is WsMessage.ParseError -> {
                WsProtocol.serializeError(null, "parse_error", "Invalid message format")
            }
        }
    }

    private fun serializeCommandResult(id: String, result: CommandResult): String = when (result) {
        is CommandResult.Success -> WsProtocol.serializeResponse(id, result.body ?: "{}", result.provider)
        is CommandResult.Failure -> WsProtocol.serializeError(id, result.code, result.message)
    }
}
