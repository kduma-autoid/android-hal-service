package dev.duma.android.hal.client.bridge

import android.content.Context
import dev.duma.android.hal.client.AuthRequirement
import dev.duma.android.hal.client.AuthTarget
import dev.duma.android.hal.client.CatalogOutcome
import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.InternalHalApi
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.SubscriptionState
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What `createClient` asked for. */
internal data class ClientSpec(val clientId: String, val commandTimeoutMs: Long?, val tokenTimeoutMs: Long?)

/** One `requestToken` call. */
internal data class TokenSpec(
    val client: ClientSpec,
    val serviceKey: String?,
    val requestedPermissions: List<String>,
)

/**
 * The slice of [HalClient] the bridge uses. It exists so the bridge logic can be tested with a scripted
 * client (the real [HalClient] cannot be given a fake connection from another module).
 */
@OptIn(InternalHalApi::class)
internal interface BridgeClient {
    val connectionState: StateFlow<ConnectionState>
    val authState: StateFlow<AuthState>
    val subscriptionStates: StateFlow<Map<String, SubscriptionState>>

    /** Reasons of service-side session invalidations (`token_revoked`, `token_expired`, ...). */
    val sessionInvalidations: Flow<String>

    suspend fun connect()
    fun disconnect()
    suspend fun authenticate(token: String)
    fun clearToken()
    suspend fun execute(method: String, paramsJson: String?): HalResult
    fun events(pattern: String): Flow<HalEvent>

    /**
     * Whether this client has an embedded runtime, i.e. whether the shared catalog ([catalog]) can answer
     * `system.describe` / `system.status` without HAL Service.
     */
    val hasLocalRuntime: Boolean

    /**
     * The shared catalog behind `system.describe` / `system.status`: HAL merged with the embedded plugins, or
     * the local view alone when [queryRemote] is false or HAL cannot be used. Never re-binds HAL when
     * [queryRemote] is false.
     */
    suspend fun catalog(method: String, paramsJson: String?, queryRemote: Boolean): CatalogOutcome

    fun authRequirement(name: String, target: AuthTarget): AuthRequirement
    fun close()
}

internal interface BridgeBackend {
    fun createClient(spec: ClientSpec): BridgeClient

    /**
     * Requests a token without touching any bridge client's session: the result is returned to JS only (JS
     * owns tokens and calls `setToken` next), so nothing may be adopted by a long-lived client.
     */
    suspend fun requestToken(spec: TokenSpec): TokenInfo
}

/** Production backend over the public `hal-client` SDK. */
@OptIn(InternalHalApi::class)
internal class HalBackend(
    private val context: Context,
    /** Test hook: replaces the AIDL connection of the long-lived clients. */
    private val connectionFactory: ((Context, HalClientConfig) -> RemoteConnection)? = null,
) : BridgeBackend {

    override fun createClient(spec: ClientSpec): BridgeClient {
        val builder = HalClient.builder(context)
            .clientId(spec.clientId)
            // JS TokenManager owns renewal; without a service key the engine can never renew on its own.
            .autoRequestToken(false)
        spec.commandTimeoutMs?.let { builder.commandTimeout(it) }
        spec.tokenTimeoutMs?.let { builder.tokenRequestTimeout(it) }
        connectionFactory?.let { builder.remoteConnectionFactory(it) }
        return HalClientAdapter(builder.build())
    }

    /**
     * A short-lived REMOTE_ONLY client carries the request (consent dialog or the per-call service key).
     * Using a throwaway client keeps the per-call key and permission list out of the long-lived client,
     * whose engine would otherwise adopt the token and, with a service key configured, silently renew it
     * behind JS's back.
     */
    override suspend fun requestToken(spec: TokenSpec): TokenInfo {
        val builder = HalClient.builder(context)
            .clientId(spec.client.clientId)
            .mode(HalMode.REMOTE_ONLY)
            .autoRequestToken(false)
            .requestedPermissions(spec.requestedPermissions)
        spec.client.commandTimeoutMs?.let { builder.commandTimeout(it) }
        spec.client.tokenTimeoutMs?.let { builder.tokenRequestTimeout(it) }
        spec.serviceKey?.let { builder.serviceKey(it) }
        val client = builder.build()
        try {
            return client.requestToken()
        } finally {
            client.close()
        }
    }
}

@OptIn(InternalHalApi::class)
internal class HalClientAdapter(private val client: HalClient) : BridgeClient {
    override val connectionState get() = client.connectionState
    override val authState get() = client.authState
    override val subscriptionStates get() = client.subscriptionStates

    override val sessionInvalidations: Flow<String> get() = client.sessionInvalidations

    override suspend fun connect() = client.connect()
    override fun disconnect() = client.disconnect()
    override suspend fun authenticate(token: String) = client.authenticate(token)
    override fun clearToken() = client.clearToken()
    override suspend fun execute(method: String, paramsJson: String?) = client.execute(method, paramsJson)
    override fun events(pattern: String) = client.events(pattern)
    override val hasLocalRuntime get() = client.hasLocalRuntime
    override suspend fun catalog(method: String, paramsJson: String?, queryRemote: Boolean) =
        client.catalog(method, paramsJson, queryRemote)

    /**
     * `system.describe` / `system.status` with a local runtime are served by the shared catalog (see
     * [BridgeSession.execute]): a token is used when JS has one, never required. Everything else follows the router.
     */
    override fun authRequirement(name: String, target: AuthTarget): AuthRequirement =
        if (target == AuthTarget.METHOD && name in BridgeContract.CATALOG_METHODS && client.hasLocalRuntime) {
            AuthRequirement.PARTIAL
        } else {
            client.authRequirement(name, target)
        }
    override fun close() = client.close()
}
