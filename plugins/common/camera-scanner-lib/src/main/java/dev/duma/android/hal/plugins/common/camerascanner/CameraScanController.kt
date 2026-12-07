package dev.duma.android.hal.plugins.common.camerascanner

import android.os.SystemClock
import android.util.Log
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Scan sessions on the camera: frames go to the decoder on the camera's thread; a single read ends with the first code,
 * a continuous one reports each code once while it stays in view. The camera, and its light, run only during a session.
 * The decoder is made on the first session and keeps HAL's symbology settings until [close].
 */
class CameraScanController(
    private val settings: DecoderSettings,
    private val newDecoder: () -> BarcodeDecoder,
    private val frames: FrameSource,
    private val events: Events,
    /** Who reads, for [cameraLock]: the plugin id. */
    private val owner: String = "camera",
    private val cameraLock: CameraLock = CameraLock.process,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
) {
    interface Events {
        fun onStateChanged(state: State)
        fun onBarcode(code: BarcodeDecoder.Decoded)

        /** The camera failed during a session, which has ended. */
        fun onError(code: String, message: String)
    }

    enum class State { IDLE, STARTING, SCANNING }
    enum class Session { NONE, SINGLE, CONTINUOUS }

    private val lock = Any()
    private var decoder: BarcodeDecoder? = null
    private val values = LinkedHashMap(settings.factoryValues)
    /** Codes seen in a continuous session → when last seen. */
    private val seen = HashMap<String, Long>()
    @Volatile private var decodeFailureLogged = false

    /** Gets each frame of a session before it is decoded, on the camera thread; the array is reused after it returns. */
    @Volatile var frameTap: ((luminance: ByteArray, width: Int, height: Int) -> Unit)? = null

    /** How a continuous session reports a code it keeps seeing; changes apply at once. */
    @Volatile var duplicateFilter = DuplicateFilter()
    private var starting: CompletableDeferred<FrameSource.CameraInfo>? = null

    @Volatile var state = State.IDLE
        private set
    @Volatile var session = Session.NONE
        private set
    /** The camera of the running session, or of the last one. */
    @Volatile var camera: FrameSource.CameraInfo? = null
        private set

    /** The decoder library's version, once a session made the decoder; null before. */
    val decoderVersion: String? get() = synchronized(lock) { decoder?.version }

    private val listener = object : FrameSource.Listener {
        override fun onStarted(info: FrameSource.CameraInfo) {
            val waiting = synchronized(lock) {
                if (session == Session.NONE) return
                camera = info
                state = State.SCANNING
                starting.also { starting = null }
            }
            events.onStateChanged(State.SCANNING)
            waiting?.complete(info)
        }

        override fun onFrame(luminance: ByteArray, width: Int, height: Int) = handleFrame(luminance, width, height)

        override fun onFailure(code: String, message: String) {
            val waiting = synchronized(lock) {
                if (session == Session.NONE) return
                starting.also { starting = null }
            }
            end()
            if (waiting != null) waiting.completeExceptionally(ScannerException(code, message))
            else events.onError(code, message)
        }
    }

    /**
     * Starts a session with the light on if [illumination], and returns once frames flow. Throws [ScannerException]:
     * `busy` during a session or while another camera scanner reads, `unavailable` without the decoder, or the camera's
     * failure code.
     */
    suspend fun start(single: Boolean, illumination: Boolean) {
        val waiting = CompletableDeferred<FrameSource.CameraInfo>()
        synchronized(lock) {
            if (session != Session.NONE) throw ScannerException("busy", "The camera scanner is already reading")
            if (decoder == null) decoder = newDecoder().also { created -> values.forEach { (key, value) -> apply(created, key, value) } }
            cameraLock.claim(owner)?.let { holder -> throw ScannerException("busy", "The camera is in use by $holder") }
            seen.clear()
            decodeFailureLogged = false
            session = if (single) Session.SINGLE else Session.CONTINUOUS
            state = State.STARTING
            starting = waiting
        }
        events.onStateChanged(State.STARTING)
        frames.start(illumination, listener)
        val started = withTimeoutOrNull(startTimeoutMs) { waiting.await() }
        if (started == null) {
            end()
            throw ScannerException("command_timeout", "The camera did not start")
        }
    }

    /** Ends the session and turns the camera off; stopping while idle does nothing. */
    fun stop() {
        val waiting = synchronized(lock) {
            if (session == Session.NONE) return
            starting.also { starting = null }
        }
        end()
        waiting?.completeExceptionally(ScannerException("cancelled", "Stopped before the camera started"))
    }

    /** HAL's values of the decoder settings it keeps. */
    fun values(): Map<DecoderSettings.Key, Int> = synchronized(lock) { LinkedHashMap(values) }

    /** Stores [changes] and writes them to the decoder, if one was made yet; throws `nak` if it refused one. */
    fun write(changes: Map<DecoderSettings.Key, Int>) {
        synchronized(lock) {
            val active = decoder
            for ((key, value) in changes) {
                if (active != null && !apply(active, key, value)) throw ScannerException("nak", "The decoder refused $key=$value")
                values[key] = value
            }
        }
    }

    fun close() {
        stop()
        synchronized(lock) {
            decoder?.close()
            decoder = null
        }
    }

    private fun apply(target: BarcodeDecoder, key: DecoderSettings.Key, value: Int): Boolean =
        settings.decoderWrites(key, value).all { (symbol, config, v) -> target.configure(symbol, config, v) }

    private fun handleFrame(luminance: ByteArray, width: Int, height: Int) {
        val active = synchronized(lock) { decoder.takeIf { session != Session.NONE } } ?: return
        frameTap?.let { tap -> runCatching { tap(luminance, width, height) } }
        val found = try {
            active.decode(luminance, width, height)
        } catch (e: InterruptedException) {
            // The camera thread is being stopped: keep its interrupt for the code that stops it.
            Thread.currentThread().interrupt()
            return
        } catch (e: Exception) {
            // Once per session: a decoder that fails on every frame would flood the log.
            if (!decodeFailureLogged) {
                decodeFailureLogged = true
                Log.w(TAG, "The decoder failed on a frame", e)
            }
            return
        }
        if (found.isEmpty()) return
        val now = clock()
        for (code in found) {
            val report = synchronized(lock) {
                when (session) {
                    Session.NONE -> return
                    Session.SINGLE -> {
                        session = Session.NONE
                        true
                    }
                    Session.CONTINUOUS -> isNew(code, now)
                }
            }
            if (report) events.onBarcode(code)
            if (synchronized(lock) { session == Session.NONE }) {
                end()
                return
            }
        }
    }

    /** Whether a continuous session reports [code] seen at [now]; call with [lock] held. */
    private fun isNew(code: BarcodeDecoder.Decoded, now: Long): Boolean {
        val filter = duplicateFilter
        if (filter.mode == DuplicateFilter.Mode.OFF) return true
        val id = code.symbol.toString() + ":" + code.bytes.contentHashCode()
        val last = seen.put(id, now)
        return when (filter.mode) {
            DuplicateFilter.Mode.SESSION -> last == null
            else -> {
                seen.entries.removeAll { now - it.value > maxOf(filter.timeoutMs, 1_000L) * 4 }
                last == null || now - last > filter.timeoutMs
            }
        }
    }

    /**
     * Duplicate filter of continuous reading. [Mode.REREAD]: a code is not reported again until it was out of view for
     * [timeoutMs] (the timer restarts each time it is seen). [Mode.SESSION]: each code once per session. [Mode.OFF]:
     * every frame a code is decoded in.
     */
    data class DuplicateFilter(val mode: Mode = Mode.REREAD, val timeoutMs: Long = REREAD_MS) {
        enum class Mode { OFF, REREAD, SESSION }
    }

    /** Turns the camera off and reports IDLE once per session. */
    private fun end() {
        val wasActive = synchronized(lock) {
            val active = state != State.IDLE
            session = Session.NONE
            state = State.IDLE
            active
        }
        frames.stop()
        cameraLock.release(owner)
        if (wasActive) events.onStateChanged(State.IDLE)
    }

    companion object {
        private const val TAG = "CameraScanner"
        /** A code still in view, or shown again within this time, is not reported again in a continuous session. */
        const val REREAD_MS = 1_000L
        const val START_TIMEOUT_MS = 8_000L
    }
}
