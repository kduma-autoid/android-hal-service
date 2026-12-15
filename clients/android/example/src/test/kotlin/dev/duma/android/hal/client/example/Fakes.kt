package dev.duma.android.hal.client.example

import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList

const val DESCRIBE_BODY = """{"plugins":[{"pluginId":"demo.alpha","name":"Alpha","version":1,"implementation":{"source":"built_in","sourceId":"builtin:Alpha","buildVersionCode":20}}],"interfaces":[{"interfaceId":"demo","providers":[{"pluginId":"demo.alpha","source":"built_in","isDefault":true}]}]}"""

/** A scripted HAL session: records executed methods, answers describe/echo. */
class FakeSession : RemoteSession {
    val executed = CopyOnWriteArrayList<Pair<String, String?>>()
    val subscribed = CopyOnWriteArrayList<String>()
    @Volatile var describeBody: String = DESCRIBE_BODY
    @Volatile var tokenResult: () -> String = { """{"token":"tok","permissions":["demo"],"expires_at":null}""" }
    @Volatile var failure: (String) -> Throwable? = { null }
    private val inv = MutableSharedFlow<String>(extraBufferCapacity = 4)

    override val invalidations: Flow<String> get() = inv
    override suspend fun requestToken(requestJson: String): String = tokenResult()
    override suspend fun authenticate(token: String) = """{"authenticated":true,"expires_at":null}"""
    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executed += method to paramsJson
        failure(method)?.let { throw it }
        return if (method == "system.describe") HalResult(describeBody, null, null, false)
        else HalResult("""{"result":"HELLO"}""", method.substringAfter('@', "demo.alpha"), "svc/.Slot0", false)
    }

    override suspend fun subscribe(events: List<String>): String {
        subscribed += events
        return "{}"
    }

    override suspend fun unsubscribe(events: List<String>) {}
    override fun close() {}
}

class FakeConnection : RemoteConnection {
    val session = FakeSession()
    private val st = MutableStateFlow(ConnectionState.DISCONNECTED)
    private val ss = MutableStateFlow<RemoteSession?>(null)
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
    @Volatile var disposed = false

    override val state: StateFlow<ConnectionState> get() = st
    override val events: Flow<HalEvent> get() = eventFlow
    override val sessions: StateFlow<RemoteSession?> get() = ss

    override suspend fun connect(): RemoteSession {
        ss.value?.let { return it }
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

/** An embedded runtime that only exists so LOCAL_ONLY clients can be built. */
class FakeRuntime : LocalPluginRuntime {
    private val cat = MutableStateFlow(LocalCatalog())
    override val catalog: StateFlow<LocalCatalog> get() = cat
    override val events: Flow<HalEvent> = MutableSharedFlow()
    override suspend fun execute(method: String, paramsJson: String?, providerId: String?) =
        HalResult("""{"local":true}""", providerId, "local-src", true)

    override fun releaseOwnership(pluginId: String) {}
}
