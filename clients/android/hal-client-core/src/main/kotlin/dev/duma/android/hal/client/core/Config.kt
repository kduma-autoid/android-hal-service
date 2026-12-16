package dev.duma.android.hal.client.core

/** Produces a service key per token request, so automatic renewal never presents an expired short-lived key. */
fun interface ServiceKeyProvider {
    fun serviceKey(): String
}

/** Persistence of the HAL token. Calls are short and non-suspending; implementations must be thread-safe. */
interface TokenStore {
    fun load(): TokenInfo?
    fun save(token: TokenInfo)
    fun clear()
}

/** Default store: the token lives as long as the client (and the process). */
class InMemoryTokenStore : TokenStore {
    @Volatile
    private var token: TokenInfo? = null

    override fun load(): TokenInfo? = token
    override fun save(token: TokenInfo) {
        this.token = token
    }

    override fun clear() {
        token = null
    }
}

data class HalClientConfig(
    val clientId: String,
    val requestedPermissions: List<String> = emptyList(),
    val serviceKey: ServiceKeyProvider? = null,
    val initialToken: String? = null,
    val tokenStore: TokenStore = InMemoryTokenStore(),
    val autoRequestToken: Boolean = false,
    val commandTimeoutMs: Long = 30_000,
    val tokenRequestTimeoutMs: Long = 75_000,
    val maxReconnectDelayMs: Long = 30_000,
    val servicePackage: String = "dev.duma.android.hal.service",
    val serviceAction: String = "dev.duma.hal.HAL_SERVICE",
)
