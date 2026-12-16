package dev.duma.android.hal.client.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ErrorsAndConfigTest {
    @Test
    fun `wire codes map to their subclasses`() {
        assertIs<HalUnauthorizedException>(HalErrors.fromWire("unauthorized", "Invalid token"))
        assertIs<HalForbiddenException>(HalErrors.fromWire("forbidden", "nope"))
        assertIs<HalTimeoutException>(HalErrors.fromWire("timeout", "slow"))
        assertIs<HalCancelledException>(HalErrors.fromWire("cancelled", null))
        assertIs<HalDisposedException>(HalErrors.fromWire("disposed", null))
        assertIs<PayloadTooLargeException>(HalErrors.fromWire("payload_too_large", "big"))
        assertIs<ServiceUnavailableException>(HalErrors.fromWire("service_unavailable", "x"))
        assertIs<HalNotInstalledException>(HalErrors.fromWire("hal_not_installed", "x"))
        assertIs<ProtocolMismatchException>(HalErrors.fromWire("protocol_mismatch", "x"))
        assertIs<BackgroundStartRestrictedException>(HalErrors.fromWire("background_start_restricted", "x"))
    }

    @Test
    fun `subclass codes are the wire codes`() {
        assertEquals("unauthorized", HalUnauthorizedException().code)
        assertEquals("hal_not_installed", HalNotInstalledException().code)
        assertEquals("disposed", HalDisposedException().code)
    }

    @Test
    fun `unknown codes become CommandFailedException with type kept`() {
        val e = HalErrors.fromWire("not_found", "no such method", "NOT_FOUND")
        assertIs<CommandFailedException>(e)
        assertEquals("not_found", e.code)
        assertEquals("NOT_FOUND", e.errorType)
        assertEquals("no such method", e.message)
    }

    @Test
    fun `user_denied is a CommandFailedException and a token denial even though its type is FORBIDDEN`() {
        val e = HalErrors.fromWire("user_denied", "User denied", "FORBIDDEN")
        assertIs<CommandFailedException>(e)
        assertTrue(HalErrors.isTokenDenial(e))
        assertTrue(!HalErrors.isTokenDenial(HalForbiddenException()))
    }

    @Test
    fun `in-memory store round trips`() {
        val s = InMemoryTokenStore()
        assertNull(s.load())
        val t = TokenInfo("a", listOf("p"), 5)
        s.save(t)
        assertEquals(t, s.load())
        s.clear()
        assertNull(s.load())
    }

    @Test
    fun `config defaults`() {
        val c = HalClientConfig(clientId = "c")
        assertEquals(30_000, c.commandTimeoutMs)
        assertEquals(75_000, c.tokenRequestTimeoutMs)
        assertEquals(30_000, c.maxReconnectDelayMs)
        assertEquals("dev.duma.android.hal.service", c.servicePackage)
        assertEquals("dev.duma.hal.HAL_SERVICE", c.serviceAction)
        assertTrue(!c.autoRequestToken)
    }

    @Test
    fun `local catalog json round trip`() {
        val cat = LocalCatalog(
            listOf(LocalPluginEntry("p", 2, true, true, "src", 7, "1.0", "{}", listOf("p.m"), listOf("p.e"), listOf(LocalInterfaceBinding("i", 5, listOf("f"))), listOf("i"))),
            mapOf("i" to "{}"),
        )
        val json = kotlinx.serialization.json.Json.encodeToString(LocalCatalog.serializer(), cat)
        assertEquals(cat, kotlinx.serialization.json.Json.decodeFromString(LocalCatalog.serializer(), json))
    }
}
