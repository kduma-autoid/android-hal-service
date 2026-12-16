package dev.duma.android.hal.client.bridge

import android.content.Context
import dev.duma.android.hal.client.AuthTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Framework-neutral implementation of the `NativeHalBridge` contract (`clients/ts/packages/transport-native`).
 * The Expo module and the Capacitor plugin are thin adapters: they convert their argument types to the JSON
 * text / primitives used here, forward the [BridgeEventEmitter] events to their JS event channel, and turn a
 * [BridgeException] into a rejected promise (`{ code, message }`).
 *
 * Every contract method exists twice: a `suspend` function (throws [BridgeException]) and a [BridgeCallback]
 * overload for `PluginCall`-style hosts.
 *
 * ## Model
 * `createClient` builds one `HalClient` per JS client (business `clientId` from the options, the given
 * timeouts, `autoRequestToken = false`, no service key, in-memory token store) and returns an opaque bridge
 * id (`hc_<n>`). JS owns tokens and renewal: the bridge only holds the token JS pushed with `setToken`.
 *
 * ## Tokens
 * `requestToken` returns the token to JS **without adopting it** in the client session; JS then calls
 * `setToken`, which authenticates the session. It runs on a throwaway `REMOTE_ONLY` client (see
 * [BridgeBackend.requestToken]) on purpose: the long-lived client must not hold a service key, because with
 * one configured its engine considers itself able to renew tokens (`canRenewAutomatically`) and would
 * silently replace a rejected token behind JS's back, defeating "JS owns renewal". A per-call key and
 * permission list also cannot be changed on a built client. The per-call `serviceKey` is used for that one request only and is never stored or logged.
 *
 * ## Threading
 * Calls may come from any thread. Work runs on [Dispatchers.Default]; events of one client are emitted
 * serially in production order (see [BridgeSession]).
 *
 * ## Errors
 * See [BridgeErrors] for the exception to `code` table.
 */
class HalBridge internal constructor(
    private val emitter: BridgeEventEmitter,
    private val backend: BridgeBackend,
    private val dispatcher: CoroutineDispatcher,
) {
    constructor(context: Context, emitter: BridgeEventEmitter) :
        this(emitter, HalBackend(context.applicationContext ?: context), Dispatchers.Default)

    private val sessions = ConcurrentHashMap<String, BridgeSession>()
    private val nextId = AtomicLong()
    private val registryLock = Any()
    private val bridgeGeneration = AtomicLong()
    private val facade = CoroutineScope(SupervisorJob() + dispatcher)

    // ------------------------------------------------------------------ suspend API

    /**
     * [optionsJson]: `{"clientId":"my-pos-app","commandTimeoutMs":30000?,"tokenTimeoutMs":75000?}`.
     * Returns the bridge client id (plain string).
     */
    suspend fun createClient(optionsJson: String): String = withContext(dispatcher) {
        val o = parseObject(optionsJson, "createClient options")
        val generation = bridgeGeneration.get()
        val clientId = o.string("clientId")?.takeIf { it.isNotBlank() } ?: throw BridgeErrors.invalid("clientId is required")
        val spec = ClientSpec(clientId, o.positiveMillis("commandTimeoutMs"), o.positiveMillis("tokenTimeoutMs"))
        val client = try {
            backend.createClient(spec)
        } catch (e: Throwable) {
            throw BridgeErrors.map(e)
        }
        val id = "hc_${nextId.incrementAndGet()}"
        // closeAll() may have run while the client was being built: check and insert atomically with it.
        val inserted = synchronized(registryLock) {
            if (bridgeGeneration.get() != generation) {
                false
            } else {
                sessions[id] = BridgeSession(id, spec, client, emitter, dispatcher)
                true
            }
        }
        if (!inserted) {
            runCatching { client.close() }
            throw BridgeErrors.cancelled("The bridge was closed while the client was being created")
        }
        id
    }

    /** Idempotent; unknown ids are ignored. Cancels requests and subscriptions; no event with this id follows. */
    suspend fun closeClient(clientId: String) {
        sessions.remove(clientId)?.close()
    }

    /** Closes every client (JS reload, module destroy). */
    fun closeAll() {
        val all = synchronized(registryLock) {
            bridgeGeneration.incrementAndGet()
            sessions.values.toList().also { sessions.clear() }
        }
        all.forEach { it.close() }
    }

    suspend fun connect(clientId: String) = guard {
        session(clientId).connect()
    }

    suspend fun disconnect(clientId: String, permanent: Boolean = false) = guard {
        session(clientId).disconnect(permanent)
    }

    /** One of `disconnected|connecting|connected|reconnecting|unavailable` (plain string). */
    suspend fun getConnectionState(clientId: String): String = guard { session(clientId).connectionStateName() }

    /**
     * [requestJson]: `{"clientId","serviceKey"?,"requestedPermissions"?:[..]}`; the business `clientId` must be
     * the one given to `createClient`. Returns `{"token","permissions":[..],"expiresAt":<epoch ms>?}`.
     */
    suspend fun requestToken(clientId: String, requestJson: String): String = guard {
        val s = session(clientId)
        val o = parseObject(requestJson, "requestToken request")
        val business = o.string("clientId")
        if (business != s.spec.clientId) {
            throw BridgeErrors.invalid("clientId '${business.orEmpty()}' does not match the client created for '${s.spec.clientId}'")
        }
        val key = o.string("serviceKey")?.takeIf { it.isNotEmpty() }
        val perms = o["requestedPermissions"]?.let { el ->
            (el as? JsonArray ?: throw BridgeErrors.invalid("requestedPermissions must be an array"))
                .map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { c -> c.isNotBlank() }
                    ?: throw BridgeErrors.invalid("requestedPermissions must contain non-blank strings") }
        }.orEmpty()
        if (s.requiresRemote()) throw BridgeException(BridgeErrors.NOT_CONNECTED, "Disconnected permanently; call connect() first")
        val info = s.tracked { backend.requestToken(TokenSpec(s.spec, key, perms)) }
        JsonObjectText()
            .string("token", info.token)
            .stringArray("permissions", info.permissions)
            .long("expiresAt", info.expiresAt)
            .build()
    }

    /** Pushes the token JS holds (`null` clears it). Returns at once; the verdict arrives as `halAuthState`. */
    suspend fun setToken(clientId: String, token: String?) = guard {
        session(clientId).setToken(token?.takeIf { it.isNotEmpty() })
    }

    /**
     * [paramsJson] is the JSON text of the parameters (null/blank/`null` = none), passed through untouched.
     * `system.describe` / `system.status` of an app with a local runtime are answered from the shared catalog
     * (see [BridgeSession.execute]): they never need a token and degrade to the local view.
     * Returns `{"result":<JSON value>,"provider"?,"sourceId"?,"local":bool}`.
     */
    suspend fun execute(clientId: String, requestId: String, method: String, paramsJson: String?): String = guard {
        if (method.isBlank()) throw BridgeErrors.invalid("method must not be blank")
        if (requestId.isEmpty()) throw BridgeErrors.invalid("requestId must not be empty")
        val params = paramsJson?.takeIf { it.isNotBlank() && it.trim() != "null" }
        session(clientId).execute(requestId, method, params)
    }

    /** Unknown ids are ignored; the pending `execute` rejects with `cancelled`. */
    suspend fun cancel(clientId: String, requestId: String) {
        sessions[clientId]?.cancel(requestId)
    }

    suspend fun subscribe(clientId: String, patterns: List<String>) = guard {
        if (patterns.any { it.isBlank() }) throw BridgeErrors.invalid("patterns must not be blank")
        session(clientId).subscribe(patterns)
    }

    suspend fun unsubscribe(clientId: String, patterns: List<String>) = guard {
        session(clientId).unsubscribe(patterns)
    }

    /** `target`: `method` or `event`. Returns `none|partial|required` (plain string). */
    suspend fun authRequirement(clientId: String, name: String, target: String): String = guard {
        val t = when (target) {
            "method" -> AuthTarget.METHOD
            "event" -> AuthTarget.EVENT
            else -> throw BridgeErrors.invalid("target must be 'method' or 'event', was '$target'")
        }
        session(clientId).authRequirement(name, t)
    }

    // ------------------------------------------------------------------ callback facade

    fun createClient(optionsJson: String, cb: BridgeCallback) = call(cb, { createClient(optionsJson) })
    fun closeClient(clientId: String, cb: BridgeCallback) = call(cb, { closeClient(clientId); null })
    fun connect(clientId: String, cb: BridgeCallback) = call(cb, { connect(clientId); null })
    fun disconnect(clientId: String, permanent: Boolean, cb: BridgeCallback) = call(cb, { disconnect(clientId, permanent); null })
    fun getConnectionState(clientId: String, cb: BridgeCallback) = call(cb, { getConnectionState(clientId) })
    fun requestToken(clientId: String, requestJson: String, cb: BridgeCallback) = call(cb, { requestToken(clientId, requestJson) })
    fun setToken(clientId: String, token: String?, cb: BridgeCallback) = call(cb, { setToken(clientId, token); null })
    fun execute(clientId: String, requestId: String, method: String, paramsJson: String?, cb: BridgeCallback) =
        call(cb, { execute(clientId, requestId, method, paramsJson) })
    fun cancel(clientId: String, requestId: String, cb: BridgeCallback) = call(cb, { cancel(clientId, requestId); null })
    fun subscribe(clientId: String, patterns: List<String>, cb: BridgeCallback) = call(cb, { subscribe(clientId, patterns); null })
    fun unsubscribe(clientId: String, patterns: List<String>, cb: BridgeCallback) = call(cb, { unsubscribe(clientId, patterns); null })
    fun authRequirement(clientId: String, name: String, target: String, cb: BridgeCallback) =
        call(cb, { authRequirement(clientId, name, target) })

    private fun call(cb: BridgeCallback, block: suspend () -> String?) {
        facade.launch {
            try {
                cb.resolve(block())
            } catch (e: CancellationException) {
                cb.reject(BridgeErrors.CANCELLED, "Cancelled")
            } catch (e: Throwable) {
                val b = BridgeErrors.map(e)
                cb.reject(b.code, b.message ?: b.code)
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Every suspend entry point throws [BridgeException] only (cancellation of the caller excepted). */
    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw BridgeErrors.map(e)
    }

    /** Calls of [clientId] waiting for the engine to adopt a just-pushed token (tests). */
    internal fun callsAwaitingAdoption(clientId: String): Int = sessions[clientId]?.adoptionWaits?.get() ?: 0

    private fun session(clientId: String): BridgeSession =
        sessions[clientId] ?: throw BridgeErrors.invalid("Unknown bridge client '$clientId'")

    private fun parseObject(text: String, what: String): JsonObject = try {
        Json.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        throw BridgeErrors.invalid("$what is not a JSON object")
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.positiveMillis(key: String): Long? {
        val el = this[key] ?: return null
        if (el !is JsonPrimitive || el.isString) throw BridgeErrors.invalid("$key must be a number")
        val v = el.doubleOrNull ?: return null // JSON null
        if (v <= 0) throw BridgeErrors.invalid("$key must be positive")
        return v.toLong()
    }
}
