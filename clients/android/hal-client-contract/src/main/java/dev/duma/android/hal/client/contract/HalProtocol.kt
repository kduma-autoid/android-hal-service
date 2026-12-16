package dev.duma.android.hal.client.contract

/** Constants of the HAL client wire protocol (AIDL v2). */
object HalProtocol {
    /** Value returned by `IHalService.getProtocolVersion()` for this contract. */
    const val VERSION: Int = 2

    /** Intent action used to bind to HAL Service (explicit component is still required). */
    const val ACTION_BIND: String = "dev.duma.hal.HAL_SERVICE"

    /** Package of the HAL Service application. */
    const val SERVICE_PACKAGE: String = "dev.duma.android.hal.service"

    /** Payloads whose UTF-8 encoding is at most this many bytes travel inside the Binder transaction. */
    const val INLINE_LIMIT_BYTES: Int = 64 * 1024

    /** Default upper bound a receiver accepts for a single payload (checked against the declared length). */
    const val DEFAULT_MAX_PAYLOAD_BYTES: Long = 32L * 1024 * 1024

    /** Default wall-clock timeout for writing or reading one streamed payload. */
    const val DEFAULT_STREAM_TIMEOUT_MS: Long = 15_000

    // --- Session-level error codes (HalResponse.errorCode), in addition to the pre-existing ones. ---
    const val ERROR_CANCELLED: String = "cancelled"
    const val ERROR_SESSION_CLOSED: String = "session_closed"
    const val ERROR_PAYLOAD_TOO_LARGE: String = "payload_too_large"
    const val ERROR_PROTOCOL: String = "protocol_error"

    // --- Reasons passed to IHalCallback.onSessionInvalidated. ---
    const val INVALIDATED_TOKEN_REVOKED: String = "token_revoked"
    const val INVALIDATED_TOKEN_EXPIRED: String = "token_expired"
    const val INVALIDATED_SESSION_CLOSED: String = "session_closed"
    const val INVALIDATED_SERVICE_STOPPING: String = "service_stopping"
}
