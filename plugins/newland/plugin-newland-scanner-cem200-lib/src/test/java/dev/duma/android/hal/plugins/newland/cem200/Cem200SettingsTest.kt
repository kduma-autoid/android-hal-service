package dev.duma.android.hal.plugins.newland.cem200

import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Command
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class Cem200SettingsTest {
    /** tag+subtag → (factory value, range) from the scanner's own answers to `&` and `^`. */
    private val dump: Map<String, Pair<String, String>> by lazy {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "docs/spec/newland-cem200-params.tsv") }.first { it.exists() }
        file.readLines().drop(1).map { it.split('\t') }.associate { "${it[0]}${it[1]}" to (it[3] to it[4]) }
    }

    private fun rangeAllows(range: String, value: Int): Boolean = range.split('|').any { part ->
        val bounds = part.split('-').map { it.substringBefore('_').toInt() }
        value in bounds.first()..bounds.last()
    }

    @Test
    fun `every writable setting exists on the scanner and every allowed value is in its range`() {
        // SCNTRG starts or ends a scan: a command, not a stored setting, so the scanner lists no value or range for it.
        for (key in Cem200Settings.writableKeys - NlsControl.TRIGGER) {
            val (_, range) = dump.getValue(key.toString())
            for (value in listOf(0, 1, 2, 3, 4, 15, 1_000, NlsControl.MAX_TIMEOUT, NlsControl.MAX_TIMEOUT + 1)) {
                val allowed = runCatching { Cem200Settings.validateWrites(mapOf(key to value)) }.isSuccess
                if (allowed) assertTrue(rangeAllows(range, value), "$key=$value outside $range")
            }
        }
    }

    @Test
    fun `factory values match the scanner's`() {
        for ((name, entry) in Cem200Settings.symbologies) {
            assertEquals(if (entry.second) "1" else "0", dump.getValue(entry.first.toString()).first, name)
        }
        for ((symbology, options) in Cem200Settings.options) for ((name, option) in options) {
            assertEquals(dump.getValue(option.id.toString()).first, option.factory.toString(), "$symbology.$name")
        }
    }

    @Test
    fun `dangerous and unknown settings are refused`() {
        for (name in listOf("CUSDEF", "FACDEF", "ALLENA", "INTERF", "C39MIN", "UPAAD2", "SCNENA", "SCNTCE")) {
            assertFailsWith<IllegalArgumentException>(name) { Cem200Settings.validateWrites(mapOf(Key.of(name) to 0)) }
        }
        assertFailsWith<IllegalArgumentException> { Cem200Settings.validateWrites(mapOf(Key.of("SCNMOD") to 15)) }
        assertFailsWith<IllegalArgumentException> { Cem200Settings.validateWrites(mapOf(Key.of("E13CHK") to 0)) }
        assertFailsWith<IllegalArgumentException> { Cem200Settings.validateWrites(emptyMap()) }
    }

    @Test
    fun `the factory examples parse back to every setting and every command fits a report`() {
        val symbologies = Cem200Settings.parseSymbologies(Cem200Settings.factorySymbologies)
        assertEquals(Cem200Settings.symbologies.values.map { it.first }.toSet(), symbologies.keys)
        val options = Cem200Settings.parseOptions(Cem200Settings.factoryOptions)
        assertEquals(Cem200Settings.options.values.flatMap { it.values }.map { it.id }.toSet(), options.keys)
        val all = Cem200Settings.validateWrites(symbologies + options)
        for (frame in NlsProtocol.encode(Command.Write(all)) + NlsProtocol.encode(Command.Query(all.keys.toList()))) {
            assertTrue(frame.size <= NlsProtocol.MAX_COMMAND_SIZE)
            val body = String(frame, Charsets.ISO_8859_1).removePrefix("~\u00010000#").removeSuffix(";\u0003")
            assertTrue(body.all { it in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789,;*" }, body)
        }
    }

    @Test
    fun `client values are checked by the options table`() {
        fun parse(json: String) = Cem200Settings.parseOptions(Json.parseToJsonElement(json).jsonObject)
        assertEquals(mapOf(Key.of("E13CHK") to 1, Key.of("EA8EXP") to 1), parse("""{"EAN13":{"transmitCheckDigit":false},"EAN8":{"convertToEan13":true}}"""))
        assertEquals(mapOf(Key.of("C39CHK") to 2), parse("""{"CODE39":{"checkDigit":"verifyAndTransmit"}}"""))
        for (bad in listOf("""{"EAN13":{"transmitCheckDigit":"no"}}""", """{"UPC_A":{"addOn2":true}}""", """{"CODE39":{"checkDigit":"x"}}""", "{}")) {
            assertFailsWith<IllegalArgumentException>(bad) { parse(bad) }
        }
        assertFailsWith<IllegalArgumentException> { Cem200Settings.parseSymbologies(JsonObject(mapOf("AZTEC" to JsonPrimitive(1)))) }
    }
}
