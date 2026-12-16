package dev.duma.android.hal.transport.aidl

import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.contract.CommandResult
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalResponseMappingTest {
    @Test
    fun `success carries provider and sourceId into the response`() {
        val r = CommandResult.Success("{}", provider = "p.high").withSourceId("com.vendor/.Svc").toHalResponse()
        assertTrue(r.ok)
        assertEquals("p.high", r.provider)
        assertEquals("com.vendor/.Svc", r.sourceId)
    }

    @Test
    fun `success without a sourceId, as for system methods, maps to null`() {
        val r = CommandResult.Success("{}").toHalResponse()
        assertNull(r.provider)
        assertNull(r.sourceId)
    }

    @Test
    fun `sourceId survives a streamed body`() {
        val big = "x".repeat(HalProtocol.INLINE_LIMIT_BYTES + 1024)
        val r = CommandResult.Success(big, provider = "p.high").withSourceId("com.vendor/.Svc").toHalResponse()
        assertTrue(r.result?.isStreamed == true, "the body is streamed")
        settle(r.result) // Robolectric pipes are file-backed: let the writer thread finish before reading
        val received = viaParcel(r, HalResponse.CREATOR)
        r.close() // Robolectric: only one of the original and the copy can work
        assertEquals("com.vendor/.Svc", received.sourceId)
        assertEquals("p.high", received.provider)
        assertEquals(big, received.result?.readUtf8())
    }

    @Test
    fun `failure has no sourceId`() {
        val r = CommandResult.notFound("x").toHalResponse()
        assertEquals(false, r.ok)
        assertNull(r.sourceId)
    }
}
