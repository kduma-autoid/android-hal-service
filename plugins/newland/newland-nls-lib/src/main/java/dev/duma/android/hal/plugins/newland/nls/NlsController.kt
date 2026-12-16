package dev.duma.android.hal.plugins.newland.nls

import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.nls.NlsControl as Control
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Command
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One open Newland scanner: its command channel, scan sessions and what HAL changed on it. What differs between models
 * (how the channel opens and closes, the model it expects, what it may write) is its [Profile].
 *
 * Everything HAL writes is temporary (`#`) and handed back on [release]: the value before HAL's first write of a key is
 * kept in [SnapshotStore] before writing it. A scanner the profile reports as left by a session that did not hand it back
 * (HAL was killed) gets its stored values, or the factory ones if there are none. Unplugging the scanner drops every
 * `#` write by itself.
 */
class NlsController(
    private val link: NlsLink,
    private val profile: Profile,
    private val store: SnapshotStore,
    private val events: Events,
    private val commandTimeoutMs: Long = COMMAND_TIMEOUT_MS,
) {
    /** What one model does differently. */
    interface Profile {
        /** The model's whitelist; every write goes through it. */
        val settings: NlsSettings

        /**
         * Opens the command channel. True if an earlier session left HAL's values on the scanner (HAL was killed before
         * handing it back); [store] holds that session's snapshot, if it saved one.
         */
        suspend fun openChannel(store: SnapshotStore): Boolean

        /** After HAL's values were handed back: let the scanner work on its own again. Errors are ignored. */
        suspend fun closeChannel() {}

        /** Throws `unexpected_model` unless [info] is this model. */
        fun checkModel(info: DeviceInfo)

        /**
         * True if the scanner answers `@KEY*` with its flash value: a key's value from before HAL is then read from there,
         * which a session HAL did not hand back cannot have changed. Otherwise the current value, or the factory one
         * after such a session.
         */
        val readsFlash: Boolean get() = false

        /**
         * Written when the scanner is opened, after the terminator was read. Default (CEM200): AIM ids on, level mode
         * (reads only when HAL triggers), no session time limit, and the scanner's beep off if [muteBeep].
         */
        fun setup(muteBeep: Boolean): Map<Key, Int> = linkedMapOf(
            Control.AIM_ID to 1, Control.SCAN_MODE to Control.MODE_LEVEL, Control.SESSION_TIMEOUT to Control.NO_TIMEOUT,
        ).apply { if (muteBeep) put(Control.GOOD_READ_BEEP, 0) }

        /** Written before `SCNTRG1` starts a single read; serial triggers work in level mode only. */
        fun singleRead(): Map<Key, Int> = mapOf(Control.SCAN_MODE to Control.MODE_LEVEL)

        /**
         * Written to read successively. Default: continuous mode, not the factory Sense mode: Sense does not notice codes
         * on a screen (a rolling QR code was not read at all). The reread timeout keeps a code in view from being
         * reported again.
         */
        fun continuousRead(): Map<Key, Int> = linkedMapOf(Control.REREAD_TIMEOUT to 1, Control.SCAN_MODE to Control.MODE_CONTINUOUS)

        /** Written to end successive reads; [original] is a key's value from before HAL, if HAL changed it. */
        fun endContinuous(original: (Key) -> Int?): Map<Key, Int> = mapOf(Control.SCAN_MODE to Control.MODE_LEVEL)
    }

    interface Events {
        fun onBarcode(raw: ByteArray)

        /** A single read ended by itself: the scanner decoded a code. */
        fun onSessionEnded()

        /** A command got no reply: the link can no longer be trusted. */
        fun onTimeout()
    }

    /** Values before HAL's changes, kept across a crash of the process (not of the scanner). */
    interface SnapshotStore {
        fun load(): Map<String, Int>
        fun save(values: Map<String, Int>)
        fun clear()
    }

    data class DeviceInfo(val model: String, val firmwareVersion: String, val decoderVersion: String, val hardwareVersion: String, val serialNumber: String)

    enum class Session { NONE, SINGLE, CONTINUOUS }

    private val commands = Mutex()
    private val replies = NlsReplyAssembler()
    @Volatile private var pending: CompletableDeferred<NlsProtocol.Reply>? = null
    /** Guarded by itself: written by commands, read by release on another thread. */
    private val snapshot = LinkedHashMap<String, Int>()
    private val written = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var dirty = false
    @Volatile private var suffix: ByteArray = byteArrayOf(0x0D)

    @Volatile var session = Session.NONE
        private set

    /** [key]'s value from before HAL first changed it, if HAL did. */
    fun originalValue(key: Key): Int? = synchronized(snapshot) { snapshot[key.toString()] }

    /** The value HAL last wrote to [key] since connecting, if any. */
    fun writtenValue(key: Key): Int? = written[key.toString()]

    /** The code's terminating suffix (`TSU`), to drop from each code. */
    val terminator: ByteArray get() = suffix

    /** Reports from the reader thread, one message each. */
    fun onMessage(message: ByteArray) {
        val waiting = pending
        when (val result = replies.accept(message, waiting != null)) {
            is NlsReplyAssembler.Result.Reply -> waiting?.complete(result.reply)
            is NlsReplyAssembler.Result.Barcode -> {
                events.onBarcode(result.bytes)
                if (session == Session.SINGLE) {
                    session = Session.NONE
                    events.onSessionEnded()
                }
            }
            NlsReplyAssembler.Result.Partial -> Unit
        }
    }

    /** Opens the command channel and prepares the scanner as its [Profile.setup] says. */
    suspend fun initialize(muteBeep: Boolean): DeviceInfo {
        dirty = profile.openChannel(store)
        replies.reset()
        written.clear()
        synchronized(snapshot) {
            snapshot.clear()
            if (dirty) snapshot.putAll(store.load()) else store.clear()
        }
        val info = parseInfo(command(Command.ProductInfo).entries.single().value)
        profile.checkModel(info)
        // The session that left the scanner dirty may also have left client options: put back what it had stored first.
        val leftOver = synchronized(snapshot) { snapshot.mapKeys { Key.of(it.key) } }
        if (dirty && leftOver.isNotEmpty()) command(Command.Write(profile.settings.validateWrites(leftOver)))
        val tsu = read(listOf(Key.of("TSUENA"), Key.of("TSUSET")))
        suffix = if (tsu["TSUENA"] == "1") hexBytes(tsu["TSUSET"].orEmpty()) else byteArrayOf()
        write(profile.setup(muteBeep))
        // A scanner fresh from power-up ignores its first SCNTRG1 (no read until SCNTRG0 and SCNTRG1 again).
        write(mapOf(Control.TRIGGER to 0))
        session = Session.NONE
        return info
    }

    /** Current values of [keys], by name such as `E13CHK`. */
    suspend fun read(keys: List<Key>): Map<String, String> {
        val reply = command(Command.Query(keys))
        return keys.associate { key ->
            val entry = reply[key]
            if (entry == null || entry.status != NlsProtocol.Status.ACK) {
                throw ScannerException("invalid_response", "The scanner did not answer for $key")
            }
            key.toString() to entry.value
        }
    }

    /** Writes [values] (temporary), keeping each key's value from before HAL's first change. */
    suspend fun write(values: Map<Key, Int>) {
        val checked = profile.settings.validateWrites(values)
        val remember = checked.keys.filter { it != Control.TRIGGER && synchronized(snapshot) { it.toString() !in snapshot } }
        if (remember.isNotEmpty()) {
            val originals = when {
                profile.readsFlash -> stored(remember)
                dirty -> factory(remember)
                else -> read(remember)
            }
            val saved = synchronized(snapshot) {
                for (key in remember) originals[key.toString()]?.toIntOrNull()?.let { snapshot[key.toString()] = it }
                snapshot.toMap()
            }
            store.save(saved)
        }
        val reply = command(Command.Write(checked))
        val refused = reply.entries.filter { it.status != NlsProtocol.Status.ACK }
        if (refused.isNotEmpty()) {
            throw ScannerException("nak", "The scanner refused ${refused.joinToString { it.tag + it.sub + it.value }}")
        }
        for ((key, value) in checked) written[key.toString()] = value
    }

    private suspend fun factory(keys: List<Key>): Map<String, String> = answers(keys, command(Command.Query(keys, NlsProtocol.QueryKind.FACTORY)))

    private suspend fun stored(keys: List<Key>): Map<String, String> = answers(keys, command(Command.StoredQuery(keys)))

    private fun answers(keys: List<Key>, reply: NlsProtocol.Reply): Map<String, String> =
        keys.mapNotNull { key -> reply[key]?.takeIf { it.status == NlsProtocol.Status.ACK }?.let { key.toString() to it.value } }.toMap()

    /** One read until a code is decoded or [stop]; or successive codes until [stop] if not [single]. */
    suspend fun start(single: Boolean) {
        if (session != Session.NONE) throw ScannerException("busy", "The scanner is already reading")
        if (single) {
            write(profile.singleRead())
            session = Session.SINGLE
            try {
                write(mapOf(Control.TRIGGER to 1))
            } catch (e: Throwable) {
                session = Session.NONE
                throw e
            }
        } else {
            write(profile.continuousRead())
            session = Session.CONTINUOUS
        }
    }

    /** Ends the session; stopping an idle scanner does nothing. */
    suspend fun stop() {
        when (session) {
            Session.NONE -> return
            Session.SINGLE -> write(mapOf(Control.TRIGGER to 0))
            Session.CONTINUOUS -> write(profile.endContinuous(::originalValue))
        }
        session = Session.NONE
    }

    /** Beeps on the scanner (`BEEPON`), the error beep lower and longer. */
    suspend fun beep(error: Boolean) {
        val reply = command(Command.Beep(if (error) 800 else 2730, if (error) 300 else 80, 20))
        if (!reply.ok) throw ScannerException("nak", "The scanner refused to beep")
    }

    suspend fun productInfo(): DeviceInfo = parseInfo(command(Command.ProductInfo).entries.single().value)

    /** Hands the scanner back: HAL's values restored, then the profile closes its channel. Never throws. */
    suspend fun release() {
        runCatching {
            if (session == Session.SINGLE) command(Command.Write(mapOf(Control.TRIGGER to 0)))
            session = Session.NONE
            val restore = synchronized(snapshot) { snapshot.mapKeys { Key.of(it.key) } }
            if (restore.isNotEmpty()) {
                val reply = command(Command.Write(restore))
                if (reply.ok) store.clear()
            } else store.clear()
        }
        runCatching { profile.closeChannel() }
        link.close()
    }

    /** The scanner left the bus: fail a waiting command now. */
    fun detached() {
        pending?.completeExceptionally(ScannerException("device_disconnected", "The scanner was disconnected"))
        session = Session.NONE
    }

    private suspend fun command(command: Command): NlsProtocol.Reply = commands.withLock {
        val frames = NlsProtocol.encode(command)
        val entries = ArrayList<NlsProtocol.Entry>()
        for (frame in frames) {
            val deferred = CompletableDeferred<NlsProtocol.Reply>()
            pending = deferred
            try {
                link.send(frame)
                val reply = withTimeoutOrNull(commandTimeoutMs) { deferred.await() }
                if (reply == null) {
                    replies.reset()
                    events.onTimeout()
                    throw ScannerException("command_timeout", "The scanner did not answer")
                }
                entries += reply.entries
            } finally {
                pending = null
            }
        }
        NlsProtocol.Reply(entries)
    }

    companion object {
        const val COMMAND_TIMEOUT_MS = 1_500L

        fun parseInfo(text: String): DeviceInfo {
            fun field(name: String) = text.lineSequence().firstOrNull { it.startsWith("$name:") }?.substringAfter(':')?.trim().orEmpty()
            return DeviceInfo(field("Product Name"), field("Firmware Version"), field("Decoder Version"), field("Hardware Version"), field("Serial Number"))
        }

        private fun hexBytes(hex: String): ByteArray =
            if (hex.length % 2 != 0 || hex.any { it !in "0123456789ABCDEFabcdef" }) byteArrayOf()
            else ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}
