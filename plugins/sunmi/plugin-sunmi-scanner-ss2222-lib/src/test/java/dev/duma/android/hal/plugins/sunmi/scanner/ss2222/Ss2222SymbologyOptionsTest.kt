package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class Ss2222SymbologyOptionsTest {
    private fun parse(json: String) = Ss2222SymbologyOptions.parse(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `options map to their parameters, several symbologies at once`() {
        assertEquals(
            mapOf(0x22 to 0, 0x28 to 0, 0x25 to 1, 0x31 to 1, 0x2C to 1),
            parse(
                """{"UPC_A":{"preamble":"none","transmitCheckDigit":false},"UPC_E":{"convertToUpcA":true},
                    "ITF":{"verifyCheckDigit":true,"transmitCheckDigit":true}}""",
            ),
        )
    }

    @Test
    fun `EAN options map to their parameters`() {
        assertEquals(
            mapOf(0xF216 to 0, 0xF233 to 1, 0xF23A to 1, 0xF23B to 1, 0xF23C to 0, 0xF280 to 0, 0xF237 to 1, 0xF238 to 1, 0xF239 to 1),
            parse(
                """{"EAN13":{"transmitCheckDigit":false,"convertToIssn":true,"addOn2":true,"addOn5":true,"requireAddOn":false},
                    "EAN8":{"transmitCheckDigit":false,"addOn2":true,"addOn5":true,"requireAddOn":true}}""",
            ),
        )
    }

    @Test
    fun `switches for all symbologies at once cannot be written`() {
        for (id in listOf(0xF211, 0xF290)) {
            assertFailsWith<IllegalArgumentException> { Ss2222Parameters.validateWrites(mapOf(id to 0)) }
        }
    }

    @Test
    fun `unknown names, wrong types and empty input are refused`() {
        for (input in listOf(
            "{}", """{"UPC_A":{}}""", """{"UPC_A":true}""", """{"CODE128":{"verifyCheckDigit":true}}""",
            """{"ITF":{"minLength":4}}""", """{"ITF":{"verifyCheckDigit":"opcc"}}""", """{"CODE39":{"fullAscii":"true"}}""", """{"CODE39":{"fullAscii":1}}""",
            """{"UPC_A":{"preamble":"all"}}""", """{"UPC_A":{"preamble":1}}""",
        )) assertFailsWith<IllegalArgumentException>(input) { parse(input) }
    }

    @Test
    fun `values read back, unknown ones as null`() {
        val preamble = Ss2222SymbologyOptions.all.getValue("UPC_A").getValue("preamble")
        assertEquals(JsonPrimitive("country"), preamble.decode(2))
        assertEquals(JsonNull, preamble.decode(7))
        assertEquals(JsonPrimitive(true), Ss2222SymbologyOptions.all.getValue("CODE39").getValue("fullAscii").decode(1))
    }

    @Test
    fun `every option has a parameter of its own that can be read, and no length limit is among them`() {
        val ids = Ss2222SymbologyOptions.all.values.flatMap { it.values }.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(emptySet(), ids.toSet() - Ss2222ReadParameters.ids)
        assertEquals(emptySet(), ids.filter { it in 0x12..0x1F }.toSet())
    }

    @Test
    fun `diagnostic writes keep to the options' values`() {
        assertEquals(mapOf(0x22 to 2), Ss2222Parameters.validateWrites(mapOf(0x22 to 2)))
        assertFailsWith<IllegalArgumentException> { Ss2222Parameters.validateWrites(mapOf(0x22 to 3)) }
        assertFailsWith<IllegalArgumentException> { Ss2222Parameters.validateWrites(mapOf(0x28 to 2)) }
        assertFailsWith<IllegalArgumentException> { Ss2222Parameters.validateWrites(mapOf(0x17 to 8)) }
    }
}
