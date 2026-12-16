package dev.duma.android.hal.client.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

fun tokenBody(token: String, expiresAt: Long? = null, permissions: String = "\"*\"") =
    """{"token":"$token","permissions":[$permissions],"expires_at":${expiresAt ?: "null"}}"""

/** Scriptable session; every call is appended to the shared [log] as `name:arg`. */
class FakeRemoteSession(val id: Int, val log: MutableList<String>) : RemoteSession {
    var onRequestToken: suspend (String) -> String = { tokenBody("tok-$id") }
    var onAuthenticate: suspend (String) -> String = { """{"authenticated":true,"expires_at":null}""" }
    var onExecute: suspend (String, String?) -> HalResult = { m, _ ->
        if (m == "system.describe") HalResult("""{"plugins":[],"interfaces":[]}""", null, null, false)
        else HalResult("""{"ok":true}""", null, null, false)
    }
    var onSubscribe: suspend (List<String>) -> String = { "{}" }
    var onUnsubscribe: suspend (List<String>) -> Unit = { }

    val invalidationFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val invalidations: Flow<String> get() = invalidationFlow

    val requestTokenCalls = AtomicInteger()
    val authenticateCalls = CopyOnWriteArrayList<String>()
    val executeCalls = CopyOnWriteArrayList<String>()
    val subscribeCalls = CopyOnWriteArrayList<List<String>>()
    val unsubscribeCalls = CopyOnWriteArrayList<List<String>>()
    var closed = false

    override suspend fun requestToken(requestJson: String): String {
        requestTokenCalls.incrementAndGet()
        log += "requestToken"
        lastRequestJson = requestJson
        return onRequestToken(requestJson)
    }

    var lastRequestJson: String? = null

    override suspend fun authenticate(token: String): String {
        authenticateCalls += token
        log += "authenticate:$token"
        return onAuthenticate(token)
    }

    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executeCalls += method
        log += "execute:$method"
        return onExecute(method, paramsJson)
    }

    override suspend fun subscribe(events: List<String>): String {
        subscribeCalls += events
        log += "subscribe:${events.joinToString(",")}"
        return onSubscribe(events)
    }

    override suspend fun unsubscribe(events: List<String>) {
        unsubscribeCalls += events
        log += "unsubscribe:${events.joinToString(",")}"
        onUnsubscribe(events)
    }

    override fun close() {
        closed = true
    }

    /** Subscribed patterns excluding the engine's internal catalog triggers. */
    fun userSubscribes(): List<String> =
        subscribeCalls.flatten().filter { !it.startsWith("system.plugins") && !it.startsWith("system.interfaces") }

    fun userUnsubscribes(): List<String> =
        unsubscribeCalls.flatten().filter { !it.startsWith("system.plugins") && !it.startsWith("system.interfaces") }
}

class FakeRemoteConnection : RemoteConnection {
    val log = CopyOnWriteArrayList<String>()
    private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val state: StateFlow<ConnectionState> get() = _state
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 64)
    override val events: Flow<HalEvent> get() = eventFlow
    private val _sessions = MutableStateFlow<RemoteSession?>(null)
    override val sessions: StateFlow<RemoteSession?> get() = _sessions

    val sessionList = CopyOnWriteArrayList<FakeRemoteSession>()
    val connectCalls = AtomicInteger()
    var disconnectCalls = 0
    var disposed = false
    var connectFailure: Throwable? = null
    var connectDelay: suspend () -> Unit = { }
    /** Applied to every new session, before the engine sees it. */
    var configure: (FakeRemoteSession) -> Unit = { }

    val last: FakeRemoteSession get() = sessionList.last()

    override suspend fun connect(): RemoteSession {
        connectCalls.incrementAndGet()
        _sessions.value?.let { return it }
        _state.value = ConnectionState.CONNECTING
        connectDelay()
        connectFailure?.let {
            _state.value = ConnectionState.UNAVAILABLE
            throw it
        }
        return newSession()
    }

    fun newSession(): FakeRemoteSession {
        val s = FakeRemoteSession(sessionList.size + 1, log)
        configure(s)
        sessionList += s
        _sessions.value = s
        _state.value = ConnectionState.CONNECTED
        return s
    }

    /** The binder died: session gone, reconnecting. */
    fun drop() {
        _sessions.value = null
        _state.value = ConnectionState.RECONNECTING
    }

    /** The connection itself gives up (RECONNECTING -> UNAVAILABLE) without any attempt of the engine. */
    fun giveUp() {
        _sessions.value = null
        _state.value = ConnectionState.UNAVAILABLE
    }

    override fun disconnect() {
        disconnectCalls++
        _sessions.value = null
        _state.value = ConnectionState.DISCONNECTED
    }

    override fun dispose() {
        disposed = true
        _sessions.value = null
        _state.value = ConnectionState.DISPOSED
    }
}

class FakeLocalRuntime : LocalPluginRuntime {
    val catalogFlow = MutableStateFlow(LocalCatalog())
    override val catalog: StateFlow<LocalCatalog> get() = catalogFlow
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 64)
    override val events: Flow<HalEvent> get() = eventFlow
    val calls = CopyOnWriteArrayList<Triple<String, String?, String?>>()
    val released = CopyOnWriteArrayList<String>()
    var onExecute: suspend (String, String?, String?) -> HalResult = { _, _, p -> HalResult("""{"local":true}""", p, "local-src", false) }

    override suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult {
        calls += Triple(method, paramsJson, providerId)
        return onExecute(method, paramsJson, providerId)
    }

    override fun releaseOwnership(pluginId: String) {
        released += pluginId
    }

    val interest = CopyOnWriteArrayList<Set<String>>()
    override fun setEventInterest(patterns: Set<String>) {
        interest += patterns
    }
}

class TestRouter(
    var routeFn: (String, RoutingState) -> Route = { _, _ -> Route.Remote },
    var legsFn: (String, RoutingState) -> EventLegs = { _, _ -> EventLegs(local = false, remote = true) },
    var accept: (HalEvent, RoutingState) -> Boolean = { _, _ -> true },
    var localOwnersFn: (String, RoutingState) -> List<String> = { _, _ -> emptyList() },
) : CommandRouter {
    override fun localOwnersToRelease(method: String, state: RoutingState) = localOwnersFn(method, state)
    override fun route(method: String, state: RoutingState) = routeFn(method, state)
    override fun eventLegs(pattern: String, state: RoutingState) = legsFn(pattern, state)
    override fun acceptRemoteEvent(event: HalEvent, state: RoutingState) = accept(event, state)
}
