package dev.duma.android.hal.service.auth

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Fan-out of "this token just stopped being usable" to the transports holding per-session state
 * (AIDL/WS sessions keep the token and push events without asking the command handler).
 *
 * [shared] is the process-wide hub: the dashboard's [dev.duma.android.hal.service.ui.access.AccessBackend]
 * deletes tokens straight from the database without a [TokenManager] at hand, so it reports here.
 * Listeners run on the caller's thread and must not block; a throwing listener does not stop the others.
 */
class TokenInvalidations {
    private val listeners = CopyOnWriteArrayList<(token: String, reason: String) -> Unit>()

    fun add(listener: (token: String, reason: String) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun notify(token: String, reason: String) {
        for (l in listeners) {
            try {
                l(token, reason)
            } catch (_: Exception) {
                // One broken listener must not keep a revoked token alive for the others.
            }
        }
    }

    companion object {
        const val REASON_REVOKED = "token_revoked"
        const val REASON_EXPIRED = "token_expired"

        val shared = TokenInvalidations()
    }
}
