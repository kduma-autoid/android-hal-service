package dev.duma.android.hal.client.bridge

import dev.duma.android.hal.client.core.BackgroundStartRestrictedException
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.HalCancelledException
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalErrors
import dev.duma.android.hal.client.core.HalForbiddenException
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.HalTimeoutException
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.PayloadTooLargeException
import dev.duma.android.hal.client.core.ProtocolMismatchException
import dev.duma.android.hal.client.core.ServiceUnavailableException
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BridgeErrorsTest {
    @Test
    fun mappingTable() {
        val table = listOf<Pair<Throwable, String>>(
            HalNotInstalledException() to "service_not_installed",
            ServiceUnavailableException() to "service_unavailable",
            BackgroundStartRestrictedException() to "service_unavailable",
            ProtocolMismatchException() to "connection_failed",
            HalTimeoutException() to "request_timeout",
            HalCancelledException() to "cancelled",
            HalDisposedException() to "cancelled",
            PayloadTooLargeException() to "payload_too_large",
            HalUnauthorizedException() to "unauthorized",
            HalForbiddenException() to "forbidden",
            CommandFailedException("device_unavailable", "x") to "device_unavailable",
            CommandFailedException("user_denied", "x") to "user_denied",
            CommandFailedException("invalid_key", "x") to "invalid_key",
            CommandFailedException("plugin_error", "x") to "plugin_error",
            IllegalArgumentException("bad") to "invalid_params",
            IllegalStateException("oops") to "internal_error",
        )
        for ((t, code) in table) assertEquals(code, BridgeErrors.map(t).code, t.javaClass.simpleName)
    }

    @Test
    fun everyWireCodeOfTheSdkSurvivesTheRoundTrip() {
        // Whatever the SDK builds from a wire code either keeps it or maps to the documented bridge code.
        val renamed = mapOf(
            "hal_not_installed" to "service_not_installed",
            "protocol_mismatch" to "connection_failed",
            "background_start_restricted" to "service_unavailable",
            "timeout" to "request_timeout",
            "disposed" to "cancelled",
        )
        for (code in listOf(
            "unauthorized", "forbidden", "timeout", "cancelled", "disposed", "payload_too_large", "service_unavailable",
            "hal_not_installed", "protocol_mismatch", "background_start_restricted", "device_unavailable", "device_busy",
            "plugin_error", "user_denied", "invalid_key", "key_expired", "restriction_mismatch", "rate_limited",
            "invalid_method", "invalid_params", "parse_error", "session_closed", "protocol_error",
        )) {
            assertEquals(renamed[code] ?: code, BridgeErrors.map(HalErrors.fromWire(code, "m")).code, code)
        }
    }

    @Test
    fun linkAndTimeoutCodesAreOnesTheJsMapperKnows() {
        // native-errors.ts: NATIVE_CONNECTION_ERROR_CODES / NATIVE_TIMEOUT_ERROR_CODES
        val link = setOf("service_unavailable", "service_not_installed", "not_connected", "binder_died", "session_invalidated", "connection_failed")
        val timeouts = setOf("request_timeout", "bridge_timeout")
        assert(BridgeErrors.SERVICE_NOT_INSTALLED in link)
        assert(BridgeErrors.SERVICE_UNAVAILABLE in link)
        assert(BridgeErrors.CONNECTION_FAILED in link)
        assert(BridgeErrors.NOT_CONNECTED in link)
        assert(BridgeErrors.REQUEST_TIMEOUT in timeouts)
    }

    @Test
    fun bridgeExceptionsPassThrough() {
        val e = BridgeException("x", "y")
        assertSame(e, BridgeErrors.map(e))
    }

    @Test
    fun emptyMessageFallsBackToTheClassName() {
        assertEquals("IllegalStateException", BridgeErrors.map(IllegalStateException()).message)
    }
}
