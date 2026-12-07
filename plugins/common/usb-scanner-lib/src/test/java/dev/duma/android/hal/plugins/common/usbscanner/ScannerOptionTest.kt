package dev.duma.android.hal.plugins.common.usbscanner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class ScannerOptionTest {
    private val table: ScannerOptionTable<String> = linkedMapOf(
        "EAN8" to linkedMapOf(
            "transmitCheckDigit" to ScannerOption.switch("EA8CHK", factory = true, off = 1, on = 2),
            "addOn2" to ScannerOption.switch("EA8AD2"),
        ),
        "CODE11" to linkedMapOf(
            "checkDigits" to ScannerOption.choice("C11CHK", linkedMapOf("none" to 0, "one" to 1, "two" to 3), factory = "one"),
        ),
    )

    private fun parse(json: String) = table.parseOptions(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `values map to the scanner's own, in the order given`() {
        assertEquals(
            linkedMapOf("C11CHK" to 3, "EA8CHK" to 1, "EA8AD2" to 1),
            parse("""{"CODE11":{"checkDigits":"two"},"EAN8":{"transmitCheckDigit":false,"addOn2":true}}"""),
        )
        assertEquals(listOf("C11CHK", "EA8CHK", "EA8AD2"), parse("""{"CODE11":{"checkDigits":"two"},"EAN8":{"transmitCheckDigit":false,"addOn2":true}}""").keys.toList())
    }

    @Test
    fun `values read back, unknown ones as null`() {
        val checkDigit = table.getValue("EAN8").getValue("transmitCheckDigit")
        assertEquals(JsonPrimitive(true), checkDigit.decode(2))
        assertEquals(JsonPrimitive(false), checkDigit.decode(1))
        assertEquals(JsonNull, checkDigit.decode(0))
        val checkDigits = table.getValue("CODE11").getValue("checkDigits")
        assertEquals(JsonPrimitive("two"), checkDigits.decode(3))
        assertEquals(JsonNull, checkDigits.decode(2))
        assertEquals(
            Json.parseToJsonElement("""{"EAN8":{"transmitCheckDigit":true,"addOn2":false},"CODE11":{"checkDigits":"none"}}"""),
            table.decodeOptions { if (it == "EA8CHK") 2 else 0 }.also { assertEquals(JsonNull, table.decodeOptions { 7 }.getValue("EAN8").jsonObject.getValue("addOn2")) },
        )
    }

    @Test
    fun `factory values in the table's order`() {
        assertEquals(
            """{"EAN8":{"transmitCheckDigit":true,"addOn2":false},"CODE11":{"checkDigits":"one"}}""",
            table.factoryValues().toString(),
        )
    }

    @Test
    fun `unknown names, wrong types and empty input are refused`() {
        for (input in listOf(
            "{}", """{"EAN8":{}}""", """{"EAN8":true}""", """{"CODE128":{"addOn2":true}}""", """{"EAN8":{"minLength":4}}""",
            """{"EAN8":{"addOn2":"true"}}""", """{"EAN8":{"addOn2":1}}""", """{"CODE11":{"checkDigits":"all"}}""",
            """{"CODE11":{"checkDigits":1}}""",
        )) assertFailsWith<IllegalArgumentException>(input) { parse(input) }
        assertEquals(
            "CODE11.checkDigits must be one of none, one, two",
            assertFailsWith<IllegalArgumentException> { parse("""{"CODE11":{"checkDigits":"all"}}""") }.message,
        )
    }

    @Test
    fun `a choice needs values of its own`() {
        assertFailsWith<IllegalArgumentException> { ScannerOption.choice(1, mapOf("a" to 0, "b" to 0), "a") }
    }
}
