package dev.duma.android.hal.transport.core

/** Reasons passed to [CommandHandler.addTokenInvalidationListener] listeners. */
object TokenInvalidation {
    const val REVOKED = "token_revoked"
    const val EXPIRED = "token_expired"

    private val expiresAtRegex = Regex(""""expires_at"\s*:\s*(\d+)""")

    /**
     * Extracts `expires_at` (epoch ms) from a [CommandHandler.validateToken] / `requestToken` body, or
     * null when the token is permanent or the field is absent/`null`. A regex is enough: the body is
     * produced by the service itself and this keeps transport-core free of a JSON dependency.
     */
    fun expiresAtOf(body: String?): Long? =
        body?.let { expiresAtRegex.find(it)?.groupValues?.get(1)?.toLongOrNull() }
}
