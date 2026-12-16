package dev.duma.android.hal.client.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Kotlin port of the TypeScript `TokenManager`: owns the token, the [AuthState] and every renewal.
 *
 * Renewals are single-flight: all concurrent callers (commands, event attach, session invalidations,
 * explicit `requestToken()`) await one deferred that runs in the engine scope, so cancelling one caller
 * never aborts the renewal the others wait for.
 *
 * It does not talk to sessions itself: [requester] performs `requestToken` on whatever session the
 * engine currently has (connecting on demand) and returns the response body.
 */
internal class AuthController(
    private val config: HalClientConfig,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val hasRemote: Boolean,
    private val requester: suspend (requestJson: String) -> String,
    /** Whether the expiry timer may fire a renewal now (the engine has a live session). */
    private val timerMayRenew: () -> Boolean,
    private val onTokenChanged: (TokenInfo?) -> Unit,
) {
    private val lock = Any()
    private var refresh: Deferred<TokenInfo>? = null

    /** Resolved permission set the in-flight [refresh] asks for; flights are shared only between equal sets. */
    private var refreshPerms: Set<String>? = null
    private val _state = MutableStateFlow(AuthState.UNAUTHENTICATED)
    val state: StateFlow<AuthState> get() = _state

    @Volatile
    var token: TokenInfo? = null
        private set

    /**
     * The service hands back the same token while it is still valid, so a renewal inside the early-expiry
     * margin can return the token we already have. Until its real expiry it is good: don't keep asking.
     */
    @Volatile
    private var confirmedUntil = 0L
    private var lastAutoRefresh: Pair<Long, String?>? = null

    /**
     * The token a rejection-triggered renewal produced. If the service rejects that one too, renewing again
     * would only chase a service that refuses everything we send (distinct tokens defeat the same-token loop
     * guard): stop and let the app decide. Cleared by [noteTokenAccepted].
     */
    @Volatile
    private var renewedAfterRejection: String? = null

    /** Set when the guard above tripped: no automatic renewal until the app acts or the service accepts a token. */
    @Volatile
    private var renewalHalted = false

    /** Bumped by [adopt] and [clear]; a renewal that finishes under an older generation is discarded. */
    @Volatile
    private var generation = 0

    /** Permissions of the last successful explicit request; null = `config.requestedPermissions`. */
    @Volatile
    private var renewalPermissions: List<String>? = null
    @Volatile
    private var lastDenialAt = Long.MIN_VALUE
    private var expiryJob: Job? = null

    /** Whether a rejected or expired token can be replaced without the app's involvement. */
    val canRenewAutomatically: Boolean
        get() = hasRemote && (config.serviceKey != null || (config.autoRequestToken && _state.value != AuthState.DENIED))

    init {
        val initial = config.initialToken
        if (initial != null) {
            val info = TokenInfo(initial, emptyList(), null)
            runCatching { config.tokenStore.save(info) }
            token = info
            _state.value = AuthState.AUTHENTICATED
        } else {
            val kept = runCatching { config.tokenStore.load() }.getOrNull()
            if (kept != null && isUsable(kept)) {
                token = kept
                _state.value = AuthState.AUTHENTICATED
            }
        }
    }

    /** The token if it is still usable locally, without any renewal attempt. */
    fun currentUsable(): TokenInfo? = token?.takeIf { _state.value != AuthState.EXPIRED && isUsable(it) }

    private fun isUsable(t: TokenInfo): Boolean {
        val exp = t.expiresAt ?: return true
        val now = clock()
        return now < exp - EXPIRY_MARGIN_MS || now < confirmedUntil
    }

    // --- explicit entry points ---

    /**
     * Explicit token request (may show the consent dialog unless a service key is configured).
     *
     * [permissions] overrides `config.requestedPermissions` for this request; null uses the configured list.
     * Rule for automatic renewals: they ask for the permissions of the *last successful explicit request*
     * (a failed or cancelled one changes nothing; a successful one with null resets to the configured
     * list). [adopt] and [clear] reset it to the configured list. A per-call list therefore never leaks into
     * renewals unless that request actually produced the token being renewed.
     */
    suspend fun requestToken(permissions: List<String>? = null): TokenInfo {
        // An empty list would be sent as "no restriction" (the key is omitted), silently widening the request.
        require(permissions == null || (permissions.isNotEmpty() && permissions.none { it.isBlank() })) {
            "requestedPermissions must be null or a non-empty list without blank entries"
        }
        val perms = permissions?.distinct()
        val got = flight(renewal = false, explicit = perms)
        // A request that joined an equal flight (e.g. a renewal) still applies its own remember/reset rule, but
        // only while the token it received is the live one: a later flight may have replaced it (and the
        // remembered list with it) before this continuation resumed.
        synchronized(lock) { if (token === got) renewalPermissions = perms }
        return got
    }

    /** Adopt a token obtained elsewhere. The engine validates it on the session and then calls [confirm] or [markExpired]. */
    fun adopt(newToken: String) {
        val info = TokenInfo(newToken, emptyList(), null)
        cancelTimer()
        confirmedUntil = 0
        renewedAfterRejection = null
        renewalHalted = false
        runCatching { config.tokenStore.save(info) }
        synchronized(lock) {
            generation++
            refresh = null // an in-flight renewal must not be joined, nor overwrite this token
            refreshPerms = null
        }
        renewalPermissions = null
        token = info
        _state.value = AuthState.AUTHENTICATING
        onTokenChanged(info)
    }

    /** The session accepted the adopted token; [expiresAt] is what `authenticate` reported. */
    fun confirm(expiresAt: Long?) {
        val cur = token
        if (cur != null && expiresAt != null && cur.expiresAt == null) {
            val info = cur.copy(expiresAt = expiresAt)
            runCatching { config.tokenStore.save(info) }
            token = info
        }
        if (_state.value == AuthState.AUTHENTICATING || _state.value == AuthState.EXPIRED) {
            _state.value = AuthState.AUTHENTICATED
        }
    }

    fun clear() {
        cancelTimer()
        confirmedUntil = 0
        renewedAfterRejection = null
        renewalHalted = false
        runCatching { config.tokenStore.clear() }
        synchronized(lock) {
            generation++
            refresh = null
            refreshPerms = null
        }
        renewalPermissions = null
        token = null
        _state.value = AuthState.UNAUTHENTICATED
        onTokenChanged(null)
    }

    fun dispose() {
        cancelTimer()
    }

    /** Before a request: a usable token, renewing automatically when allowed, else [HalUnauthorizedException]. */
    suspend fun ensureValidToken(): TokenInfo {
        synchronized(lock) { refresh }?.let { return it.await() }
        val cur = token
        val state = _state.value
        // DENIED only forbids opening dialogs by ourselves; it never invalidates a token we still hold.
        if (cur != null && isUsable(cur) && state != AuthState.EXPIRED) return cur
        if (canRenewAutomatically && !renewalHalted) {
            // A service key may be signable again by now (dynamic provider), but a refused key must not be
            // hammered by every command.
            if (state == AuthState.DENIED && clock() - lastDenialAt < MIN_AUTO_REFRESH_INTERVAL_MS) {
                throw HalUnauthorizedException("Token request was denied moments ago; call requestToken() to try again")
            }
            return flight(renewal = true, recheck = { renewalSettled(null) })
        }
        if (state == AuthState.DENIED) throw HalUnauthorizedException("Token request was denied; call requestToken() to try again")
        if (cur != null) markExpired()
        throw HalUnauthorizedException(
            if (cur == null) "No token: call requestToken() or authenticate()"
            else "Token is expired and cannot be renewed automatically (no service key, autoRequestToken off): call requestToken()",
        )
    }

    /**
     * The service rejected [rejected] (`unauthorized`, or a session invalidation). True when a usable
     * token is in place and the request may be retried once; false (state EXPIRED) when it cannot be
     * renewed without the app.
     */
    suspend fun handleUnauthorized(rejected: String?): Boolean {
        val cur = token
        if (cur != null && cur.token != rejected && _state.value == AuthState.AUTHENTICATED) return true
        synchronized(lock) { refresh }?.let { return awaitQuietly(it) }
        if (!canRenewAutomatically) {
            markExpired()
            return false
        }
        // The token our own renewal produced was rejected as well: one renewal per rejection, no more.
        if (rejected != null && rejected == renewedAfterRejection) {
            renewalHalted = true
            markExpired()
            return false
        }
        // A renewal the service rejects right away again (e.g. a binding that no longer matches) would loop.
        val last = lastAutoRefresh
        if (last != null && last.second == rejected && clock() - last.first < MIN_AUTO_REFRESH_INTERVAL_MS) {
            markExpired()
            return false
        }
        lastAutoRefresh = clock() to rejected
        return try {
            flight(renewal = true, afterRejection = true, recheck = { renewalSettled(rejected) })
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * The service accepted [accepted] (a command or subscribe that needed auth succeeded, or authenticate did).
     * A token that came out of a rejection-triggered renewal has then proven itself, so a later revocation
     * earns its own automatic renewal again.
     */
    fun noteTokenAccepted(accepted: String?) {
        if (accepted != null) renewalHalted = false
        if (accepted != null && accepted == renewedAfterRejection) renewedAfterRejection = null
    }

    fun markExpired() {
        cancelTimer()
        val s = _state.value
        if (s == AuthState.EXPIRED || s == AuthState.DENIED) return
        _state.value = AuthState.EXPIRED
    }

    // --- internals ---

    private suspend fun awaitQuietly(d: Deferred<TokenInfo>): Boolean = try {
        d.await()
        true
    } catch (e: CancellationException) {
        if (!currentCoroutineContext().isActive) throw e else false
    } catch (e: Exception) {
        false
    }

    /**
     * Single flight *per permission set*. The set is resolved under the lock (explicit list; the remembered list
     * for renewals; the configured list otherwise). A caller joins the running flight only when the sets are
     * equal, otherwise it waits for it (ignoring its outcome) and tries again, so it never receives a token
     * minted for other permissions.
     */
    private suspend fun flight(
        renewal: Boolean,
        afterRejection: Boolean = false,
        explicit: List<String>? = null,
        recheck: (() -> TokenInfo?)? = null,
    ): TokenInfo {
        while (true) {
            var wait: Deferred<TokenInfo>? = null
            var join: Deferred<TokenInfo>? = null
            synchronized(lock) {
                val resolved = explicit ?: (if (renewal) renewalPermissions else null) ?: config.requestedPermissions
                val cur = refresh
                if (cur == null) {
                    join = scope.async { doRequest(renewal, afterRejection, explicit, resolved) }.also { created ->
                        refresh = created
                        refreshPerms = resolved.toSet()
                        created.invokeOnCompletion {
                            synchronized(lock) {
                                if (refresh === created) {
                                    refresh = null
                                    refreshPerms = null
                                }
                            }
                        }
                    }
                } else if (refreshPerms == resolved.toSet()) join = cur else wait = cur
            }
            join?.let { return it.await() }
            awaitQuietly(wait!!)
            // A renewal that waited behind a flight for other permissions must not blindly start its own: that
            // flight may have produced a usable token, or been denied by the user.
            recheck?.invoke()?.let { return it }
        }
    }

    /**
     * Re-evaluated by a renewal caller after it waited for another flight: the token when nothing is left to do
     * (usable and, for a rejection of [rejected], a different token), null to go on renewing; throws
     * [HalUnauthorizedException] when the user denied the request or renewal is halted.
     */
    private fun renewalSettled(rejected: String?): TokenInfo? {
        val cur = token
        val st = _state.value
        val ok = if (rejected == null) cur != null && isUsable(cur) && st != AuthState.EXPIRED
        else cur != null && cur.token != rejected && st == AuthState.AUTHENTICATED
        if (ok) return cur
        if (st == AuthState.DENIED || renewalHalted) {
            throw HalUnauthorizedException("Token request was denied or renewal is halted; call requestToken() to try again")
        }
        return null
    }

    private suspend fun doRequest(renewal: Boolean, afterRejection: Boolean, override: List<String>?, resolved: List<String>): TokenInfo {
        val gen = generation
        val before = _state.value
        _state.value = if (token != null) AuthState.REFRESHING else AuthState.AUTHENTICATING
        val previous = token?.token
        val body = try {
            // Called per renewal (not cached) so a dynamic provider can sign a fresh short-lived key.
            val key = config.serviceKey?.serviceKey()
            requester(requestJson(key, resolved))
        } catch (e: CancellationException) {
            if (gen == generation) _state.value = before
            throw e
        } catch (e: Exception) {
            if (gen == generation) {
                when {
                    HalErrors.isTokenDenial(e) -> {
                        lastDenialAt = clock()
                        _state.value = AuthState.DENIED
                    }
                    renewal -> {
                        cancelTimer()
                        _state.value = AuthState.EXPIRED
                    }
                    else -> _state.value = if (currentUsable() != null) AuthState.AUTHENTICATED else AuthState.UNAUTHENTICATED
                }
            }
            throw e
        }
        val info = try {
            parseToken(body)
        } catch (e: HalException) {
            if (gen == generation) _state.value = if (renewal) AuthState.EXPIRED else AuthState.UNAUTHENTICATED
            throw e
        }
        // adopt()/clear() ran while the request was in flight: this token is stale, drop it silently.
        if (gen != generation) throw HalCancelledException("Token renewal superseded")
        // Marked before the token is published: the session sync it triggers may be rejected right away.
        renewedAfterRejection = if (afterRejection) info.token else null
        if (!renewal) {
            renewalHalted = false
            synchronized(lock) { renewalPermissions = override }
        }
        confirmedUntil = if (info.token == previous && info.expiresAt != null) info.expiresAt else 0
        runCatching { config.tokenStore.save(info) }
        token = info
        _state.value = AuthState.AUTHENTICATED
        scheduleExpiryRenewal(info)
        onTokenChanged(info)
        return info
    }

    private fun requestJson(serviceKey: String?, permissions: List<String>?): String = buildJsonObject {
        val perms = permissions ?: config.requestedPermissions
        put("clientId", config.clientId)
        if (serviceKey != null) put("serviceKey", serviceKey)
        // An empty list would mean "no permissions"; absent means "everything the grant allows".
        if (perms.isNotEmpty()) {
            putJsonArray("requestedPermissions") { perms.forEach { add(JsonPrimitive(it)) } }
        }
    }.toString()

    private fun parseToken(body: String): TokenInfo {
        try {
            val obj = Json.parseToJsonElement(body).jsonObject
            val t = obj["token"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("no token")
            val perms = (obj["permissions"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
            val exp = obj["expires_at"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull
            return TokenInfo(t, perms, exp)
        } catch (e: Exception) {
            throw CommandFailedException("internal_error", "Malformed token response", null, e)
        }
    }

    /**
     * Renews a service-key token right after it expires so a long-lived connection that only receives
     * events gets a fresh token without waiting for a command to fail. Renewing earlier is pointless:
     * the service returns the still-valid token it already issued.
     */
    private fun scheduleExpiryRenewal(info: TokenInfo) {
        cancelTimer()
        val exp = info.expiresAt ?: return
        if (!canRenewAutomatically || config.serviceKey == null) return
        val delayMs = (exp - clock() + 1000).coerceAtLeast(1000)
        expiryJob = scope.launch {
            delay(delayMs)
            if (!timerMayRenew()) return@launch
            try {
                flight(renewal = true, recheck = { renewalSettled(null) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun cancelTimer() {
        expiryJob?.cancel()
        expiryJob = null
    }

    companion object {
        /** A token this close to its expiry is treated as expired so a request does not die in flight. */
        const val EXPIRY_MARGIN_MS = 5_000L
        const val MIN_AUTO_REFRESH_INTERVAL_MS = 5_000L
    }
}
