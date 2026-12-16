package dev.duma.android.hal.client

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginEntry
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

fun tokenBody(token: String) = """{"token":"$token","permissions":["*"],"expires_at":null}"""

class FakeSession : RemoteSession {
    var onExecute: suspend (String, String?) -> HalResult = { m, _ ->
        if (m == "system.describe") HalResult(EMPTY_DESCRIBE, null, null, false) else HalResult("""{"ok":true}""", "prov", "src", false)
    }
    var onRequestToken: suspend (String) -> String = { tokenBody("tok") }
    val executed = CopyOnWriteArrayList<String>()

    /** Java-friendly scripting: executes hang until cancelled and count [started] down. */
    fun hangExecutes(started: java.util.concurrent.CountDownLatch) {
        onExecute = { _, _ ->
            started.countDown()
            kotlinx.coroutines.awaitCancellation()
        }
    }

    fun failExecutes(error: Throwable) {
        onExecute = { _, _ -> throw error }
    }
    val subscribed = CopyOnWriteArrayList<String>()
    val inv = MutableSharedFlow<String>(extraBufferCapacity = 4)
    override val invalidations: Flow<String> get() = inv
    override suspend fun requestToken(requestJson: String) = onRequestToken(requestJson)
    override suspend fun authenticate(token: String) = """{"authenticated":true,"expires_at":null}"""
    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executed += method
        return onExecute(method, paramsJson)
    }

    override suspend fun subscribe(events: List<String>): String {
        subscribed += events
        return "{}"
    }

    override suspend fun unsubscribe(events: List<String>) {}
    override fun close() {}
}

const val EMPTY_DESCRIBE = """{"plugins":[],"interfaces":[]}"""

class FakeConnection : RemoteConnection {
    private val st = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val state: StateFlow<ConnectionState> get() = st
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
    override val events: Flow<HalEvent> get() = eventFlow
    private val ss = MutableStateFlow<RemoteSession?>(null)
    override val sessions: StateFlow<RemoteSession?> get() = ss
    val session = FakeSession()
    val connects = AtomicInteger()
    var connectFailure: Throwable? = null
    @Volatile var disposed = false

    override suspend fun connect(): RemoteSession {
        connects.incrementAndGet()
        ss.value?.let { return it }
        connectFailure?.let {
            st.value = ConnectionState.UNAVAILABLE
            throw it
        }
        ss.value = session
        st.value = ConnectionState.CONNECTED
        return session
    }

    override fun disconnect() {
        ss.value = null
        st.value = ConnectionState.DISCONNECTED
    }

    override fun dispose() {
        disposed = true
    }
}

class FakeRuntime : LocalPluginRuntime {
    val cat = MutableStateFlow(LocalCatalog())
    override val catalog: StateFlow<LocalCatalog> get() = cat
    val ev = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
    override val events: Flow<HalEvent> get() = ev
    val calls = CopyOnWriteArrayList<String>()
    val released = CopyOnWriteArrayList<String>()
    val attached = AtomicInteger()
    val detached = AtomicInteger()
    override suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult {
        calls += method
        return HalResult("""{"local":true}""", providerId, "local-src", false)
    }

    override fun releaseOwnership(pluginId: String) {
        released += pluginId
    }

    override fun attachClient(): AutoCloseable {
        attached.incrementAndGet()
        return AutoCloseable { detached.incrementAndGet() }
    }
}

fun privatePlugin(id: String, vararg methods: String, events: List<String> = emptyList()) = LocalPluginEntry(
    pluginId = id, version = 1, available = true, shared = false,
    descriptorJson = """{"pluginId":"$id","name":"$id","version":1,"capabilities":["$id"]}""",
    methods = methods.toList(), events = events,
)

/** A callback executor that runs on one named thread and can be drained. */
class TestExecutor : Executor {
    private val svc: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, THREAD) }
    override fun execute(command: Runnable) = svc.execute(command)

    /** Returns once everything queued so far has run. */
    fun drain() {
        svc.submit { }.get()
    }

    fun shutdown() = svc.shutdownNow()

    companion object {
        const val THREAD = "test-callbacks"
    }
}

/** Builds a client over [connection]; usable from Java. */
@JvmOverloads
fun newTestClient(
    connection: FakeConnection,
    executor: Executor,
    mode: HalMode = HalMode.REMOTE_ONLY,
    token: String? = "tok",
    configure: (HalClientBuilder) -> Unit = {},
): HalClient {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val b = HalClient.builder(ctx).clientId("test-app").mode(mode).callbackExecutor(executor)
    if (token != null) b.token(token)
    b.remoteConnectionFactory = { _, _ -> connection }
    configure(b)
    return b.build()
}
