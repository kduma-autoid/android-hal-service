package dev.duma.android.hal.plugins.newland.ns021.driver

import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsLink
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * An NS021 over HID POS as ND10217500948 answered on FLEX 3: `#` changes and queries the live value, `@KEY*` returns
 * the stored one, `&` the factory one; `SCNTRG` is a command with no value to query.
 */
private class FakeNs021(val model: String = "NS021") : NlsLink {
    lateinit var controller: NlsController
    val stored = mutableMapOf("AIDENA" to 0, "SCNMOD" to 0, "SCNENA" to 1, "ORTSET" to 3000, "GRBENA" to 1, "TSUENA" to 1, "E13CHK" to 2, "RRDENA" to 1)
    val live = stored.toMutableMap()
    val sent = mutableListOf<String>()
    val triggers = mutableListOf<Int>()

    override suspend fun send(command: ByteArray) {
        val text = String(command, Charsets.ISO_8859_1)
        sent += text
        val mode = text[6]
        val body = text.substring(7).removeSuffix(";\u0003")
        val reply = StringBuilder().append(mode)
        var tag = ""
        body.split(';').forEachIndexed { i, group ->
            if (i > 0) reply.append(';')
            group.split(',').forEachIndexed { j, entry ->
                if (j > 0) reply.append(',')
                val full = if (j == 0) entry.also { tag = it.take(3) } else tag + entry
                val key = full.take(6)
                val echo = if (j == 0) key else key.drop(3)
                when {
                    full == "QRYSYS" -> reply.append("QRYSYSProduct Name: $model\r\nFirmware Version: 1.00.015\r\nSerial Number: ND10217500948\r\n\u0006")
                    key == "TSUSET" -> reply.append(echo).append("0D\u0006")
                    full.endsWith("*") -> {
                        val v = (if (mode == '@') stored else live)[key]
                        reply.append(echo).append(v ?: "").append(if (v == null) '\u0015' else '\u0006')
                    }
                    else -> {
                        check(mode == '#') { "HAL wrote flash: $text" }
                        val value = full.drop(6).toInt()
                        if (key == "SCNTRG") triggers += value else live[key] = value
                        reply.append(entry).append('\u0006')
                    }
                }
            }
        }
        reply.append(';')
        // Unlike the CEM200, one message: prefix, body and end together.
        controller.onMessage(NlsProtocol.REPLY_PREFIX + reply.toString().toByteArray(Charsets.ISO_8859_1) + NlsProtocol.REPLY_END)
    }

    override suspend fun close() {}
}

private class MemoryStore(var saved: Map<String, Int> = emptyMap()) : NlsController.SnapshotStore {
    override fun load() = saved
    override fun save(values: Map<String, Int>) { saved = values.toMap() }
    override fun clear() { saved = emptyMap() }
}

private class Events : NlsController.Events {
    val codes = mutableListOf<String>()
    override fun onBarcode(raw: ByteArray) { codes += String(raw, Charsets.ISO_8859_1) }
    override fun onSessionEnded() {}
    override fun onTimeout() {}
}

class Ns021ControllerTest {
    private fun fixture(scanner: FakeNs021 = FakeNs021(), store: MemoryStore = MemoryStore()): Pair<NlsController, MemoryStore> {
        val controller = NlsController(scanner, Ns021Profile, store, Events(), commandTimeoutMs = 200)
        scanner.controller = controller
        return controller to store
    }

    @Test
    fun `connecting turns AIM ids on and the beep off, and leaves the scan mode alone`() = runTest {
        val scanner = FakeNs021().apply { live["SCNMOD"] = 2 } // in its stand
        val (controller, store) = fixture(scanner)
        assertEquals("NS021", controller.initialize(muteBeep = true).model)
        assertEquals(1, scanner.live["AIDENA"])
        assertEquals(0, scanner.live["GRBENA"])
        assertEquals(0, scanner.live["ORTSET"])
        assertEquals(2, scanner.live["SCNMOD"])
        assertEquals(mapOf("AIDENA" to 0, "ORTSET" to 3000, "GRBENA" to 1), store.saved) // the stored values, from `@`
        // `@` only ever queries: every setting it names ends with `*`.
        val flash = scanner.sent.filter { it[6] == '@' }
        assertTrue(flash.isNotEmpty())
        assertTrue(flash.all { cmd -> cmd.substring(7).removeSuffix(";\u0003").split(';', ',').all { it.endsWith("*") } })
    }

    @Test
    fun `sessions open reading, and idle closes it and puts the user's scan mode back`() = runTest {
        val scanner = FakeNs021()
        val (controller, _) = fixture(scanner)
        controller.initialize(muteBeep = false)
        controller.write(Ns021Profile.idle(readWhenIdle = false, controller::originalValue))
        assertEquals(0, scanner.live["SCNENA"])
        controller.start(single = true)
        assertEquals(1, scanner.live["SCNENA"])
        assertEquals(NlsControl.MODE_LEVEL, scanner.live["SCNMOD"])
        assertEquals(listOf(0, 1), scanner.triggers)
        controller.onMessage("]C0N203197R40230\r".toByteArray())
        controller.write(Ns021Profile.idle(readWhenIdle = false, controller::originalValue))
        assertEquals(0, scanner.live["SCNENA"])

        scanner.stored["SCNMOD"] = 2 // a stand unit stores Sense
        controller.start(single = false)
        assertEquals(NlsControl.MODE_CONTINUOUS, scanner.live["SCNMOD"])
        controller.stop()
        assertEquals(0, scanner.live["SCNMOD"]) // the value HAL found in flash when it first changed it
        controller.write(Ns021Profile.idle(readWhenIdle = true, controller::originalValue))
        assertEquals(1, scanner.live["SCNENA"])
    }

    @Test
    fun `releasing writes back the stored values, and a killed session is put right by the next`() = runTest {
        val scanner = FakeNs021()
        val (controller, store) = fixture(scanner)
        controller.initialize(muteBeep = true)
        controller.write(mapOf(NlsProtocol.Key.of("E13CHK") to 1))
        controller.write(Ns021Profile.idle(readWhenIdle = false, controller::originalValue))
        val left = store.saved
        // HAL is killed here: the scanner keeps HAL's values until it loses power.
        val (next, nextStore) = fixture(scanner, MemoryStore(left))
        next.initialize(muteBeep = false)
        assertEquals(2, scanner.live["E13CHK"])
        assertEquals(1, scanner.live["SCNENA"])
        next.release()
        assertEquals(scanner.stored, scanner.live)
        assertEquals(emptyMap(), nextStore.saved)
    }

    @Test
    fun `another model is refused, and SCNENA is writable here but not flash`() = runTest {
        val (controller, _) = fixture(FakeNs021(model = "NLS-CEM200-SM"))
        assertEquals("unexpected_model", assertFailsWith<ScannerException> { controller.initialize(muteBeep = false) }.code)
        val (ok, _) = fixture()
        ok.initialize(muteBeep = false)
        assertFailsWith<IllegalArgumentException> { ok.write(mapOf(NlsProtocol.Key.of("INTERF") to 3)) }
        assertFailsWith<IllegalArgumentException> { ok.write(mapOf(NlsControl.READING to 2)) }
    }
}
