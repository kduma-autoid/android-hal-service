package dev.duma.android.hal.plugins.common.usbscanner

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class JsonParamsTest {
    private val params = Json.parseToJsonElement("""{"i":3,"s":"x","b":true,"is":"3","bs":"true","f":1.5}""").jsonObject

    @Test
    fun `values of their own JSON type are read`() {
        assertEquals(3, JsonParams.integer(params, "i"))
        assertEquals("x", JsonParams.string(params, "s"))
        assertEquals(true, JsonParams.boolean(params, "b"))
        JsonParams.checkKeys(params, params.keys)
    }

    @Test
    fun `other types, missing and unknown keys are refused`() {
        for (key in listOf("is", "f", "b", "missing")) assertFailsWith<IllegalArgumentException>(key) { JsonParams.integer(params, key) }
        for (key in listOf("bs", "i", "missing")) assertFailsWith<IllegalArgumentException>(key) { JsonParams.boolean(params, key) }
        for (key in listOf("i", "b", "missing")) assertFailsWith<IllegalArgumentException>(key) { JsonParams.string(params, key) }
        assertEquals(
            "Unknown parameters: b, is, bs, f",
            assertFailsWith<IllegalArgumentException> { JsonParams.checkKeys(params, setOf("i", "s")) }.message,
        )
    }

    @Test
    fun `hex round trips, whitespace ignored`() {
        assertEquals("00 7F 80 FF", JsonParams.hex(byteArrayOf(0, 0x7F, 0x80.toByte(), -1)))
        assertContentEquals(byteArrayOf(0, 0x7F, 0x80.toByte(), -1), JsonParams.hexBytes(" 00 7f\n80FF ", "data"))
        assertContentEquals(byteArrayOf(), JsonParams.hexBytes("", "data"))
        for (value in listOf("0", "0Z", "0x00")) {
            assertEquals(
                "data must contain hexadecimal byte pairs",
                assertFailsWith<IllegalArgumentException>(value) { JsonParams.hexBytes(value, "data") }.message,
            )
        }
    }
}
