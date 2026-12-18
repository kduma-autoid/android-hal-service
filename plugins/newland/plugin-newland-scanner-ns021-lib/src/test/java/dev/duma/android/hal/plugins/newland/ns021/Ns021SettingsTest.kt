package dev.duma.android.hal.plugins.newland.ns021

import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class Ns021SettingsTest {
    /** tag+subtag → (factory value, range) from ND10217500948's own answers to `&` and `^`. */
    private val dump: Map<String, Pair<String, String>> by lazy {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "docs/spec/newland-ns021-params.tsv") }.first { it.exists() }
        file.readLines().filterNot { it.startsWith("#") }.drop(1).map { it.split('\t') }.associate { "${it[0]}${it[1]}" to (it[4] to it[5]) }
    }

    private fun rangeAllows(range: String, value: Int): Boolean = range.split('|').any { part ->
        val bounds = part.split('-').map { it.toInt() }
        value in bounds.first()..bounds.last()
    }

    @Test
    fun `every writable setting exists on the scanner and every allowed value is in its range`() {
        for (key in Ns021Settings.writableKeys - NlsControl.TRIGGER) {
            val (factory, range) = dump[key.toString()] ?: error("$key was not queried on the scanner")
            assertTrue(factory != "n/a", "$key is refused by the scanner")
            for (value in listOf(0, 1, 2, 3, 4, 15, 1_000, NlsControl.MAX_TIMEOUT, NlsControl.MAX_TIMEOUT + 1)) {
                val allowed = runCatching { Ns021Settings.validateWrites(mapOf(key to value)) }.isSuccess
                if (allowed) assertTrue(rangeAllows(range, value), "$key=$value outside $range")
            }
        }
    }

    @Test
    fun `factory values are the scanner's own`() {
        for ((name, entry) in Ns021Settings.symbologies) {
            assertEquals(if (entry.second) "1" else "0", dump.getValue(entry.first.toString()).first, name)
        }
        for ((symbology, options) in Ns021Settings.options) for ((name, option) in options) {
            val factory = dump.getValue(option.id.toString()).first.toInt()
            assertEquals(factory, option.factory, "$symbology.$name")
        }
    }

    @Test
    fun `dangerous and unknown settings are refused`() {
        for (name in listOf("CUSDEF", "FACDEF", "ALLENA", "INTERF", "KBWPOR", "MQRENA", "EA8REQ", "SCNTCE")) {
            assertFailsWith<IllegalArgumentException>(name) { Ns021Settings.validateWrites(mapOf(Key.of(name) to 0)) }
        }
    }
}
