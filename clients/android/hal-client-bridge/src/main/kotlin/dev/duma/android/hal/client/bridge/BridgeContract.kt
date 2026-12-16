package dev.duma.android.hal.client.bridge

/**
 * The wire contract with `clients/ts/packages/transport-native` (`NativeHalBridge`), as constants.
 * `BridgeContractTest` compares these with `clients/ts/packages/transport-native/contract/bridge-contract.json`,
 * and a vitest checks the same fixture against the TypeScript side, so drift fails on both.
 */
object BridgeContract {
    const val EVENT = "halEvent"
    const val CONNECTION_STATE = "halConnectionState"
    const val AUTH_STATE = "halAuthState"
    const val SESSION_INVALIDATED = "halSessionInvalidated"
    const val SUBSCRIPTION_STATE = "halSubscriptionState"

    val METHODS: List<String> = listOf(
        "createClient", "closeClient", "connect", "disconnect", "getConnectionState", "requestToken",
        "setToken", "execute", "cancel", "subscribe", "unsubscribe", "authRequirement",
    )

    /**
     * Methods served from the shared catalog (HAL merged with the embedded plugins, offline fallback) when the
     * app has a local runtime; not a wire method of their own, they travel through `execute`.
     */
    val CATALOG_METHODS: Set<String> = setOf("system.describe", "system.status")

    val EVENTS: Map<String, String> = linkedMapOf(
        "event" to EVENT,
        "connectionState" to CONNECTION_STATE,
        "authState" to AUTH_STATE,
        "sessionInvalidated" to SESSION_INVALIDATED,
        "subscriptionState" to SUBSCRIPTION_STATE,
    )

    /** Required payload keys per event name. */
    val EVENT_REQUIRED_KEYS: Map<String, List<String>> = mapOf(
        EVENT to listOf("clientId", "event", "data"),
        CONNECTION_STATE to listOf("clientId", "state"),
        AUTH_STATE to listOf("clientId", "state"),
        SESSION_INVALIDATED to listOf("clientId"),
        SUBSCRIPTION_STATE to listOf("clientId", "pattern", "remote"),
    )

    /** Optional payload keys per event name. */
    val EVENT_OPTIONAL_KEYS: Map<String, List<String>> = mapOf(
        EVENT to listOf("source"),
        CONNECTION_STATE to listOf("reason", "error"),
        AUTH_STATE to listOf("token"),
        SESSION_INVALIDATED to listOf("reason"),
        SUBSCRIPTION_STATE to listOf("error"),
    )

    val CONNECTION_STATES = listOf("disconnected", "connecting", "connected", "reconnecting", "unavailable")
    val AUTH_STATES = listOf("unauthenticated", "authenticated", "rejected")
    val REMOTE_SUBSCRIPTION_STATES = listOf("pending", "active", "denied", "unavailable")
    val AUTH_REQUIREMENTS = listOf("none", "partial", "required")

    /** Keys of the JSON argument/result objects crossing the boundary. */
    val CREATE_CLIENT_OPTIONS_KEYS = listOf("clientId", "commandTimeoutMs", "tokenTimeoutMs")
    val TOKEN_REQUEST_KEYS = listOf("clientId", "serviceKey", "requestedPermissions")
    val TOKEN_RESULT_KEYS = listOf("token", "permissions", "expiresAt")
    val EXECUTE_RESULT_KEYS = listOf("result", "provider", "sourceId", "local")
}
