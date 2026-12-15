package dev.duma.android.hal.client.contract

import android.os.Parcel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalResponseTest {

    private fun roundTrip(r: HalResponse, trailer: Int? = null): Pair<HalResponse, Parcel> {
        val parcel = Parcel.obtain()
        r.writeToParcel(parcel, 0)
        awaitStreamWriters()
        if (trailer != null) parcel.writeInt(trailer)
        parcel.setDataPosition(0)
        return HalResponse.CREATOR.createFromParcel(parcel) to parcel
    }

    @Test
    fun `success round trips`() {
        val (r, p) = roundTrip(HalResponse.success("""{"x":1}""", provider = "prov", sourceId = "src"), trailer = 42)
        assertTrue(r.ok)
        assertEquals("""{"x":1}""", r.result!!.readUtf8())
        assertEquals("prov", r.provider)
        assertEquals("src", r.sourceId)
        assertNull(r.errorCode)
        assertEquals(42, p.readInt()) // reader consumed exactly its block
        p.recycle()
    }

    @Test
    fun `success with null body`() {
        val (r, p) = roundTrip(HalResponse.success(null))
        assertTrue(r.ok)
        assertNull(r.result!!.readUtf8())
        p.recycle()
    }

    @Test
    fun `failure round trips`() {
        val (r, p) = roundTrip(HalResponse.failure("unauthorized", "no token", "UNAUTHORIZED"))
        assertFalse(r.ok)
        assertNull(r.result)
        assertEquals("unauthorized", r.errorCode)
        assertEquals("no token", r.errorMessage)
        assertEquals("UNAUTHORIZED", r.errorType)
        p.recycle()
    }

    @Test
    fun `large success streams its body`() {
        val body = "b".repeat(300_000)
        val sent = HalResponse.success(body)
        assertTrue(sent.result!!.isStreamed)
        val (r, p) = sent.use { roundTrip(it) }
        assertEquals(body, r.result!!.readUtf8())
        p.recycle()
    }

    @Test
    fun `reader skips fields appended by a newer format`() {
        val parcel = Parcel.obtain()
        HalResponse.failure("c", "m", "INTERNAL").writeToParcel(parcel, 0)
        // simulate a v1.1 writer: bump block size by appending an extra int inside the block
        val end = parcel.dataPosition()
        parcel.writeInt(777)
        parcel.setDataPosition(4)
        val size = parcel.readInt()
        parcel.setDataPosition(4)
        parcel.writeInt(size + 4)
        parcel.setDataPosition(parcel.dataSize())
        parcel.writeInt(99)
        parcel.setDataPosition(0)
        val r = HalResponse.CREATOR.createFromParcel(parcel)
        assertEquals("c", r.errorCode)
        assertEquals(99, parcel.readInt())
        assertEquals(end + 4, parcel.dataPosition() - 4)
        parcel.recycle()
    }
}
