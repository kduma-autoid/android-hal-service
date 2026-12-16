package dev.duma.android.hal.client.bridge

import dev.duma.android.hal.client.AuthRequirement
import dev.duma.android.hal.client.AuthTarget
import dev.duma.android.hal.client.CatalogOutcome
import dev.duma.android.hal.client.InternalHalApi
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.SubscriptionState
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(InternalHalApi::class)
internal class FakeBridgeClient : BridgeClient {
    val conn = MutableStateFlow(ConnectionState.DISCONNECTED)
    val auth = MutableStateFlow(AuthState.UNAUTHENTICATED)
    val subStates = MutableStateFlow<Map<String, SubscriptionState>>(emptyMap())
    val invalidations = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val connectionState: StateFlow<ConnectionState> get() = conn
    override val authState: StateFlow<AuthState> get() = auth
    override val subscriptionStates: StateFlow<Map<String, SubscriptionState>> get() = subStates
    override val sessionInvalidations: Flow<String> get() = invalidations

    /** Emits once the bridge is collecting (the flow is hot and replay-free). */
    fun invalidate(reason: String) {
        await(what = "bridge collecting invalidations") { invalidations.subscriptionCount.value > 0 }
        invalidations.tryEmit(reason)
    }

    val authenticated = CopyOnWriteArrayList<String>()
    val executed = CopyOnWriteArrayList<Pair<String, String?>>()
    val clearCount = AtomicInteger()
    val connects = AtomicInteger()
    val disconnects = AtomicInteger()
    @Volatile var closed = false
    @Volatile var authenticateFailure: Throwable? = null
    @Volatile var eventsFailure: Throwable? = null
    @Volatile var eventsGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    @Volatile var authenticateGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** Like the engine: an event flow started before any token was adopted fails `unauthorized` ("No token"). */
    @Volatile var eventsNeedToken = false
    val noTokenFailures = AtomicInteger()
    var onExecute: suspend (String, String?) -> HalResult = { _, _ -> HalResult("""{"ok":true}""", "prov", "src", false) }
    val requirements = HashMap<Pair<String, AuthTarget>, AuthRequirement>()
    var defaultRequirement = AuthRequirement.REQUIRED

    /** Per pattern: how many collectors are active right now / were ever started. */
    val activeCollectors = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    val startedCollectors = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private val bus = MutableSharedFlow<Pair<String, HalEvent>>(extraBufferCapacity = 64)

    /** Delivers [ev] to the collectors of [patterns] (the same instance, like the engine's hub). */
    suspend fun deliver(ev: HalEvent, vararg patterns: String) {
        for (p in patterns) bus.emit(p to ev)
    }

    override suspend fun connect() {
        connects.incrementAndGet()
        conn.value = ConnectionState.CONNECTED
    }

    override fun disconnect() {
        disconnects.incrementAndGet()
        conn.value = ConnectionState.DISCONNECTED
    }

    /** The token the "engine" holds: set by a successful authenticate, dropped by clearToken. */
    @Volatile var engineToken: String? = null

    /** Runs at the start of [clearToken], before the engine forgets its token (to open a race window). */
    @Volatile var onClearToken: () -> Unit = {}

    override suspend fun authenticate(token: String) {
        authenticated += token
        authenticateGate?.await()
        authenticateFailure?.let { throw it }
        engineToken = token
        auth.value = AuthState.AUTHENTICATED
    }

    override fun clearToken() {
        onClearToken()
        engineToken = null
        clearCount.incrementAndGet()
        auth.value = AuthState.UNAUTHENTICATED
    }

    /** Like the engine: a command made while it holds no token fails `unauthorized` ("No token"). */
    @Volatile var executeNeedsToken = false

    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executed += method to paramsJson
        if (executeNeedsToken && engineToken == null) {
            throw dev.duma.android.hal.client.core.HalUnauthorizedException("No token: call requestToken() or authenticate()")
        }
        return onExecute(method, paramsJson)
    }

    @Volatile override var hasLocalRuntime = false
    val catalogCalls = CopyOnWriteArrayList<Triple<String, String?, Boolean>>()
    var onCatalog: suspend (String, String?, Boolean) -> CatalogOutcome = { _, _, _ ->
        CatalogOutcome(HalResult("""{"mode":"offline","plugins":[],"interfaces":[]}""", null, null, true), null)
    }

    override suspend fun catalog(method: String, paramsJson: String?, queryRemote: Boolean): CatalogOutcome {
        catalogCalls += Triple(method, paramsJson, queryRemote)
        return onCatalog(method, paramsJson, queryRemote)
    }

    override fun events(pattern: String): Flow<HalEvent> = callbackFlow {
        startedCollectors.getOrPut(pattern) { AtomicInteger() }.incrementAndGet()
        if (eventsNeedToken && auth.value != AuthState.AUTHENTICATED) {
            noTokenFailures.incrementAndGet()
            throw dev.duma.android.hal.client.core.HalUnauthorizedException("No token: call requestToken() or authenticate()")
        }
        eventsGate?.await()
        eventsFailure?.let { throw it }
        val active = activeCollectors.getOrPut(pattern) { AtomicInteger() }
        // Attached to the bus before the collector counts as active: a delivery after await(active) is never lost.
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            bus.collect { (p, ev) -> if (p == pattern) send(ev) }
        }
        active.incrementAndGet()
        awaitClose {
            active.decrementAndGet()
            job.cancel()
        }
    }

    override fun authRequirement(name: String, target: AuthTarget): AuthRequirement =
        requirements[name to target] ?: defaultRequirement

    override fun close() {
        closed = true
        conn.value = ConnectionState.DISPOSED
    }

    fun active(pattern: String) = activeCollectors[pattern]?.get() ?: 0
}

internal class FakeBackend : BridgeBackend {
    val clients = CopyOnWriteArrayList<FakeBridgeClient>()
    val specs = CopyOnWriteArrayList<ClientSpec>()
    val tokenRequests = CopyOnWriteArrayList<TokenSpec>()
    var token = TokenInfo("tok-1", listOf("printer"), 1_700_000_000_000)
    var tokenFailure: Throwable? = null
    var createFailure: Throwable? = null
    var tokenHang = false
    @Volatile var onCreate: () -> Unit = {}

    override fun createClient(spec: ClientSpec): BridgeClient {
        createFailure?.let { throw it }
        specs += spec
        val c = FakeBridgeClient().also { clients += it }
        onCreate()
        return c
    }

    override suspend fun requestToken(spec: TokenSpec): TokenInfo {
        tokenRequests += spec
        if (tokenHang) awaitCancellation()
        tokenFailure?.let { throw it }
        return token
    }
}

/** Collects emitted events as parsed JSON and checks per-thread serial delivery. */
class RecordingEmitter : BridgeEventEmitter {
    data class Emitted(val name: String, val json: JsonObject, val raw: String)

    val events = CopyOnWriteArrayList<Emitted>()
    private val inside = AtomicInteger()
    @Volatile var overlapped = false

    override fun emit(eventName: String, payloadJson: String) {
        if (inside.incrementAndGet() > 1) overlapped = true
        try {
            events += Emitted(eventName, Json.parseToJsonElement(payloadJson).jsonObject, payloadJson)
        } finally {
            inside.decrementAndGet()
        }
    }

    fun named(name: String, clientId: String? = null) =
        events.filter { it.name == name && (clientId == null || it.json["clientId"]?.toString() == "\"$clientId\"") }
}

fun await(timeoutMs: Long = 5000, what: String = "condition", cond: () -> Boolean) {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (!cond()) {
        if (System.nanoTime() > end) throw AssertionError("Timed out waiting for $what")
        Thread.sleep(5)
    }
}
