package dev.duma.android.hal.client.core

open class HalException(val code: String, message: String, cause: Throwable? = null) : Exception(message, cause)

class HalNotInstalledException(message: String = "HAL Service is not installed", cause: Throwable? = null) :
    HalException("hal_not_installed", message, cause)

class ProtocolMismatchException(message: String = "HAL Service speaks an incompatible protocol", cause: Throwable? = null) :
    HalException("protocol_mismatch", message, cause)

class ServiceUnavailableException(message: String = "HAL Service is unavailable", cause: Throwable? = null) :
    HalException("service_unavailable", message, cause)

class BackgroundStartRestrictedException(
    message: String = "Android refused to start HAL Service from the background",
    cause: Throwable? = null,
) : HalException("background_start_restricted", message, cause)

/** The service rejected the token (missing, expired, revoked or bound to another caller), or none is available. */
class HalUnauthorizedException(message: String = "Unauthorized", cause: Throwable? = null) :
    HalException("unauthorized", message, cause)

class HalForbiddenException(message: String = "Forbidden", cause: Throwable? = null) :
    HalException("forbidden", message, cause)

class HalTimeoutException(message: String = "Timed out", cause: Throwable? = null) :
    HalException("timeout", message, cause)

class HalCancelledException(message: String = "Cancelled", cause: Throwable? = null) :
    HalException("cancelled", message, cause)

class HalDisposedException(message: String = "The HAL client has been closed", cause: Throwable? = null) :
    HalException("disposed", message, cause)

class PayloadTooLargeException(message: String = "Payload too large", cause: Throwable? = null) :
    HalException("payload_too_large", message, cause)

/** Any other failure reported by HAL or a plugin; [code] is the wire code, [errorType] the wire `ErrorType` name. */
class CommandFailedException(code: String, message: String, val errorType: String? = null, cause: Throwable? = null) :
    HalException(code, message, cause)

object HalErrors {
    /**
     * Code of a local plugin call that did not start because this app's copy had let go of the device to another
     * implementation (HAL's choice) between the routing decision and the start of the call: nothing ran, so the
     * call can safely be decided again ([HalEngine] does, see there).
     */
    const val OWNERSHIP_RELEASED = "ownership_released"

    /** Codes of a refused token request; retrying with the same credentials will not help. */
    val TOKEN_DENIAL_CODES: Set<String> = setOf("user_denied", "invalid_key", "key_expired", "restriction_mismatch")

    /**
     * Maps a wire failure to the exception subclass. Dispatch is on [code] only: `errorType` is too coarse
     * (e.g. `user_denied` and `forbidden` are both FORBIDDEN, but only the latter is a missing permission) and
     * is kept on [CommandFailedException] for diagnostics.
     */
    fun fromWire(code: String, message: String?, errorType: String? = null): HalException {
        val msg = message ?: code
        return when (code) {
            "unauthorized" -> HalUnauthorizedException(msg)
            "forbidden" -> HalForbiddenException(msg)
            "timeout" -> HalTimeoutException(msg)
            "cancelled" -> HalCancelledException(msg)
            "disposed" -> HalDisposedException(msg)
            "payload_too_large" -> PayloadTooLargeException(msg)
            "service_unavailable" -> ServiceUnavailableException(msg)
            "hal_not_installed" -> HalNotInstalledException(msg)
            "protocol_mismatch" -> ProtocolMismatchException(msg)
            "background_start_restricted" -> BackgroundStartRestrictedException(msg)
            else -> CommandFailedException(code, msg, errorType)
        }
    }

    fun isTokenDenial(e: Throwable): Boolean = e is HalException && e.code in TOKEN_DENIAL_CODES
}
