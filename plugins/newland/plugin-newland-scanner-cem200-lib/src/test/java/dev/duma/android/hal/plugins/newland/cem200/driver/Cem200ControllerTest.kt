package dev.duma.android.hal.plugins.newland.cem200.driver

import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A CEM200 that answers as the real one does (docs/spec/newland-cem200-protocol.md), from a table of settings. */
private class FakeScanner(var feature: Int = 0, val model: String = "NLS-CEM200-SM") : Cem200Link {
    lateinit var controller: NlsController
    val factory = mutableMapOf(
        "AIDENA" to 0, "SCNMOD" to 2, "ORTSET" to 10000, "GRBENA" to 1, "TSUENA" to 1, "E13ENA" to 1, "E13CHK" to 2, "EA8EXP" to 0, "RRDENA" to 1,
    )
    val values = factory.toMutableMap()
    val sent = mutableListOf<String>()
    val triggers = mutableListOf<Int>()
    var answer = true
    var refuse: String? = null
    var closed = false

    override suspend fun send(command: ByteArray) {
        val text = String(command, Charsets.ISO_8859_1)
        sent += text
        if (!answer) return
        val body = text.removePrefix("~\u00010000#").removeSuffix(";\u0003")
        val reply = StringBuilder("#")
        var tag = ""
        body.split(';').forEachIndexed { i, group ->
            if (i > 0) reply.append(';')
            group.split(',').forEachIndexed { j, entry ->
                if (j > 0) reply.append(',')
                val full = if (j == 0) entry.also { tag = it.take(3) } else tag + entry
                val key = full.take(6)
                when {
                    full == "QRYSYS" -> reply.append("QRYSYSProduct Name: $model\r\nFirmware Version: UJ101.YM.G04.1\r\nSerial Number: MA1\r\n\u0006")
                    full.startsWith("BEEPON") -> reply.append(full).append('\u0006')
                    key == "TSUSET" -> reply.append(if (j == 0) "TSUSET0D" else "SET0D").append('\u0006')
                    full.endsWith("*") || full.endsWith("&") -> {
                        val v = if (full.endsWith("*")) values[key] else factory[key]
                        reply.append(if (j == 0) key else key.drop(3)).append(v ?: "").append(if (v == null) '\u0005' else '\u0006')
                    }
                    else -> {
                        val value = full.drop(6).toInt()
                        if (key == "SCNTRG") triggers += value else if (key == refuse) Unit else values[key] = value
                        reply.append(entry).append(if (key == refuse) '\u0015' else '\u0006')
                    }
                }
            }
        }
        reply.append(';')
        controller.onMessage(NlsProtocol.REPLY_PREFIX)
        controller.onMessage(reply.toString().toByteArray(Charsets.ISO_8859_1))
        controller.onMessage(NlsProtocol.REPLY_END)
    }

    override suspend fun readFeature(): Int = feature
    override suspend fun writeFeature(value: Int) { feature = value }
    override suspend fun close() { closed = true }
}

private class MemoryStore(var saved: Map<String, Int> = emptyMap()) : NlsController.SnapshotStore {
    override fun load() = saved
    override fun save(values: Map<String, Int>) { saved = values.toMap() }
    override fun clear() { saved = emptyMap() }
}

private class RecordingEvents : NlsController.Events {
    val barcodes = mutableListOf<String>()
    var ended = 0
    var timeouts = 0
    override fun onBarcode(raw: ByteArray) { barcodes += String(raw, Charsets.ISO_8859_1) }
    override fun onSessionEnded() { ended++ }
    override fun onTimeout() { timeouts++ }
}

class Cem200ControllerTest {
    private fun fixture(scanner: FakeScanner = FakeScanner(), store: MemoryStore = MemoryStore()): Triple<FakeScanner, MemoryStore, Pair<NlsController, RecordingEvents>> {
        val events = RecordingEvents()
        val controller = NlsController(scanner, Cem200Profile(scanner), store, events, commandTimeoutMs = 200)
        scanner.controller = controller
        return Triple(scanner, store, controller to events)
    }

    @Test
    fun `connecting opens the command channel and prepares the scanner, keeping what it had`() = runTest {
        val (scanner, store, pair) = fixture()
        val info = pair.first.initialize(muteBeep = true)
        assertEquals("NLS-CEM200-SM", info.model)
        assertEquals("UJ101.YM.G04.1", info.firmwareVersion)
        assertEquals(1, scanner.feature)
        assertEquals(listOf(0), scanner.triggers) // a freshly powered scanner ignores its first SCNTRG1 otherwise
        assertEquals(mapOf("AIDENA" to 1, "SCNMOD" to 0, "ORTSET" to 0, "GRBENA" to 0), scanner.values.filterKeys { it in setOf("AIDENA", "SCNMOD", "ORTSET", "GRBENA") })
        assertEquals(mapOf("AIDENA" to 0, "SCNMOD" to 2, "ORTSET" to 10000, "GRBENA" to 1), store.saved)
        assertContentEquals(byteArrayOf(0x0D), pair.first.terminator)
        assertTrue(scanner.sent.all { it.startsWith("~\u00010000#") }) // never `@`
    }

    @Test
    fun `releasing restores every value HAL changed and returns the keyboard`() = runTest {
        val (scanner, store, pair) = fixture()
        pair.first.initialize(muteBeep = false)
        pair.first.write(mapOf(NlsProtocol.Key.of("E13CHK") to 1))
        pair.first.release()
        assertEquals(scanner.factory, scanner.values)
        assertEquals(0, scanner.feature)
        assertTrue(scanner.closed)
        assertEquals(emptyMap(), store.saved)
    }

    @Test
    fun `a scanner left with FE 1 by a killed session gets its stored values back, or the factory ones`() = runTest {
        val left = FakeScanner(feature = 1).apply { values["AIDENA"] = 1; values["SCNMOD"] = 0; values["E13CHK"] = 1 }
        val (scanner, store, pair) = fixture(left, MemoryStore(mapOf("AIDENA" to 0, "SCNMOD" to 3, "E13CHK" to 2)))
        pair.first.initialize(muteBeep = false)
        assertEquals(2, scanner.values["E13CHK"]) // the dead session's client option is undone at once
        assertEquals(3, store.saved["SCNMOD"]) // the stored value wins over what HAL itself had left
        assertEquals(10000, store.saved["ORTSET"]) // not stored: the factory value
        pair.first.release()
        assertEquals(3, scanner.values["SCNMOD"])
        assertEquals(0, scanner.values["AIDENA"])
    }

    @Test
    fun `a single read ends with the code it decodes`() = runTest {
        val (scanner, _, pair) = fixture()
        val (controller, events) = pair
        controller.initialize(muteBeep = false)
        controller.start(single = true)
        assertEquals(listOf(0, 1), scanner.triggers)
        assertFailsWith<ScannerException> { controller.start(single = true) }
        controller.onMessage("]E05901234123457\r".toByteArray())
        assertEquals(listOf("]E05901234123457\r"), events.barcodes)
        assertEquals(1, events.ended)
        assertEquals(NlsController.Session.NONE, controller.session)
        controller.stop() // idle: nothing to send
        assertEquals(listOf(0, 1), scanner.triggers)
    }

    @Test
    fun `stop ends a single read with SCNTRG0 and continuous reading with level mode`() = runTest {
        val (scanner, _, pair) = fixture()
        val controller = pair.first
        controller.initialize(muteBeep = false)
        controller.start(single = true)
        controller.stop()
        assertEquals(listOf(0, 1, 0), scanner.triggers)
        controller.start(single = false)
        assertEquals(3, scanner.values["SCNMOD"])
        assertEquals(1, scanner.values["RRDENA"])
        controller.stop()
        assertEquals(0, scanner.values["SCNMOD"])
    }

    @Test
    fun `no reply times out and is reported`() = runTest {
        val (scanner, _, pair) = fixture()
        val (controller, events) = pair
        controller.initialize(muteBeep = false)
        scanner.answer = false
        val e = assertFailsWith<ScannerException> { controller.read(listOf(NlsProtocol.Key.of("E13ENA"))) }
        assertEquals("command_timeout", e.code)
        assertEquals(1, events.timeouts)
    }

    @Test
    fun `another model and refused writes are errors`() = runTest {
        val (_, _, pair) = fixture(FakeScanner(model = "NLS-FM430"))
        assertEquals("unexpected_model", assertFailsWith<ScannerException> { pair.first.initialize(muteBeep = false) }.code)

        val (scanner, _, ok) = fixture()
        ok.first.initialize(muteBeep = false)
        scanner.refuse = "E13CHK"
        assertEquals("nak", assertFailsWith<ScannerException> { ok.first.write(mapOf(NlsProtocol.Key.of("E13CHK") to 1)) }.code)
        assertFailsWith<IllegalArgumentException> { ok.first.write(mapOf(NlsProtocol.Key.of("ALLENA") to 0)) }
    }

    @Test
    fun `the channel that does not open is an error`() = runTest {
        val stuck = object : Cem200Link by FakeScanner() {
            override suspend fun readFeature(): Int = 0
        }
        val controller = NlsController(stuck, Cem200Profile(stuck), MemoryStore(), RecordingEvents(), commandTimeoutMs = 200)
        assertEquals("feature_failed", assertFailsWith<ScannerException> { controller.initialize(muteBeep = false) }.code)
    }
}
