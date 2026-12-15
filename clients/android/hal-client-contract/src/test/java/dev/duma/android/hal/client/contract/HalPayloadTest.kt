package dev.duma.android.hal.client.contract

import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalPayloadTest {

    private fun <T : Parcelable> roundTrip(value: T, creator: Parcelable.Creator<T>, flags: Int = 0): T {
        val parcel = Parcel.obtain()
        try {
            value.writeToParcel(parcel, flags)
            awaitStreamWriters()
            parcel.setDataPosition(0)
            return creator.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun `null payload round trips`() {
        val p = roundTrip(HalPayload.of(null), HalPayload.CREATOR)
        assertTrue(p.isEmpty)
        assertFalse(p.isStreamed)
        assertEquals(0, p.byteLength)
        assertNull(p.readUtf8())
    }

    @Test
    fun `inline payload round trips and is repeatable`() {
        val json = """{"a":"zażółć"}"""
        val sent = HalPayload.of(json)
        assertFalse(sent.isStreamed)
        val p = roundTrip(sent, HalPayload.CREATOR)
        assertEquals(json.toByteArray().size.toLong(), p.byteLength)
        assertEquals(json, p.readUtf8())
        assertEquals(json, p.readUtf8())
    }

    @Test
    fun `inline limit boundary`() {
        assertFalse(HalPayload.of("x".repeat(HalProtocol.INLINE_LIMIT_BYTES)).isStreamed)
        val big = HalPayload.of("x".repeat(HalProtocol.INLINE_LIMIT_BYTES + 1))
        assertTrue(big.isStreamed)
        big.close()
    }

    @Test
    fun `inline payload honours maxBytes`() {
        assertFailsWith<PayloadTooLargeException> { HalPayload.of("12345").readUtf8(maxBytes = 4) }
    }

    @Test
    fun `unknown format is rejected`() {
        val parcel = Parcel.obtain()
        parcel.writeInt(99)
        parcel.setDataPosition(0)
        assertFailsWith<android.os.BadParcelableException> { HalPayload.CREATOR.createFromParcel(parcel) }
        parcel.recycle()
    }

    @Test
    fun `streamed payload end to end through a parcel`() {
        val text = buildString { while (length < 1_200_000) append("{\"k\":\"zażółć\"},") }
        val sent = HalPayload.of(text)
        assertTrue(sent.isStreamed)
        val received = sent.use { roundTrip(it, HalPayload.CREATOR) }
        assertEquals(text.toByteArray().size.toLong(), received.byteLength)
        assertEquals(text, received.readUtf8())
        assertFailsWith<IllegalStateException> { received.readUtf8() }
    }

    @Test
    fun `streamed payload is rejected by maxBytes before reading and descriptor is consumed`() {
        val sent = HalPayload.of("y".repeat(200_000))
        val received = sent.use { roundTrip(it, HalPayload.CREATOR) }
        assertFailsWith<PayloadTooLargeException> { received.readUtf8(maxBytes = 1000) }
        assertFailsWith<IllegalStateException> { received.readUtf8() }
    }

    @Test
    fun `close is idempotent and prevents reading`() {
        val p = HalPayload.of("z".repeat(100_000))
        p.close()
        p.close()
        assertFailsWith<IllegalStateException> { p.readUtf8() }
        HalPayload.EMPTY.close()
    }

    @Test
    fun `writeToParcel keeps descriptor open unless return value flag`() {
        val p = HalPayload.of("q".repeat(100_000))
        val first = roundTrip(p, HalPayload.CREATOR)
        first.close()
        // still usable: second parcelling works
        val second = roundTrip(p, HalPayload.CREATOR)
        second.close()
        val third = roundTrip(p, HalPayload.CREATOR, Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
        third.close()
        assertFailsWith<IllegalStateException> { roundTrip(p, HalPayload.CREATOR) }
    }
}
