package dev.duma.android.hal.client.bridge

import dev.duma.android.hal.client.core.BackgroundStartRestrictedException
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.HalCancelledException
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalForbiddenException
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.HalTimeoutException
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.PayloadTooLargeException
import dev.duma.android.hal.client.core.ProtocolMismatchException
import dev.duma.android.hal.client.core.ServiceUnavailableException

/**
 * Maps SDK failures to the `code` strings `native-errors.ts` expects (JS: link codes -> `HalConnectionError`,
 * timeout codes -> `HalTimeoutError`, any other code -> `HalError(code)`).
 *
 * | SDK exception                                   | wire `code`            | JS error             |
 * |-------------------------------------------------|------------------------|----------------------|
 * | `HalNotInstalledException` (`hal_not_installed`)| `service_not_installed`| `HalConnectionError` |
 * | `ServiceUnavailableException`                   | `service_unavailable`  | `HalConnectionError` |
 * | `BackgroundStartRestrictedException`            | `service_unavailable`  | `HalConnectionError` |
 * | `ProtocolMismatchException`                     | `connection_failed`    | `HalConnectionError` |
 * | `HalTimeoutException` (`timeout`)               | `request_timeout`      | `HalTimeoutError`    |
 * | `HalCancelledException`, `HalDisposedException`, request cancel, client closed | `cancelled` | `HalError` |
 * | `PayloadTooLargeException`                      | `payload_too_large`    | `HalError`           |
 * | `HalUnauthorizedException`                      | `unauthorized`         | `HalError`           |
 * | `HalForbiddenException`                         | `forbidden`            | `HalError`           |
 * | `CommandFailedException` (service/plugin code)  | the service code (`device_unavailable`, `user_denied`, `invalid_key`, ...) | `HalError` |
 * | unknown bridge client, bad arguments, business `clientId` mismatch | `invalid_params` | `HalError` |
 * | `not_connected` (permanent disconnect, remote needed) | `not_connected`  | `HalConnectionError` |
 * | anything else                                   | `internal_error`       | `HalError`           |
 */
object BridgeErrors {
    const val SERVICE_NOT_INSTALLED = "service_not_installed"
    const val SERVICE_UNAVAILABLE = "service_unavailable"
    const val CONNECTION_FAILED = "connection_failed"
    const val NOT_CONNECTED = "not_connected"
    const val REQUEST_TIMEOUT = "request_timeout"
    const val CANCELLED = "cancelled"
    const val INVALID_PARAMS = "invalid_params"
    const val INTERNAL_ERROR = "internal_error"

    fun map(t: Throwable): BridgeException {
        if (t is BridgeException) return t
        val message = t.message?.takeIf { it.isNotEmpty() } ?: t.javaClass.simpleName
        val code = when (t) {
            is HalNotInstalledException -> SERVICE_NOT_INSTALLED
            is ServiceUnavailableException, is BackgroundStartRestrictedException -> SERVICE_UNAVAILABLE
            is ProtocolMismatchException -> CONNECTION_FAILED
            is HalTimeoutException -> REQUEST_TIMEOUT
            is HalCancelledException, is HalDisposedException -> CANCELLED
            is PayloadTooLargeException -> "payload_too_large"
            is HalUnauthorizedException -> "unauthorized"
            is HalForbiddenException -> "forbidden"
            is CommandFailedException -> t.code
            is HalException -> t.code
            is IllegalArgumentException -> INVALID_PARAMS
            else -> INTERNAL_ERROR
        }
        return BridgeException(code, message, t)
    }

    fun invalid(message: String) = BridgeException(INVALID_PARAMS, message)
    fun cancelled(message: String = "Request cancelled") = BridgeException(CANCELLED, message)
}
