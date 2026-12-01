package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal interface MessageTransport {
    suspend fun send(message: ByteArray)
    suspend fun close()
    fun beginScanSession() = Unit
    fun diagnosticState(): String = "unavailable"

    /** `F2 01` USB mode to switch the scanner to when HAL lets go of it, or null to leave it as is. */
    val releaseUsbMode: Int? get() = null

    /** How long the scanner stays busy outputting a barcode, per byte; see [Ss2222Controller]. */
    val outputMsPerByte: Long get() = 0L
}

internal interface ControllerEvents {
    fun onStateChanged(state: Ss2222Driver.State)
    fun onBarcode(source: MessageTransport, raw: ByteArray)
    fun onError(code: String, message: String)
    fun onRevision(packet: SsiCodec.Packet)
    fun onTransportInvalidated(transport: MessageTransport)
    fun onDiagnostic(message: String) = Unit
}

internal class Ss2222Controller(
    private val scope: CoroutineScope,
    private val events: ControllerEvents,
    private val commandTimeoutMs: Long = 2_000,
    private val closeTimeoutMs: Long = 2_500,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Pending(
        val opcode: Int,
        val source: MessageTransport,
        val generation: Long,
        val accepts: (SsiCodec.Packet) -> Boolean,
        val result: CompletableDeferred<SsiCodec.Packet>,
    )

    private val commandMutex = Mutex()
    private val operationMutex = Mutex()
    private val pending = AtomicReference<Pending?>()
    private val sessionLock = Any()
    private val snapshots = LinkedHashMap<Int, Int>()

    /** Last values written since connecting; what the scanner holds otherwise is not known. */
    private val written = ConcurrentHashMap<Int, Int>()

    fun writtenValue(id: Int): Int? = written[id]
    private val earlyBarcodes = ArrayDeque<ByteArray>()

    @Volatile
    private var transport: MessageTransport? = null
    @Volatile
    private var desynchronized = false
    @Volatile
    private var closing = false
    @Volatile
    private var restoring = false
    /**
     * [clockMs] time until which the scanner may still be typing out the codes received so far. Until
     * then it queues commands and answers them all once done (12.5 ms per character measured on FLEX 3),
     * so a missing reply means "busy" and deadlines are stretched. Never resend in the meantime: ACKs
     * carry no transaction id, and each queued duplicate leaves one behind to match a later command.
     */
    private var busyUntilMs = 0L
    /**
     * The scanner is in host trigger mode (`8A=08`) for a single read: it decodes one code per
     * START_DECODE and stops by itself. Disabling it after the code is not enough, it finishes a frame
     * already captured and beeps for that one too.
     */
    private var hostTrigger = false
    private var rearmJob: Job? = null
    private var singleShot = false
    private var singleAccepted = false
    @Volatile
    private var generation = 0L

    @Volatile
    var state: Ss2222Driver.State = Ss2222Driver.State.DISCONNECTED
        private set

    /**
     * Leave the scanner reading on its own when HAL lets go of it after a failure, as it does
     * without HAL, instead of disabling it until it is replugged. Graceful close always re-enables.
     */
    @Volatile
    var keepScanningEnabled = false

    /** Turn the scanner's own good-read beep off on connect, because HAL makes the sound. */
    @Volatile
    var muteGoodReadBeep = false

    /**
     * Opens [newTransport]: disables scanning, checks the revision and configures the scanner. With
     * [switchUsbModeTo], it instead switches the scanner's USB mode (`F2 01`) right after the revision
     * check and lets go of the transport, which is about to leave the bus; state stays CONNECTING until
     * the scanner is opened again under its new identity.
     */
    suspend fun initialize(
        newTransport: MessageTransport,
        switchUsbModeTo: Int? = null,
    ): ByteArray = operationMutex.withLock {
            val myGeneration = synchronized(sessionLock) {
                if (transport != null) throw DriverException("already_open", "Scanner is already open")
                ++generation
                transport = newTransport
                // Until now the scanner read on its own: it may be typing out a code this driver never saw.
                busyUntilMs = if (newTransport.outputMsPerByte > 0) clockMs() + UNSEEN_OUTPUT_MS else 0L
                desynchronized = false
                closing = false
                snapshots.clear()
                written.clear()
                hostTrigger = false
                resetSessionLocked()
                setState(Ss2222Driver.State.CONNECTING)
                generation
            }

            try {
                commandExpectingAck(SsiCodec.SCAN_DISABLE)
                synchronized(sessionLock) { busyUntilMs = 0L } // it answered, so it is done typing
                val revision = queryRevisionInternal()
                synchronized(sessionLock) {
                    checkGenerationLocked(myGeneration, newTransport)
                    events.onRevision(SsiCodec.decode(revision))
                }
                if (switchUsbModeTo != null) {
                    switchUsbModeInternal(newTransport, switchUsbModeTo)
                    return@withLock revision
                }

                val triggerMode = oneByteParameter(PARAM_TRIGGER_MODE)
                val lightMode = oneByteParameter(PARAM_LIGHT_MODE)
                val decodeSession = oneByteParameter(PARAM_DECODE_SESSION)
                synchronized(sessionLock) {
                    // Host trigger mode is what a HAL killed during a single read left behind, never the
                    // scanner's own setting: handed back like that it would read for no one.
                    val leftBehind = triggerMode == TRIGGER_MODE_HOST
                    snapshots[PARAM_DECODE_SESSION] = if (leftBehind) DECODE_SESSION_DEFAULT else decodeSession
                    snapshots[PARAM_TRIGGER_MODE] = if (leftBehind) TRIGGER_MODE_DEFAULT else triggerMode
                    snapshots[PARAM_LIGHT_MODE] = lightMode
                }
                // In keyboard mode the identifier would be typed out with every code.
                val codeId = newTransport.outputMsPerByte == 0L
                synchronized(sessionLock) { snapshots[PARAM_CODE_ID] = CODE_ID_NONE }
                val encoding = oneByteParameter(PARAM_OUTPUT_ENCODING)
                synchronized(sessionLock) {
                    // As for host trigger mode: ours, if a HAL killed earlier left it behind.
                    snapshots[PARAM_OUTPUT_ENCODING] =
                        if (encoding == OUTPUT_ENCODING_RAW) OUTPUT_ENCODING_GBK else encoding
                }
                val mute = muteGoodReadBeep
                // Handed back with the beep on, its factory setting: a 0 read now is most likely what a
                // HAL killed earlier left behind.
                if (mute) synchronized(sessionLock) { snapshots[PARAM_GOOD_READ_BEEP] = 1 }
                writeAndVerify(
                    linkedMapOf(
                        PARAM_TRIGGER_MODE to TRIGGER_MODE_DEFAULT,
                        PARAM_LIGHT_MODE to LIGHT_MODE_FIRMWARE,
                    ).apply {
                        if (mute) put(PARAM_GOOD_READ_BEEP, 0)
                        // Off in keyboard mode also after a HAL killed in data mode.
                        put(PARAM_OUTPUT_ENCODING, OUTPUT_ENCODING_RAW)
                        put(PARAM_CODE_ID, if (codeId) CODE_ID_AIM else CODE_ID_NONE)
                    },
                    captureSnapshots = false,
                )
                synchronized(sessionLock) {
                    checkGenerationLocked(myGeneration, newTransport)
                    setState(Ss2222Driver.State.IDLE)
                }
                revision
            } catch (e: Throwable) {
                val stale = synchronized(sessionLock) {
                    closing || generation != myGeneration || transport !== newTransport
                }
                if (stale) throw e
                if (e is DriverException && e.code == "device_disconnected") throw e
                bestEffortClose(newTransport)
                val publish = synchronized(sessionLock) {
                    if (generation != myGeneration || transport !== newTransport) false else {
                        transport = null
                        setState(Ss2222Driver.State.ERROR)
                        true
                    }
                }
                if (publish) report(e)
                throw e
            }
    }

    suspend fun start(singleShot: Boolean) = operationMutex.withLock {
        synchronized(sessionLock) {
            when (state) {
                Ss2222Driver.State.IDLE -> {
                    ensureConnected().beginScanSession()
                    this.singleShot = singleShot
                    singleAccepted = false
                    earlyBarcodes.clear()
                    setState(Ss2222Driver.State.STARTING)
                }
                Ss2222Driver.State.STARTING,
                Ss2222Driver.State.SCANNING,
                Ss2222Driver.State.STOPPING -> throw DriverException("busy", "Scanner is already active")
                else -> throw unavailable()
            }
        }

        try {
            if (singleShot) {
                synchronized(sessionLock) { hostTrigger = true }
                writeTemporary(
                    linkedMapOf(
                        PARAM_TRIGGER_MODE to TRIGGER_MODE_HOST,
                        PARAM_DECODE_SESSION to DECODE_SESSION_MAX,
                    ),
                )
                commandExpectingAck(SsiCodec.SCAN_ENABLE)
                commandExpectingAck(SsiCodec.START_DECODE)
            } else {
                commandExpectingAck(SsiCodec.SCAN_ENABLE)
            }
        } catch (e: Throwable) {
            if (singleShot && e is DriverException && e.code == "nak") {
                try {
                    commandExpectingAck(SsiCodec.SCAN_DISABLE)
                } catch (_: Throwable) { }
                leaveHostTrigger()
            }
            synchronized(sessionLock) {
                resetSessionLocked()
                if (state != Ss2222Driver.State.ERROR && state != Ss2222Driver.State.DISCONNECTED) {
                    setState(Ss2222Driver.State.IDLE)
                }
            }
            report(e)
            throw e
        }

        val buffered: List<ByteArray>
        val source: MessageTransport
        var autoStop = false
        synchronized(sessionLock) {
            if (state != Ss2222Driver.State.STARTING) return@withLock
            source = transport ?: return@withLock
            setState(Ss2222Driver.State.SCANNING)
            buffered = earlyBarcodes.toList()
            earlyBarcodes.clear()
            if (singleShot && buffered.isNotEmpty()) {
                singleAccepted = true
                autoStop = true
            } else if (singleShot) {
                rearmJob = scope.launch { keepDecoding() }
            }
        }
        if (singleShot) buffered.firstOrNull()?.let { events.onBarcode(source, it) }
        else buffered.forEach { events.onBarcode(source, it) }
        if (autoStop) scope.launch { stopAfterSingleRead() }
    }

    suspend fun stop() = operationMutex.withLock {
        stopInternal()
    }

    private suspend fun stopInternal() {
        val shouldStop = synchronized(sessionLock) {
            when (state) {
                Ss2222Driver.State.DISCONNECTED,
                Ss2222Driver.State.IDLE -> false
                Ss2222Driver.State.STOPPING -> false
                Ss2222Driver.State.STARTING,
                Ss2222Driver.State.SCANNING -> {
                    setState(Ss2222Driver.State.STOPPING)
                    true
                }
                else -> throw unavailable()
            }
        }
        if (!shouldStop) return

        try {
            // SCAN_DISABLE is acknowledged but does not end a decode session that is still waiting for a
            // code: the light stayed on until the session ran out.
            val waiting = synchronized(sessionLock) { hostTrigger && !singleAccepted }
            if (waiting) commandExpectingAck(SsiCodec.STOP_DECODE)
            commandExpectingAck(SsiCodec.SCAN_DISABLE)
            leaveHostTrigger()
            synchronized(sessionLock) {
                resetSessionLocked()
                if (state != Ss2222Driver.State.DISCONNECTED && state != Ss2222Driver.State.ERROR) {
                    setState(Ss2222Driver.State.IDLE)
                }
            }
        } catch (e: Throwable) {
            if (e is DriverException && e.code == "nak") {
                transport?.let { active ->
                    invalidate(active, DriverException("stop_rejected", "Scanner rejected SCAN_DISABLE", e))
                }
            }
            report(e)
            throw e
        }
    }

    /** A decode session lasts 9.9 s at most, a single read waits as long as it takes. */
    private suspend fun keepDecoding() {
        while (true) {
            delay(REARM_MS)
            // Cancelling a command half-way would desynchronize SSI, so only the delay is cancellable.
            withContext(NonCancellable) {
                operationMutex.withLock {
                    try {
                        if (!awaitingSingleRead()) return@withLock
                        commandExpectingAck(SsiCodec.STOP_DECODE)
                        // A code may have come in before the session was stopped.
                        if (awaitingSingleRead()) commandExpectingAck(SsiCodec.START_DECODE)
                    } catch (e: Throwable) {
                        report(e)
                    }
                }
            }
        }
    }

    private fun awaitingSingleRead(): Boolean = synchronized(sessionLock) {
        state == Ss2222Driver.State.SCANNING && singleShot && !singleAccepted && !closing
    }

    /** Back to the reading mode of [startContinuous][start]; a failure does not fail the stop. */
    private suspend fun leaveHostTrigger() {
        val restore = synchronized(sessionLock) {
            // While closing, restoreSnapshots() does this.
            if (!hostTrigger || closing) return
            hostTriggerRestoreLocked()
        }
        try {
            writeTemporary(restore)
            synchronized(sessionLock) { hostTrigger = false }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private fun hostTriggerRestoreLocked(): Map<Int, Int> = linkedMapOf(
        PARAM_TRIGGER_MODE to TRIGGER_MODE_DEFAULT,
        PARAM_DECODE_SESSION to (snapshots[PARAM_DECODE_SESSION] ?: DECODE_SESSION_DEFAULT),
    )

    private suspend fun writeTemporary(values: Map<Int, Int>) =
        commandExpectingAck(SsiCodec.PARAM_SEND, SsiCodec.parameterWriteData(values))

    suspend fun beep(error: Boolean) {
        operationMutex.withLock {
            ensureOperational()
            commandExpectingAck(SsiCodec.BEEP, byteArrayOf(if (error) 1 else 0))
        }
    }

    suspend fun readParam(id: Int): ByteArray = operationMutex.withLock {
        ensureOperational()
        readParamInternal(id)
    }

    private suspend fun readParamInternal(id: Int): ByteArray {
        val idBytes = try {
            SsiCodec.parameterBytes(id)
        } catch (e: IllegalArgumentException) {
            throw DriverException("invalid_parameter", e.message ?: "Invalid parameter", e)
        }
        val packet = command(SsiCodec.PARAM_REQUEST, idBytes) {
            SsiCodec.isNak(it) || SsiCodec.parameterReplyValue(it, id) != null
        }
        throwIfNak(packet, SsiCodec.PARAM_REQUEST)
        return SsiCodec.parameterReplyValue(packet, id)
            ?: throw DriverException("invalid_response", "PARAM_REQUEST reply did not contain parameter 0x${id.toString(16)}")
    }

    suspend fun writeParams(values: Map<Int, Int>) = operationMutex.withLock {
        if (state != Ss2222Driver.State.IDLE) {
            throw DriverException("invalid_state", "Parameters may only be changed while the scanner is idle")
        }
        ensureConnected()
        writeAndVerify(values, captureSnapshots = true)
    }

    suspend fun queryRevision(): ByteArray = operationMutex.withLock { queryRevisionInternal() }

    private suspend fun queryRevisionInternal(): ByteArray {
        ensureConnected()
        val packet = command(SsiCodec.REQUEST_REVISION) {
            SsiCodec.isRevisionReply(it) || SsiCodec.isNak(it)
        }
        throwIfNak(packet, SsiCodec.REQUEST_REVISION)
        if (!SsiCodec.isRevisionReply(packet)) {
            throw DriverException("invalid_response", "Expected REPLY_REVISION")
        }
        return packet.raw.copyOf()
    }

    /** Called by the active transport for each complete HID message. */
    fun onMessage(source: MessageTransport, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val packet = SsiCodec.decodeOrNull(bytes)
        if (packet != null) {
            var disposition = "stale_transport"
            var waitingOpcode: Int? = null
            val completed = synchronized(sessionLock) {
                if (source !== transport) return@synchronized null
                val request = pending.get()
                waitingOpcode = request?.opcode
                disposition = when {
                    packet.source != SsiCodec.SOURCE_SCANNER -> "wrong_source"
                    request == null -> "unsolicited"
                    request.source !== source || request.generation != generation -> "stale_request"
                    !request.accepts(packet) -> "unexpected_reply"
                    else -> "matched"
                }
                if (disposition == "matched" && request != null) {
                    if (pending.compareAndSet(request, null)) request else {
                        disposition = "pending_changed"
                        null
                    }
                } else null
            }
            completed?.result?.complete(packet)
            events.onDiagnostic(
                "SSI rx opcode=0x${packet.opcode.toString(16)} source=${packet.source} " +
                    "status=${packet.status} dataBytes=${packet.data.size} " +
                    "pending=${waitingOpcode?.toString(16)} result=$disposition",
            )
            return
        }
        if (SsiCodec.looksLikeScannerPacket(bytes)) {
            synchronized(sessionLock) {
                if (source !== transport) return
            }
            events.onDiagnostic("SSI malformed bytes=${bytes.size} state=$state")
            events.onError("invalid_response", "Discarded malformed SSI response")
            return
        }
        events.onDiagnostic("HID data bytes=${bytes.size} state=$state")
        // Discarded codes are typed out as well.
        synchronized(sessionLock) {
            if (source === transport) {
                busyUntilMs = maxOf(busyUntilMs, clockMs()) + bytes.size * source.outputMsPerByte
            }
        }
        acceptBarcode(source, bytes)
    }

    fun onDetached(source: MessageTransport) {
        synchronized(sessionLock) {
            if (source !== transport) return
            generation++
            transport = null
            desynchronized = false // a physical detach creates a new SSI epoch
            snapshots.clear()
            written.clear()
            resetSessionLocked()
            pending.getAndSet(null)?.result?.completeExceptionally(
                DriverException("device_disconnected", "Scanner was disconnected"),
            )
            setState(Ss2222Driver.State.DISCONNECTED)
        }
    }

    suspend fun controlledClose() {
        synchronized(sessionLock) {
            closing = true
            // Keep the current SSI epoch until its pending ACK arrives. The closing flag
            // already prevents initialization and new public operations from proceeding.
            resetSessionLocked()
        }
        try {
            // Long enough for what the scanner is still typing out, else it would be left disabled.
            withTimeout(closeTimeoutMs + remainingBusyMs()) {
                operationMutex.withLock {
                    val active = transport ?: return@withLock
                    restoring = true
                    if (!desynchronized) {
                        try {
                            restoreSnapshots()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            report(DriverException("restore_failed", "Could not restore scanner parameters", e))
                        }
                        // A rejected restore still leaves SSI synchronized. Give scanning back to
                        // other apps even when a saved setting could not be restored.
                        if (!desynchronized && transport === active) {
                            commandExpectingAck(SsiCodec.SCAN_ENABLE)
                        }
                        // Out of data mode: other apps expect the factory keyboard mode.
                        val release = active.releaseUsbMode
                        if (release != null && !desynchronized && transport === active) {
                            try {
                                switchUsbModeInternal(active, release)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                report(DriverException("restore_failed", "Could not restore the scanner's USB mode", e))
                            }
                        }
                    }
                    bestEffortClose(active)
                    synchronized(sessionLock) {
                        if (transport === active) transport = null
                    }
                }
            }
        } catch (e: Throwable) {
            // The active command did not reach a known boundary. Never send restore commands in
            // this SSI epoch: a late response has no transaction id and could match them.
            synchronized(sessionLock) { desynchronized = true }
            report(DriverException("restore_failed", "Could not completely restore scanner state", e))
            val active = transport
            if (active != null) bestEffortClose(active)
            synchronized(sessionLock) {
                if (transport === active) transport = null
            }
        } finally {
            pending.getAndSet(null)?.result?.cancel()
            synchronized(sessionLock) {
                snapshots.clear()
                written.clear()
                restoring = false
                desynchronized = false
                closing = false
                setState(Ss2222Driver.State.DISCONNECTED)
            }
        }
    }

    private suspend fun writeAndVerify(values: Map<Int, Int>, captureSnapshots: Boolean) {
        if (values.isEmpty()) throw DriverException("invalid_parameter", "No parameter values supplied")
        try {
            values.forEach { (id, value) ->
                SsiCodec.parameterBytes(id)
                if (value !in 0..0xFF) throw IllegalArgumentException("Value must fit in one byte")
            }
        } catch (e: IllegalArgumentException) {
            throw DriverException("invalid_parameter", e.message ?: "Invalid parameter", e)
        }

        val before = linkedMapOf<Int, Int>()
        for (id in values.keys) before[id] = oneByteParameter(id)
        if (captureSnapshots) synchronized(sessionLock) {
            before.forEach { (id, value) -> snapshots.putIfAbsent(id, value) }
        }
        val data = try {
            SsiCodec.parameterWriteData(values)
        } catch (e: IllegalArgumentException) {
            throw DriverException("invalid_parameter", e.message ?: "Invalid parameters", e)
        }
        try {
            val packet = command(SsiCodec.PARAM_SEND, data) {
                SsiCodec.isAck(it) || SsiCodec.isNak(it)
            }
            throwIfNak(packet, SsiCodec.PARAM_SEND)
            if (!SsiCodec.isAck(packet)) {
                throw DriverException("invalid_response", "Expected ACK for PARAM_SEND")
            }
            for ((id, expected) in values) {
                val actual = oneByteParameter(id)
                if (actual != expected) {
                    throw DriverException(
                        "readback_mismatch",
                        "Parameter 0x${id.toString(16)} read back as 0x${actual.toString(16)}, expected 0x${expected.toString(16)}",
                    )
                }
            }
            written.putAll(values)
        } catch (e: Throwable) {
            if (!desynchronized) {
                try {
                    rollbackTo(before)
                } catch (rollback: Throwable) {
                    e.addSuppressed(rollback)
                }
            }
            throw e
        }
    }

    private suspend fun rollbackTo(restore: Map<Int, Int>) {
        if (restore.isEmpty()) return
        val packet = command(SsiCodec.PARAM_SEND, SsiCodec.parameterWriteData(restore)) {
            SsiCodec.isAck(it) || SsiCodec.isNak(it)
        }
        throwIfNak(packet, SsiCodec.PARAM_SEND)
        for ((id, expected) in restore) {
            if (oneByteParameter(id) != expected) {
                throw DriverException("rollback_failed", "Rollback readback failed for parameter 0x${id.toString(16)}")
            }
        }
        written.putAll(restore)
    }

    private suspend fun restoreSnapshots() {
        val restore = synchronized(sessionLock) { LinkedHashMap(snapshots) }
        if (restore.isEmpty()) return
        rollbackTo(restore)
    }

    private suspend fun oneByteParameter(id: Int): Int {
        val value = readParamInternal(id)
        if (value.size != 1) {
            throw DriverException("invalid_response", "Parameter 0x${id.toString(16)} is not a one-byte value")
        }
        return value[0].toInt() and 0xFF
    }

    /**
     * Switches the connected scanner to USB mode [mode] (`F2 01`): stops a scan, restores the parameters
     * HAL changed and lets go of the transport. The scanner reappears under a new identity.
     */
    suspend fun switchUsbMode(mode: Int) = operationMutex.withLock {
        val active = ensureConnected()
        if (state == Ss2222Driver.State.STARTING || state == Ss2222Driver.State.SCANNING) stopInternal()
        try {
            restoreSnapshots()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(DriverException("restore_failed", "Could not restore scanner parameters", e))
        }
        switchUsbModeInternal(active, mode)
    }

    /**
     * Sends `PARAM_SEND F2 01 = mode`. The scanner acknowledges and leaves the bus at once, so a missing
     * reply or a failed transfer means it is already switching, not that the session broke: unlike
     * [command] this never invalidates. Only a NAK fails. Afterwards [active] is released.
     */
    private suspend fun switchUsbModeInternal(active: MessageTransport, mode: Int) {
        val reply = commandMutex.withLock {
            val request = synchronized(sessionLock) {
                if (transport !== active) throw DriverException("device_disconnected", "Scanner connection changed")
                Pending(
                    SsiCodec.PARAM_SEND, active, generation,
                    { SsiCodec.isAck(it) || SsiCodec.isNak(it) }, CompletableDeferred(),
                ).also { check(pending.compareAndSet(null, it)) { "Only one SSI request may be outstanding" } }
            }
            events.onDiagnostic("USB mode -> 0x${mode.toString(16)}")
            try {
                withTimeout(USB_MODE_ACK_TIMEOUT_MS + remainingBusyMs()) {
                    active.send(
                        SsiCodec.encode(SsiCodec.PARAM_SEND, SsiCodec.parameterWriteData(mapOf(PARAM_USB_MODE to mode))),
                    )
                    request.result.await()
                }
            } catch (_: TimeoutCancellationException) {
                null
            } catch (e: DriverException) {
                if (e.code == "nak") throw e
                null
            } finally {
                pending.compareAndSet(request, null)
            }
        }
        if (reply != null && SsiCodec.isNak(reply)) {
            throw DriverException("nak", "Scanner rejected USB mode 0x${mode.toString(16)}")
        }
        synchronized(sessionLock) {
            if (transport === active) {
                transport = null
                generation++
                snapshots.clear()
                written.clear()
                resetSessionLocked()
                setState(Ss2222Driver.State.CONNECTING)
            }
        }
    }

    private fun remainingBusyMs(): Long = synchronized(sessionLock) { (busyUntilMs - clockMs()).coerceAtLeast(0L) }

    private suspend fun commandExpectingAck(opcode: Int, data: ByteArray = ByteArray(0)) {
        val packet = command(opcode, data) { SsiCodec.isAck(it) || SsiCodec.isNak(it) }
        throwIfNak(packet, opcode)
        if (!SsiCodec.isAck(packet)) {
            throw DriverException("invalid_response", "Expected ACK for 0x${opcode.toString(16)}")
        }
    }

    private suspend fun command(
        opcode: Int,
        data: ByteArray = ByteArray(0),
        accepts: (SsiCodec.Packet) -> Boolean,
    ): SsiCodec.Packet = commandMutex.withLock {
        val active = ensureConnected()
        if (closing && !restoring) throw DriverException("closing", "Scanner driver is closing")
        if (desynchronized) throw DriverException("desynchronized", "SSI transport requires a physical hotplug")
        val request = synchronized(sessionLock) {
            if (transport !== active) throw DriverException("device_disconnected", "Scanner connection changed")
            Pending(opcode, active, generation, accepts, CompletableDeferred()).also {
                check(pending.compareAndSet(null, it)) { "Only one SSI request may be outstanding" }
            }
        }
        val timeoutMs = commandTimeoutMs + remainingBusyMs()
        val startedAtNs = System.nanoTime()
        fun elapsedMs() = (System.nanoTime() - startedAtNs) / 1_000_000
        events.onDiagnostic("SSI tx opcode=0x${opcode.toString(16)} state=$state ${active.diagnosticState()}")
        try {
            withTimeout(timeoutMs) {
                active.send(SsiCodec.encode(opcode, data))
                events.onDiagnostic("SSI sent opcode=0x${opcode.toString(16)} elapsedMs=${elapsedMs()}")
                request.result.await().also {
                    events.onDiagnostic("SSI complete opcode=0x${opcode.toString(16)} elapsedMs=${elapsedMs()}")
                }
            }
        } catch (e: TimeoutCancellationException) {
            pending.compareAndSet(request, null)
            events.onDiagnostic(
                "SSI timeout opcode=0x${opcode.toString(16)} elapsedMs=${elapsedMs()} ${active.diagnosticState()}",
            )
            val failure = DriverException(
                "command_timeout",
                "No matching reply to SSI command 0x${opcode.toString(16)} within ${timeoutMs}ms",
                e,
            )
            invalidate(active, failure)
            throw failure
        } catch (e: Throwable) {
            pending.compareAndSet(request, null)
            if (e is DriverException && e.code in NON_INVALIDATING_ERRORS) throw e
            val failure = if (e is DriverException) e else DriverException("usb_io", "SSI command failed", e)
            invalidate(active, failure)
            throw failure
        } finally {
            pending.compareAndSet(request, null)
        }
    }

    private suspend fun invalidate(active: MessageTransport, failure: DriverException) {
        val restore = linkedMapOf<Int, Int>()
        synchronized(sessionLock) {
            if (transport !== active) return
            desynchronized = true
            if (hostTrigger) restore += hostTriggerRestoreLocked()
            for (id in listOf(PARAM_GOOD_READ_BEEP, PARAM_CODE_ID, PARAM_OUTPUT_ENCODING)) snapshots[id]?.let { restore[id] = it }
            hostTrigger = false
            resetSessionLocked()
            setState(Ss2222Driver.State.ERROR)
        }
        events.onError(failure.code, failure.message ?: failure.code)
        withContext(NonCancellable) {
            try {
                // In host trigger mode the scanner would not read on its own for anyone else, and muted it
                // would do so silently.
                if (restore.isNotEmpty()) {
                    withTimeout(250) {
                        active.send(SsiCodec.encode(SsiCodec.PARAM_SEND, SsiCodec.parameterWriteData(restore)))
                    }
                }
                val release = if (keepScanningEnabled) SsiCodec.SCAN_ENABLE else SsiCodec.SCAN_DISABLE
                withTimeout(250) { active.send(SsiCodec.encode(release)) }
                // Leaving data mode re-enumerates the scanner in keyboard mode, which also counts as the
                // hotplug the driver waits for after a failure, so it recovers without a replug.
                active.releaseUsbMode?.let { mode ->
                    withTimeout(250) {
                        active.send(
                            SsiCodec.encode(SsiCodec.PARAM_SEND, SsiCodec.parameterWriteData(mapOf(PARAM_USB_MODE to mode))),
                        )
                    }
                }
            } catch (_: Throwable) { }
            bestEffortClose(active)
        }
        synchronized(sessionLock) {
            if (transport === active) transport = null
        }
        events.onTransportInvalidated(active)
    }

    private fun acceptBarcode(source: MessageTransport, bytes: ByteArray) {
        val barcode: ByteArray
        var autoStop = false
        synchronized(sessionLock) {
            if (source !== transport || closing) return
            when (state) {
                Ss2222Driver.State.STARTING -> {
                    if (singleShot) {
                        if (earlyBarcodes.isEmpty()) earlyBarcodes += bytes.copyOf()
                    } else if (earlyBarcodes.size < MAX_EARLY_BARCODES) {
                        earlyBarcodes += bytes.copyOf()
                    }
                    return
                }
                Ss2222Driver.State.SCANNING -> {
                    if (singleShot && singleAccepted) return
                    barcode = bytes.copyOf()
                    if (singleShot) {
                        singleAccepted = true
                        autoStop = true
                    }
                }
                else -> return
            }
        }
        events.onBarcode(source, barcode)
        if (autoStop) scope.launch { stopAfterSingleRead() }
    }

    /**
     * Disables the scanner as soon as the single barcode is in: every millisecond it stays enabled it
     * may keep decoding (and beeping) further codes, which HAL would discard. SCAN_DISABLE is sent once.
     * While the scanner types the code out it only queues commands, see [busyUntilMs].
     */
    private suspend fun stopAfterSingleRead() {
        events.onDiagnostic("Auto-stop after single barcode")
        try {
            stop()
        } catch (_: Throwable) {
            // stop() already reports the terminal error through ControllerEvents.
        }
    }

    private fun resetSessionLocked() {
        rearmJob?.cancel()
        rearmJob = null
        singleShot = false
        singleAccepted = false
        earlyBarcodes.clear()
    }

    private fun ensureOperational() {
        if (state !in setOf(Ss2222Driver.State.IDLE, Ss2222Driver.State.SCANNING)) throw unavailable()
        ensureConnected()
    }

    private fun ensureConnected(): MessageTransport = transport
        ?: throw DriverException("not_connected", "Scanner is not connected")

    private fun unavailable() = DriverException("invalid_state", "Scanner is in state $state")

    private fun throwIfNak(packet: SsiCodec.Packet, opcode: Int) {
        if (packet.opcode == SsiCodec.NAK) {
            val reason = SsiCodec.nakReason(packet) ?: -1
            throw DriverException("nak", "Scanner rejected 0x${opcode.toString(16)} with NAK reason $reason")
        }
    }

    private fun setState(newState: Ss2222Driver.State) {
        if (state == newState) return
        state = newState
        events.onStateChanged(newState)
    }

    private fun report(error: Throwable) {
        val driver = error as? DriverException
        events.onError(driver?.code ?: "internal_error", error.message ?: "Unknown scanner error")
    }

    private fun checkGenerationLocked(expected: Long, target: MessageTransport) {
        if (generation != expected || transport !== target || closing) {
            throw DriverException("device_disconnected", "Scanner connection changed during initialization")
        }
    }

    private suspend fun bestEffortClose(target: MessageTransport) {
        try {
            withTimeout(500) { target.close() }
        } catch (_: Throwable) { }
    }

    private companion object {
        const val PARAM_TRIGGER_MODE = 0x8A
        const val PARAM_LIGHT_MODE = 0xF202
        /** `F2 01`: the scanner's USB mode (0E keyboard + HID, 0C data/TTDATA, …). */
        const val PARAM_USB_MODE = 0xF201
        const val USB_MODE_ACK_TIMEOUT_MS = 1_000L
        /** Enough for a code of over 1000 characters. */
        const val UNSEEN_OUTPUT_MS = 15_000L
        const val TRIGGER_MODE_DEFAULT = 0x11
        const val TRIGGER_MODE_HOST = 0x08
        const val PARAM_GOOD_READ_BEEP = 0x38
        /** 0 the code's own bytes, 1 (factory) text converted to GBK, losing what it lacks, 2 to UTF-8. */
        const val PARAM_OUTPUT_ENCODING = 0xF206
        const val OUTPUT_ENCODING_RAW = 0
        const val OUTPUT_ENCODING_GBK = 1
        const val PARAM_CODE_ID = 0x2D
        const val CODE_ID_NONE = 0
        const val CODE_ID_AIM = 1
        /** Length of a START_DECODE session in 100 ms, 0x63 at most. */
        const val PARAM_DECODE_SESSION = 0x88
        const val DECODE_SESSION_MAX = 0x63
        const val DECODE_SESSION_DEFAULT = 0x1E
        /** Renew a decode session before it runs out after 9.9 s. */
        const val REARM_MS = 9_000L
        const val LIGHT_MODE_FIRMWARE = 0x00
        const val MAX_EARLY_BARCODES = 32
        val NON_INVALIDATING_ERRORS = setOf("closing", "device_disconnected", "nak")
    }
}
