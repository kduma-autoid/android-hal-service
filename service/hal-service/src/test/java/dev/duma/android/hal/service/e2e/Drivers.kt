package dev.duma.android.hal.service.e2e

import android.os.IBinder
import android.os.Looper
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.IHalCallback
import dev.duma.android.hal.client.contract.IHalService
import dev.duma.android.hal.client.contract.IHalSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.robolectric.Shadows.shadowOf
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Real-time waiting for a stack that has real threads (Netty, the SDK's dispatchers, binder-like pool threads) and a
 * Robolectric main looper in PAUSED mode: the work those threads hand to the main thread only runs when the test
 * thread idles the looper, so every wait idles it between polls. (A background pump would race Robolectric's
 * single-threaded looper; the test thread is the main thread.)
 */
internal object Pump {
    private const val DEFAULT_TIMEOUT_MS = 20_000L

    /** What every thread of the stack is doing: a timeout without it only says that something did not answer. */
    private fun threadDump(): String = Thread.getAllStackTraces().entries
        .filter { (_, st) -> st.any { it.className.startsWith("dev.duma") } }
        .joinToString("\n") { (t, st) -> "--- ${t.name} (${t.state})\n" + st.take(18).joinToString("\n") { "    at $it" } }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    fun until(what: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS, cond: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            idle()
            if (cond()) return
            if (System.nanoTime() > deadline) throw AssertionError("Timed out after $timeoutMs ms waiting for: $what\n${threadDump()}")
            Thread.sleep(5)
        }
    }

    /** Runs [block] on a background thread pool and waits for it while pumping the main looper. */
    fun <T> await(what: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS, block: suspend () -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = scope.async { block() }
        try {
            until(what, timeoutMs) { job.isCompleted }
            return runBlocking { job.await() }
        } finally {
            scope.cancel()
        }
    }

    fun <T> awaitFuture(what: String, future: CompletableFuture<T>, timeoutMs: Long = DEFAULT_TIMEOUT_MS): T {
        until(what, timeoutMs) { future.isDone }
        return future.get()
    }
}

/** An event as a client sees it. */
internal data class SeenEvent(
    val name: String,
    val data: String,
    val source: String?,
    val sourceId: String? = null,
    val buildVersionCode: Long = 0L
)

/**
 * "The second application": talks IHalService directly (no SDK), as an app that only knows the AIDL contract would.
 * One instance is one session. [binder] is the service as one app sees it ([E2EWorld.serviceAs]): the caller
 * identity HAL records is that app's uid, see [UidAwareService].
 */
internal class RawAidlClient(private val binder: IBinder, val clientId: String = "raw-second-app") : AutoCloseable {
    private val results = ConcurrentHashMap<Long, CompletableDeferred<HalResponse>>()
    private val ids = AtomicLong(1)
    val events = CopyOnWriteArrayList<SeenEvent>()
    val invalidations = CopyOnWriteArrayList<String>()
    private lateinit var session: IHalSession
    var open = false
        private set
    var token: String? = null
        private set

    private val callback = object : IHalCallback.Stub() {
        override fun onResult(requestId: Long, response: HalResponse?) {
            val r = response ?: return
            results[requestId]?.complete(r) ?: r.close()
        }

        override fun onEvent(name: String?, data: HalPayload?, source: String?, sourceId: String?, buildVersionCode: Long) {
            val text = try { data?.readUtf8() } finally { data?.close() }
            if (name != null) events += SeenEvent(name, text ?: "null", source, sourceId, buildVersionCode)
        }

        override fun onSessionInvalidated(reason: String?) {
            if (reason != null) invalidations += reason
        }
    }

    fun open() {
        session = IHalService.Stub.asInterface(binder).openSession(callback)
        open = true
    }

    private fun request(send: (Long) -> Unit): HalResponse {
        val id = ids.getAndIncrement()
        val d = CompletableDeferred<HalResponse>()
        results[id] = d
        send(id)
        Pump.until("response to request $id") { d.isCompleted }
        results.remove(id)
        return runBlocking { d.await() }
    }

    private fun HalResponse.body(): String? = try {
        result?.readUtf8()
    } finally {
        close()
    }

    /** Requests a token (the grant is auto-allowed in the harness) and keeps it for this session. */
    fun requestToken(vararg permissions: String): String {
        val json = buildJsonObject {
            put("clientId", clientId)
            put("requestedPermissions", JsonArray(permissions.map(::JsonPrimitive)))
        }.toString()
        val r = request { id -> HalPayload.of(json).use { session.requestToken(id, it) } }
        check(r.ok) { "requestToken failed: ${r.errorCode} ${r.errorMessage}" }
        val t = Json.parseToJsonElement(r.body()!!).jsonObject["token"]!!.jsonPrimitive.content
        authenticate(t)
        return t
    }

    fun authenticate(t: String) {
        val r = request { id -> session.authenticate(id, t) }
        check(r.ok) { "authenticate failed: ${r.errorCode} ${r.errorMessage}" }
        r.close()
        token = t
    }

    class Result(val ok: Boolean, val body: String?, val provider: String?, val sourceId: String?, val errorCode: String?)

    fun execute(method: String, params: String = "{}"): Result {
        val r = request { id -> HalPayload.of(params).use { session.execute(id, method, it) } }
        val ok = r.ok
        val provider = r.provider
        val source = r.sourceId
        val code = r.errorCode
        return Result(ok, if (ok) r.body() else r.also { it.close() }.errorMessage, provider, source, code)
    }

    fun subscribe(vararg patterns: String) {
        val r = request { id -> session.subscribe(id, arrayOf(*patterns)) }
        check(r.ok) { "subscribe failed: ${r.errorCode} ${r.errorMessage}" }
        r.close()
    }

    override fun close() {
        if (!open) return
        open = false
        runCatching { session.close() }
    }
}

/** "The Web client": HTTP token, HTTP execute and a WebSocket that reuses the very same token, with an Origin header. */
internal class WebClient(private val port: Int, val origin: String = "http://localhost:5173", val clientId: String = "web-demo") {
    private val http: HttpClient = HttpClient.newHttpClient()
    private val sockets = CopyOnWriteArrayList<WebSocket>()
    val frames = CopyOnWriteArrayList<JsonObject>()
    private val buffer = StringBuilder()

    class Http(val status: Int, val body: String, val provider: String?) {
        val json: JsonObject get() = Json.parseToJsonElement(body).jsonObject
    }

    private fun send(request: HttpRequest): Http {
        val response = Pump.awaitFuture("HTTP ${request.method()} ${request.uri().path}", http.sendAsync(request, HttpResponse.BodyHandlers.ofString()))
        return Http(response.statusCode(), response.body(), response.headers().firstValue("X-Hal-Provider").orElse(null))
    }

    private fun builder(path: String) = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).header("Origin", origin)

    fun requestToken(vararg permissions: String): String {
        val body = buildJsonObject {
            put("clientId", clientId)
            put("requestedPermissions", JsonArray(permissions.map(::JsonPrimitive)))
        }.toString()
        val r = send(builder("/api/token").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build())
        check(r.status == 200) { "token request failed: ${r.status} ${r.body}" }
        return r.json["token"]!!.jsonPrimitive.content
    }

    fun execute(token: String, method: String, params: String = "{}"): Http {
        val body = """{"method":"$method","params":$params}"""
        return send(
            builder("/api/execute").header("Content-Type", "application/json").header("Authorization", "Bearer $token")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        )
    }

    fun health(): Http = send(builder("/api/health").GET().build())

    /** Opens `/ws` with the same Origin and waits for the handshake. */
    fun openSocket(): WebSocket {
        val listener = object : WebSocket.Listener {
            override fun onOpen(webSocket: WebSocket) { webSocket.request(1) }
            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                synchronized(buffer) {
                    buffer.append(data)
                    if (last) {
                        frames += Json.parseToJsonElement(buffer.toString()).jsonObject
                        buffer.setLength(0)
                    }
                }
                webSocket.request(1)
                return null
            }
        }
        val ws = Pump.awaitFuture("WebSocket handshake", http.newWebSocketBuilder().header("Origin", origin).buildAsync(URI("ws://127.0.0.1:$port/ws"), listener))
        sockets += ws
        return ws
    }

    private var nextId = 1

    /** Sends one frame and waits for the response/error frame carrying its id. */
    fun call(ws: WebSocket, type: String, fields: JsonObject.() -> JsonObject = { this }): JsonObject {
        val id = "w${nextId++}"
        val frame = JsonObject(buildJsonObject { put("type", type); put("id", id) }.fields())
        Pump.awaitFuture("send $type", ws.sendText(frame.toString(), true))
        Pump.until("frame for $id") { frames.any { it["id"]?.jsonPrimitive?.content == id } }
        return frames.first { it["id"]?.jsonPrimitive?.content == id }
    }

    fun events(): List<JsonObject> = frames.filter { it["type"]?.jsonPrimitive?.content == "event" }

    fun close() {
        for (ws in sockets) runCatching { ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye") }
        sockets.clear()
    }
}

internal fun JsonElement.str(key: String): String? = (this as? JsonObject)?.get(key)?.let { (it as? JsonPrimitive)?.content }
