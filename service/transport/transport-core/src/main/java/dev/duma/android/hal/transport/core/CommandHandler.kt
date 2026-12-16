package dev.duma.android.hal.transport.core

import dev.duma.android.hal.contract.CommandResult

/**
 * Command handling interface implemented by hal-service (ServiceCommandHandler).
 * Transports delegate client requests to it: token authorization,
 * command execution on plugins, and event subscription management.
 */
interface CommandHandler {
    suspend fun requestToken(request: String, callerContext: CallerContext): CommandResult
    suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext): CommandResult
    suspend fun subscribe(token: String, events: String, callerContext: CallerContext): CommandResult
    suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext): CommandResult

    /**
     * Checks [token] for this caller (exists, not expired, binding matches). On success the body is the
     * reply to a WebSocket `authenticate`: `{"authenticated":true,"expires_at":<epoch ms | null>}`;
     * otherwise `unauthorized`. The default accepts any token without checking it — the behaviour
     * before tokens were validated at authenticate time.
     */
    suspend fun validateToken(token: String, callerContext: CallerContext): CommandResult =
        CommandResult.Success("""{"authenticated":true}""")

    /**
     * Registers [listener] to be told when a token stops being usable *outside* a request — it was revoked
     * (dashboard, API) or its expiry passed. Transports keep per-session state (token, subscriptions) and
     * push events without asking the handler, so without this a revoked token would keep receiving events
     * until the client's next command. [reason] is `"token_revoked"` or `"token_expired"`
     * ([TokenInvalidation]). The listener may run on any thread and must not block. Close the returned
     * handle to unregister. The default never notifies.
     */
    fun addTokenInvalidationListener(listener: (token: String, reason: String) -> Unit): AutoCloseable =
        AutoCloseable {}

    fun getStatus(): String
    fun describeApi(): String
}
