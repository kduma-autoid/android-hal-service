package dev.duma.android.hal.transport.core

/**
 * The last few hundred tokens reported revoked/expired through
 * [CommandHandler.addTokenInvalidationListener]. A token string is never reissued, so remembering them
 * closes the race where `validateToken` succeeds, the revocation notification then fires, and only
 * afterwards the session stores the token (the notification found nothing to clear). Sessions re-check
 * here after storing a token.
 */
class InvalidatedTokens(private val capacity: Int = 256) {
    private val tokens = object : LinkedHashMap<String, Unit>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > capacity
    }

    fun add(token: String) = synchronized(tokens) { tokens[token] = Unit }

    fun contains(token: String): Boolean = synchronized(tokens) { tokens.containsKey(token) }
}
