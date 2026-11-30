package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class Ss2222ControllerTest {
    @Test
    fun `single shot keeps first pre-ACK barcode and disables after delivery`() = runTest {
        val events = RecordingEvents()
        lateinit var controller: Ss2222Controller
        lateinit var transport: FakeTransport
        transport = FakeTransport(
            beforeReply = { opcode ->
                if (opcode == SsiCodec.SCAN_ENABLE) {
                    controller.onMessage(transport, "FIRST\r".encodeToByteArray())
                    controller.onMessage(transport, "SECOND\r".encodeToByteArray())
                }
            },
        )
        controller = Ss2222Controller(this, events, commandTimeoutMs = 100)
        events.controller = controller
        transport.deliver = { controller.onMessage(transport, it) }
        controller.initialize(transport)

        controller.start(singleShot = true)
        advanceUntilIdle()

        assertEquals(listOf("FIRST\r"), events.barcodes.map { it.decodeToString() })
        assertEquals(Ss2222Driver.State.IDLE, controller.state)
        assertEquals(listOf(SsiCodec.START_DECODE, SsiCodec.SCAN_DISABLE, SsiCodec.PARAM_SEND), transport.opcodes.takeLast(3))
    }

    @Test
    fun `single shot disables the scanner right after the barcode`() = runTest {
        // Every millisecond the scanner stays enabled it decodes (and beeps) more frames of a
        // rolling QR code, even though HAL discards them.
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = true)

        fixture.controller.onMessage(fixture.transport, "CODE\r".encodeToByteArray())
        fixture.controller.onMessage(fixture.transport, "SECOND\r".encodeToByteArray())
        runCurrent() // no virtual time passes

        assertEquals(listOf(SsiCodec.SCAN_DISABLE, SsiCodec.PARAM_SEND), fixture.transport.opcodes.takeLast(2))
        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
        assertEquals(listOf("CODE\r"), fixture.events.barcodes.map { it.decodeToString() })
    }

    @Test
    fun `a disable queued behind keyboard output is waited for, not resent`() = runTest {
        // FLEX 3, keyboard mode: every command is answered only once the code has been typed out.
        val fixture = fixture(this, commandTimeoutMs = 2_000)
        fixture.transport.outputMsPerByte = 20
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = true)
        val before = fixture.transport.opcodes.size
        fixture.events.states.clear()
        fixture.transport.delayNextMs[SsiCodec.SCAN_DISABLE] = 500 * 12L + 500

        fixture.controller.onMessage(fixture.transport, ByteArray(500) { 'A'.code.toByte() })
        advanceUntilIdle()

        assertEquals(listOf(SsiCodec.SCAN_DISABLE, SsiCodec.PARAM_SEND), fixture.transport.opcodes.drop(before))
        assertEquals(listOf(Ss2222Driver.State.STOPPING, Ss2222Driver.State.IDLE), fixture.events.states)
        assertTrue(!fixture.transport.closed, "the session must not be invalidated")
        assertTrue(fixture.events.errors.isEmpty(), fixture.events.errors.toString())
    }

    @Test
    fun `without keyboard output a missing reply still times out after the command timeout`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 2_000)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = true)
        fixture.transport.suppress += SsiCodec.SCAN_DISABLE
        val started = currentTime

        fixture.controller.onMessage(fixture.transport, ByteArray(500) { 'A'.code.toByte() })
        advanceUntilIdle()

        assertEquals(Ss2222Driver.State.ERROR, fixture.controller.state)
        assertTrue(currentTime - started < 3_000)
    }

    @Test
    fun `a single read uses the scanner's own one-code session and restores its settings`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x88] = 0x1E
        fixture.controller.initialize(fixture.transport)
        val before = fixture.transport.opcodes.size

        fixture.controller.start(singleShot = true)

        assertEquals(
            listOf(SsiCodec.PARAM_SEND, SsiCodec.SCAN_ENABLE, SsiCodec.START_DECODE),
            fixture.transport.opcodes.drop(before),
        )
        assertEquals(0x08, fixture.transport.parameters[0x8A])
        assertEquals(0x63, fixture.transport.parameters[0x88])

        val started = fixture.transport.opcodes.size
        fixture.controller.stop()
        // The decode session is still waiting: SCAN_DISABLE alone would leave it on until it runs out.
        assertEquals(
            listOf(SsiCodec.STOP_DECODE, SsiCodec.SCAN_DISABLE, SsiCodec.PARAM_SEND),
            fixture.transport.opcodes.drop(started),
        )
        assertEquals(0x11, fixture.transport.parameters[0x8A])
        assertEquals(0x1E, fixture.transport.parameters[0x88])
    }

    @Test
    fun `continuous reading stays out of host trigger mode`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        val before = fixture.transport.opcodes.size

        fixture.controller.start(singleShot = false)
        fixture.controller.stop()

        assertEquals(listOf(SsiCodec.SCAN_ENABLE, SsiCodec.SCAN_DISABLE), fixture.transport.opcodes.drop(before))
    }

    @Test
    fun `a single read outlasts the scanner's decode session until a code or a stop`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = true)
        val before = fixture.transport.opcodes.size

        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(
            List(3) { listOf(SsiCodec.STOP_DECODE, SsiCodec.START_DECODE) }.flatten(),
            fixture.transport.opcodes.drop(before),
        )

        fixture.controller.onMessage(fixture.transport, "CODE\r".encodeToByteArray())
        advanceUntilIdle() // would never return if renewing went on
        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
        assertEquals(listOf("CODE\r"), fixture.events.barcodes.map { it.decodeToString() })
    }

    @Test
    fun `a rejected decode session leaves the scanner idle with its settings restored`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.nakNext = SsiCodec.START_DECODE

        val failure = assertFailsWith<DriverException> { fixture.controller.start(singleShot = true) }

        assertEquals("nak", failure.code)
        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
        assertEquals(0x11, fixture.transport.parameters[0x8A])
        assertTrue(fixture.transport.opcodes.contains(SsiCodec.SCAN_DISABLE))
    }

    @Test
    fun `host trigger mode left behind by a killed HAL is not handed back`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x8A] = 0x08
        fixture.transport.parameters[0x88] = 0x63
        fixture.controller.initialize(fixture.transport)

        fixture.controller.controlledClose()

        assertEquals(0x11, fixture.transport.parameters[0x8A])
        assertEquals(0x1E, fixture.transport.parameters[0x88])
    }

    @Test
    fun `connecting waits for a code the scanner is still typing out`() = runTest {
        // FLEX 3: reading on its own after Stop, it answered the first EA after 6.4 s.
        val fixture = fixture(this, commandTimeoutMs = 2_000)
        fixture.transport.outputMsPerByte = 20
        fixture.transport.delayNextMs[SsiCodec.SCAN_DISABLE] = 6_500

        fixture.controller.initialize(fixture.transport)

        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
        assertTrue(fixture.events.errors.isEmpty(), fixture.events.errors.toString())

        // Only that first command gets the extra time.
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE
        val before = currentTime
        assertFailsWith<DriverException> { fixture.controller.start(singleShot = false) }
        assertTrue(currentTime - before < 3_000)
    }

    @Test
    fun `a muted scanner is handed back beeping, after a close and after a failure`() = runTest {
        for (fail in listOf(false, true)) {
            val fixture = fixture(this, commandTimeoutMs = 50)
            fixture.transport.parameters[0x38] = 0 // what a HAL killed earlier left behind
            fixture.controller.muteGoodReadBeep = true
            fixture.controller.initialize(fixture.transport)
            assertEquals(0, fixture.transport.parameters[0x38])

            if (fail) {
                fixture.transport.suppress += SsiCodec.SCAN_ENABLE
                assertFailsWith<DriverException> { fixture.controller.start(singleShot = false) }
            } else {
                fixture.controller.controlledClose()
            }
            assertEquals(1, fixture.transport.parameters[0x38], "failure: $fail")
        }
    }

    @Test
    fun `the AIM id is requested in data mode only, and taken back on close`() = runTest {
        for ((msPerByte, expected) in listOf(0L to 1, 20L to 0)) {
            val fixture = fixture(this)
            fixture.transport.outputMsPerByte = msPerByte
            fixture.transport.parameters[0x2D] = 1 // what a HAL killed in data mode left behind
            fixture.controller.initialize(fixture.transport)
            assertEquals(expected, fixture.transport.parameters[0x2D])
            fixture.controller.controlledClose()
            assertEquals(0, fixture.transport.parameters[0x2D])
        }
    }

    @Test
    fun `codes come as their own bytes, and the conversion is handed back`() = runTest {
        // found on connect -> handed back
        for ((found, back) in listOf(1 to 1, 2 to 2, 0 to 1)) {
            val fixture = fixture(this)
            fixture.transport.parameters[0xF206] = found
            fixture.controller.initialize(fixture.transport)
            assertEquals(0, fixture.transport.parameters[0xF206])
            fixture.controller.controlledClose()
            assertEquals(back, fixture.transport.parameters[0xF206])
        }
    }

    @Test
    fun `closing waits for keyboard output and hands the scanner back reading`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 2_000)
        fixture.transport.outputMsPerByte = 20
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = true)
        fixture.transport.delayNextMs[SsiCodec.SCAN_DISABLE] = 500 * 12L + 500
        fixture.controller.onMessage(fixture.transport, ByteArray(500) { 'A'.code.toByte() })
        runCurrent()

        fixture.controller.controlledClose()
        advanceUntilIdle()

        assertEquals(SsiCodec.SCAN_ENABLE, fixture.transport.opcodes.last())
        assertEquals(0x11, fixture.transport.parameters[0x8A])
        assertTrue(fixture.transport.closed)
        assertTrue(fixture.events.errors.isEmpty(), fixture.events.errors.toString())
    }

    @Test
    fun `continuous emits all scans until explicit stop and ignores stale idle data`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.onMessage(fixture.transport, "STALE\r".encodeToByteArray())
        fixture.controller.start(singleShot = false)
        fixture.controller.onMessage(fixture.transport, "A\r".encodeToByteArray())
        fixture.controller.onMessage(fixture.transport, "B\r".encodeToByteArray())
        fixture.controller.stop()
        fixture.controller.onMessage(fixture.transport, "LATE\r".encodeToByteArray())

        assertEquals(listOf("A\r", "B\r"), fixture.events.barcodes.map { it.decodeToString() })
        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
    }

    @Test
    fun `timeout invalidates transport and late ACK cannot start session`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 50)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE

        val failure = assertFailsWith<DriverException> { fixture.controller.start(singleShot = true) }
        assertEquals("command_timeout", failure.code)
        assertEquals(Ss2222Driver.State.ERROR, fixture.controller.state)
        assertTrue(fixture.transport.closed)

        fixture.controller.onMessage(fixture.transport, ackPacket())
        assertEquals(Ss2222Driver.State.ERROR, fixture.controller.state)
        assertTrue(fixture.events.barcodes.isEmpty())
    }

    @Test
    fun `initialize can switch the USB mode right after the revision check`() = runTest {
        val fixture = fixture(this)

        fixture.controller.initialize(fixture.transport, switchUsbModeTo = 0x0C)

        assertEquals(0x0C, fixture.transport.parameters[USB_MODE_PARAM])
        // Disable, revision, the switch — and nothing configured on an identity that is about to go.
        assertEquals(listOf(SsiCodec.SCAN_DISABLE, SsiCodec.REQUEST_REVISION, SsiCodec.PARAM_SEND), fixture.transport.opcodes)
        assertEquals(Ss2222Driver.State.CONNECTING, fixture.controller.state)
        assertTrue(!fixture.transport.closed)

        // The transport was released: the scanner can be opened again under its new identity.
        val next = FakeTransport()
        next.deliver = { fixture.controller.onMessage(next, it) }
        fixture.controller.initialize(next)
        assertEquals(Ss2222Driver.State.IDLE, fixture.controller.state)
    }

    @Test
    fun `an unacknowledged USB mode switch is taken as done, not as a failure`() = runTest {
        // The scanner may leave the bus before its ACK arrives.
        val fixture = fixture(this)
        fixture.transport.suppress += SsiCodec.PARAM_SEND

        fixture.controller.initialize(fixture.transport, switchUsbModeTo = 0x0C)

        assertEquals(Ss2222Driver.State.CONNECTING, fixture.controller.state)
        assertTrue(!fixture.transport.closed, "the session must not be invalidated")
        assertTrue(fixture.events.errors.isEmpty(), fixture.events.errors.toString())
    }

    @Test
    fun `closing a data-mode session hands the scanner back in keyboard mode`() = runTest {
        val fixture = fixture(this)
        fixture.transport.releaseUsbMode = 0x0E
        fixture.controller.initialize(fixture.transport)
        fixture.transport.parameters[USB_MODE_PARAM] = 0x0C

        fixture.controller.controlledClose()

        assertEquals(0x0E, fixture.transport.parameters[USB_MODE_PARAM])
        val enable = fixture.transport.opcodes.lastIndexOf(SsiCodec.SCAN_ENABLE)
        assertTrue(enable >= 0 && fixture.transport.opcodes.drop(enable).contains(SsiCodec.PARAM_SEND))
    }

    @Test
    fun `a failure in data mode releases the scanner to keyboard mode`() = runTest {
        // Re-enumerating in keyboard mode is the hotplug the driver waits for, so it recovers by itself.
        val fixture = fixture(this, commandTimeoutMs = 50)
        fixture.transport.releaseUsbMode = 0x0E
        fixture.controller.initialize(fixture.transport)
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE

        assertFailsWith<DriverException> { fixture.controller.start(singleShot = true) }

        assertEquals(SsiCodec.PARAM_SEND, fixture.transport.opcodes.last())
        assertEquals(0x0E, fixture.transport.parameters[USB_MODE_PARAM])
    }

    @Test
    fun `a failure leaves the scanner disabled by default`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 50)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE

        assertFailsWith<DriverException> { fixture.controller.start(singleShot = true) }

        assertEquals(
            listOf(SsiCodec.SCAN_ENABLE, SsiCodec.PARAM_SEND, SsiCodec.SCAN_DISABLE),
            fixture.transport.opcodes.takeLast(3),
        )
        assertEquals(0x11, fixture.transport.parameters[0x8A], "not left in host trigger mode")
    }

    @Test
    fun `with keepScanningEnabled a failure hands the scanner back reading`() = runTest {
        // As without HAL: the scanner keeps reading after HAL lets go of it, instead of staying off
        // until it is replugged.
        val fixture = fixture(this, commandTimeoutMs = 50)
        fixture.controller.keepScanningEnabled = true
        fixture.controller.initialize(fixture.transport)
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE

        assertFailsWith<DriverException> { fixture.controller.start(singleShot = true) }

        // The unanswered start, then the release: enable again, never disable.
        assertEquals(
            listOf(SsiCodec.SCAN_ENABLE, SsiCodec.PARAM_SEND, SsiCodec.SCAN_ENABLE),
            fixture.transport.opcodes.takeLast(3),
        )
        assertEquals(0x11, fixture.transport.parameters[0x8A], "not left in host trigger mode")
        assertEquals(Ss2222Driver.State.ERROR, fixture.controller.state)
    }

    @Test
    fun `controlled close restores all snapshots and enables scanner`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x38] = 1
        fixture.controller.initialize(fixture.transport)
        fixture.controller.writeParams(mapOf(0x38 to 0))
        assertEquals(0, fixture.transport.parameters[0x38])

        fixture.controller.controlledClose()

        assertEquals(1, fixture.transport.parameters[0x38])
        assertEquals(0x11, fixture.transport.parameters[0x8A])
        assertEquals(0, fixture.transport.parameters[0xF202])
        assertEquals(SsiCodec.SCAN_ENABLE, fixture.transport.opcodes.last())
        assertTrue(fixture.transport.closed)
    }

    @Test
    fun `close enables scanning even if synchronized parameter restoration is rejected`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.nakNext = SsiCodec.PARAM_SEND

        fixture.controller.controlledClose()

        assertEquals(SsiCodec.SCAN_ENABLE, fixture.transport.opcodes.last())
        assertTrue(fixture.events.errors.any { it.first == "restore_failed" })
        assertTrue(fixture.transport.closed)
    }

    @Test
    fun `readback mismatch rolls parameter back`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x38] = 1
        fixture.controller.initialize(fixture.transport)
        fixture.transport.wrongReadbackAfterWriteFor = 0x38

        val failure = assertFailsWith<DriverException> {
            fixture.controller.writeParams(mapOf(0x38 to 0))
        }

        assertEquals("readback_mismatch", failure.code)
        assertEquals(1, fixture.transport.parameters[0x38])
    }

    @Test
    fun `failed transaction rolls back to immediate previous value not session snapshot`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x38] = 1
        fixture.controller.initialize(fixture.transport)
        fixture.controller.writeParams(mapOf(0x38 to 0))
        fixture.transport.wrongReadbackAfterWriteFor = 0x38

        assertFailsWith<DriverException> {
            fixture.controller.writeParams(mapOf(0x38 to 2))
        }

        assertEquals(0, fixture.transport.parameters[0x38])
        fixture.controller.controlledClose()
        assertEquals(1, fixture.transport.parameters[0x38])
    }

    @Test
    fun `NAK after partial parameter application is rolled back`() = runTest {
        val fixture = fixture(this)
        fixture.transport.parameters[0x38] = 1
        fixture.controller.initialize(fixture.transport)
        fixture.transport.partialWriteThenNakFor = 0x38

        val failure = assertFailsWith<DriverException> {
            fixture.controller.writeParams(mapOf(0x38 to 0))
        }

        assertEquals("nak", failure.code)
        assertEquals(1, fixture.transport.parameters[0x38])
    }

    @Test
    fun `concurrent stop callers share one disable operation`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 1_000)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = false)
        fixture.transport.blockNext = SsiCodec.SCAN_DISABLE

        val first = async { fixture.controller.stop() }
        runCurrent()
        assertEquals(Ss2222Driver.State.STOPPING, fixture.controller.state)
        val second = async { fixture.controller.stop() }
        runCurrent()
        assertTrue(!second.isCompleted)

        fixture.transport.releaseBlocked.complete(Unit)
        first.await()
        second.await()
        assertEquals(2, fixture.transport.opcodes.count { it == SsiCodec.SCAN_DISABLE })
    }

    @Test
    fun `NAK for stop invalidates transport and later stop cannot report success`() = runTest {
        val fixture = fixture(this)
        fixture.controller.initialize(fixture.transport)
        fixture.controller.start(singleShot = false)
        fixture.transport.nakNext = SsiCodec.SCAN_DISABLE

        assertFailsWith<DriverException> { fixture.controller.stop() }
        assertEquals(Ss2222Driver.State.ERROR, fixture.controller.state)
        assertTrue(fixture.transport.closed)

        val second = assertFailsWith<DriverException> { fixture.controller.stop() }
        assertEquals("invalid_state", second.code)
    }

    @Test
    fun `close interrupts initialization and releases transport before return`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 10_000)
        fixture.transport.suppress += SsiCodec.SCAN_DISABLE
        val initialization = async { runCatching { fixture.controller.initialize(fixture.transport) } }
        runCurrent()

        fixture.controller.controlledClose()

        assertTrue(initialization.await().isFailure)
        assertTrue(fixture.transport.closed)
        assertEquals(Ss2222Driver.State.DISCONNECTED, fixture.controller.state)
    }

    @Test
    fun `close waits for active ACK before issuing restore commands`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 1_000)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.blockNext = SsiCodec.SCAN_ENABLE
        val start = async { runCatching { fixture.controller.start(singleShot = false) } }
        runCurrent()
        val close = async { fixture.controller.controlledClose() }
        runCurrent()

        val commandsAtClose = fixture.transport.opcodes.size
        assertTrue(!close.isCompleted)
        assertEquals(SsiCodec.SCAN_ENABLE, fixture.transport.opcodes.last())

        fixture.transport.releaseBlocked.complete(Unit)
        start.await()
        close.await()

        assertTrue(fixture.transport.opcodes.size > commandsAtClose)
        assertTrue(fixture.transport.closed)
        assertEquals(Ss2222Driver.State.DISCONNECTED, fixture.controller.state)
    }

    @Test
    fun `detach interrupts pending command and leaves disconnected`() = runTest {
        val fixture = fixture(this, commandTimeoutMs = 10_000)
        fixture.controller.initialize(fixture.transport)
        fixture.transport.suppress += SsiCodec.SCAN_ENABLE
        val operation = async { runCatching { fixture.controller.start(singleShot = false) } }
        runCurrent()

        fixture.controller.onDetached(fixture.transport)

        val failure = operation.await().exceptionOrNull() as DriverException
        assertEquals("device_disconnected", failure.code)
        assertEquals(Ss2222Driver.State.DISCONNECTED, fixture.controller.state)
    }

    @Test
    fun `old transport ACK and scan cannot enter reconnected session`() = runTest {
        val events = RecordingEvents()
        val controller = Ss2222Controller(this, events, commandTimeoutMs = 1_000)
        events.controller = controller
        val old = FakeTransport().also { transport ->
            transport.deliver = { controller.onMessage(transport, it) }
        }
        controller.initialize(old)
        controller.onDetached(old)

        val current = FakeTransport().also { transport ->
            transport.deliver = { controller.onMessage(transport, it) }
        }
        controller.initialize(current)
        current.suppress += SsiCodec.SCAN_ENABLE
        val start = async { runCatching { controller.start(singleShot = false) } }
        runCurrent()

        controller.onMessage(old, ackPacket())
        controller.onMessage(old, "OLD\r".encodeToByteArray())
        runCurrent()
        assertTrue(!start.isCompleted)
        assertTrue(events.barcodes.isEmpty())

        controller.onMessage(current, ackPacket())
        start.await().getOrThrow()
        controller.onMessage(current, "NEW\r".encodeToByteArray())
        assertEquals(listOf("NEW\r"), events.barcodes.map { it.decodeToString() })
    }

    @Test
    fun `revision parser extracts exact fields`() {
        val info = Ss2222Driver.parseRevision(REVISION.encodeToByteArray())
        assertEquals("SS2222", info.model)
        assertEquals("2502D57G02104", info.productId)
        assertEquals("V3.0.A", info.hardwareVersion)
        assertEquals("2.4.94", info.firmwareVersion)
    }

    private fun fixture(
        scope: kotlinx.coroutines.CoroutineScope,
        commandTimeoutMs: Long = 100,
    ): Fixture {
        val events = RecordingEvents()
        val transport = FakeTransport()
        val controller = Ss2222Controller(scope, events, commandTimeoutMs)
        events.controller = controller
        transport.deliver = { controller.onMessage(transport, it) }
        return Fixture(controller, transport, events)
    }

    private data class Fixture(
        val controller: Ss2222Controller,
        val transport: FakeTransport,
        val events: RecordingEvents,
    )

    private class RecordingEvents : ControllerEvents {
        lateinit var controller: Ss2222Controller
        val states = mutableListOf<Ss2222Driver.State>()
        val barcodes = mutableListOf<ByteArray>()
        val errors = mutableListOf<Pair<String, String>>()
        override fun onStateChanged(state: Ss2222Driver.State) { states += state }
        override fun onBarcode(source: MessageTransport, raw: ByteArray) { barcodes += raw }
        override fun onError(code: String, message: String) { errors += code to message }
        override fun onRevision(packet: SsiCodec.Packet) = Unit
        override fun onTransportInvalidated(transport: MessageTransport) = Unit
    }

    private class FakeTransport(
        val parameters: MutableMap<Int, Int> = mutableMapOf(0x8A to 0x11, 0xF202 to 0),
        private val beforeReply: (Int) -> Unit = {},
    ) : MessageTransport {
        var deliver: (ByteArray) -> Unit = {}
        val opcodes = mutableListOf<Int>()
        val suppress = mutableSetOf<Int>()
        /** Delays the next reply to an opcode, as a scanner still typing a code out does. */
        val delayNextMs = mutableMapOf<Int, Long>()
        override var outputMsPerByte: Long = 0L
        var wrongReadbackFor: Int? = null
        var wrongReadbackAfterWriteFor: Int? = null
        var partialWriteThenNakFor: Int? = null
        var nakNext: Int? = null
        var blockNext: Int? = null
        var releaseBlocked = CompletableDeferred<Unit>()
        var closed = false
        var scanSessions = 0
        override var releaseUsbMode: Int? = null

        override suspend fun send(message: ByteArray) {
            val packet = SsiCodec.decode(message)
            opcodes += packet.opcode
            beforeReply(packet.opcode)
            if (packet.opcode in suppress) return
            delayNextMs.remove(packet.opcode)?.let { delay(it) }
            if (blockNext == packet.opcode) {
                blockNext = null
                releaseBlocked.await()
            }
            if (nakNext == packet.opcode) {
                nakNext = null
                deliver(nakPacket(reason = 6))
                return
            }
            when (packet.opcode) {
                SsiCodec.REQUEST_REVISION -> deliver(
                    SsiCodec.encode(
                        SsiCodec.REPLY_REVISION,
                        REVISION.encodeToByteArray(),
                        source = SsiCodec.SOURCE_SCANNER,
                    ),
                )
                SsiCodec.PARAM_REQUEST -> {
                    val id = decodeParameterId(packet.data)
                    val actual = parameters[id] ?: 0
                    val value = if (wrongReadbackFor == id) {
                        wrongReadbackFor = null
                        actual xor 1
                    } else actual
                    deliver(
                        SsiCodec.encode(
                            SsiCodec.PARAM_SEND,
                            byteArrayOf(0xFF.toByte()) + SsiCodec.parameterBytes(id) + value.toByte(),
                            source = SsiCodec.SOURCE_SCANNER,
                        ),
                    )
                }
                SsiCodec.PARAM_SEND -> {
                    val writes = decodeParameterWrites(packet.data)
                    writes.forEach { (id, value) -> parameters[id] = value }
                    val nakId = partialWriteThenNakFor
                    if (nakId != null && nakId in writes) {
                        partialWriteThenNakFor = null
                        deliver(nakPacket(reason = 6))
                    } else {
                        val faultId = wrongReadbackAfterWriteFor
                        if (faultId != null && faultId in writes) {
                            wrongReadbackAfterWriteFor = null
                            wrongReadbackFor = faultId
                        }
                        deliver(ackPacket())
                    }
                }
                else -> deliver(ackPacket())
            }
        }

        override suspend fun close() { closed = true }
        override fun beginScanSession() { scanSessions++ }

        private fun decodeParameterId(data: ByteArray): Int =
            if ((data[0].toInt() and 0xFF) >= 0xF0) {
                ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
            } else data[0].toInt() and 0xFF

        private fun decodeParameterWrites(data: ByteArray): Map<Int, Int> {
            val result = linkedMapOf<Int, Int>()
            var offset = 1
            while (offset < data.size) {
                val first = data[offset].toInt() and 0xFF
                if (first >= 0xF0) {
                    val id = (first shl 8) or (data[offset + 1].toInt() and 0xFF)
                    result[id] = data[offset + 2].toInt() and 0xFF
                    offset += 3
                } else {
                    result[first] = data[offset + 1].toInt() and 0xFF
                    offset += 2
                }
            }
            return result
        }
    }

    private companion object {
        /** `F2 01`, the scanner's USB mode. */
        const val USB_MODE_PARAM = 0xF201
        const val REVISION = "Product Name:SS2222 Product ID:2502D57G02104 Hardware version:V3.0.A Firmware version:2.4.94"
        fun ackPacket(): ByteArray = SsiCodec.encode(
            SsiCodec.ACK,
            source = SsiCodec.SOURCE_SCANNER,
        )
        fun nakPacket(reason: Int): ByteArray = SsiCodec.encode(
            SsiCodec.NAK,
            byteArrayOf(reason.toByte()),
            source = SsiCodec.SOURCE_SCANNER,
        )
    }
}
