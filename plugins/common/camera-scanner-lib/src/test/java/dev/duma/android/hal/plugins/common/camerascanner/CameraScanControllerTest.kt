package dev.duma.android.hal.plugins.common.camerascanner

import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder.Decoded
import dev.duma.android.hal.plugins.common.camerascanner.CameraScanController.Session
import dev.duma.android.hal.plugins.common.camerascanner.CameraScanController.State
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Key
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CameraScanControllerTest {
    private val decoder = FakeDecoder()
    private val frames = FakeFrameSource()
    private var now = 0L
    private val states = mutableListOf<State>()
    private val codes = mutableListOf<String>()
    private val errors = mutableListOf<String>()
    private var decodersMade = 0

    private val lock = CameraLock()

    private val controller = CameraScanController(
        settings = TestSettings,
        newDecoder = { decodersMade++; decoder },
        frames = frames,
        events = object : CameraScanController.Events {
            override fun onStateChanged(state: State) { states += state }
            override fun onBarcode(code: Decoded) { codes += "${code.symbol}:${String(code.bytes)}" }
            override fun onError(code: String, message: String) { errors += code }
        },
        owner = "test.scanner",
        cameraLock = lock,
        clock = { now },
        startTimeoutMs = 1_000,
    )

    private fun code(symbol: Int, data: String) = Decoded(symbol, data.toByteArray())

    @Test fun `a single read reports the first code, then turns the camera off`() = runTest {
        controller.start(single = true, illumination = true)
        assertEquals(true, frames.illumination)
        assertEquals(listOf(State.STARTING, State.SCANNING), states)
        frames.frame() // nothing in view
        decoder.queue += listOf(code(Sym.EAN13, "5901234123457"), code(Sym.QRCODE, "second"))
        frames.frame()
        assertEquals(listOf("13:5901234123457"), codes)
        assertEquals(listOf(State.STARTING, State.SCANNING, State.IDLE), states)
        assertEquals(1, frames.stops)
        assertEquals(Session.NONE, controller.session)
    }

    @Test fun `a continuous read reports a code once while it stays in view, and again after it was gone`() = runTest {
        controller.start(single = false, illumination = false)
        assertEquals(false, frames.illumination)
        repeat(5) {
            decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
            frames.frame()
            now += 100
        }
        decoder.queue += listOf(code(Sym.EAN13, "5901234123457"))
        frames.frame()
        now += CameraScanController.REREAD_MS + 1
        decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
        frames.frame()
        assertEquals(listOf("52:HAL", "13:5901234123457", "52:HAL"), codes)
        assertEquals(State.SCANNING, controller.state)
        controller.stop()
        controller.stop() // idle: nothing more
        assertEquals(listOf(State.STARTING, State.SCANNING, State.IDLE), states)
        assertEquals(1, frames.stops)
    }

    @Test fun `the duplicate filter can report each code once per session, or every frame`() = runTest {
        controller.duplicateFilter = CameraScanController.DuplicateFilter(CameraScanController.DuplicateFilter.Mode.SESSION)
        controller.start(single = false, illumination = true)
        repeat(3) {
            decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
            frames.frame()
            now += 10_000
        }
        assertEquals(listOf("52:HAL"), codes)
        controller.duplicateFilter = CameraScanController.DuplicateFilter(CameraScanController.DuplicateFilter.Mode.OFF)
        repeat(2) {
            decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
            frames.frame()
        }
        assertEquals(listOf("52:HAL", "52:HAL", "52:HAL"), codes)
        controller.stop()
        controller.duplicateFilter = CameraScanController.DuplicateFilter(CameraScanController.DuplicateFilter.Mode.SESSION)
        controller.start(single = false, illumination = true) // a new session forgets what was seen
        decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
        frames.frame()
        assertEquals(4, codes.size)
    }

    @Test fun `the reread timeout is how long a code must be gone to be reported again`() = runTest {
        controller.duplicateFilter = CameraScanController.DuplicateFilter(timeoutMs = 3_000)
        controller.start(single = false, illumination = true)
        decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
        frames.frame()
        now += 2_500
        decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
        frames.frame()
        now += 3_001
        decoder.queue += listOf(code(Sym.QRCODE, "HAL"))
        frames.frame()
        assertEquals(listOf("52:HAL", "52:HAL"), codes)
    }

    @Test fun `a second start is busy and the first session goes on`() = runTest {
        controller.start(single = false, illumination = true)
        assertEquals("busy", assertThrows<ScannerException> { controller.start(single = true, illumination = true) }.code)
        assertEquals(Session.CONTINUOUS, controller.session)
    }

    @Test fun `a camera that does not start fails the start with its code and leaves the scanner idle`() = runTest {
        frames.failures += "camera_disabled"
        assertEquals("camera_disabled", assertThrows<ScannerException> { controller.start(single = true, illumination = true) }.code)
        assertEquals(State.IDLE, controller.state)
        assertEquals(Session.NONE, controller.session)
        assertTrue(errors.isEmpty())
        controller.start(single = true, illumination = true) // the next start works
        assertEquals(State.SCANNING, controller.state)
    }

    @Test fun `a camera failing during a session ends it with an error event`() = runTest {
        controller.start(single = false, illumination = true)
        frames.listener!!.onFailure("camera_in_use", "taken")
        assertEquals(listOf("camera_in_use"), errors)
        assertEquals(State.IDLE, controller.state)
    }

    @Test fun `stop before the camera started cancels the start`() = runTest {
        frames.autoStart = false
        val start = async { runCatching { controller.start(single = true, illumination = true) } }
        yield()
        controller.stop()
        assertEquals("cancelled", (start.await().exceptionOrNull() as ScannerException).code)
        assertEquals(State.IDLE, controller.state)
    }

    @Test fun `a camera that never starts times out`() = runTest {
        frames.autoStart = false
        assertEquals("command_timeout", assertThrows<ScannerException> { controller.start(single = true, illumination = true) }.code)
        assertEquals(State.IDLE, controller.state)
    }

    @Test fun `the decoder is made once, gets every setting HAL keeps, and later writes`() = runTest {
        controller.write(mapOf(Key(Sym.HANXIN, DecoderSettings.ENABLE) to 1, TestSettings.ISBN to 1))
        assertEquals(0, decodersMade)
        controller.start(single = true, illumination = true)
        controller.stop()
        controller.start(single = true, illumination = true)
        assertEquals(1, decodersMade)
        assertTrue(Triple(Sym.HANXIN, DecoderSettings.ENABLE, 1) in decoder.configured)
        assertTrue(Triple(Sym.ISBN10, DecoderSettings.ENABLE, 1) in decoder.configured)
        assertTrue(Triple(Sym.ISBN13, DecoderSettings.ENABLE, 0) in decoder.configured)
        assertTrue(Triple(Sym.I25, DecoderSettings.ENABLE, 0) in decoder.configured)

        controller.write(mapOf(Key(Sym.I25, DecoderSettings.ENABLE) to 1))
        assertEquals(Triple(Sym.I25, DecoderSettings.ENABLE, 1), decoder.configured.last())
        assertEquals(1, controller.values()[Key(Sym.I25, DecoderSettings.ENABLE)])
    }

    @Test fun `a setting the decoder refuses is not stored`() = runTest {
        controller.start(single = true, illumination = true)
        decoder.refuse = Triple(Sym.AZTEC, DecoderSettings.ENABLE, 0)
        assertEquals("nak", assertThrows<ScannerException> { controller.write(mapOf(Key(Sym.AZTEC, DecoderSettings.ENABLE) to 0)) }.code)
        assertEquals(1, controller.values()[Key(Sym.AZTEC, DecoderSettings.ENABLE)])
    }

    @Test fun `close ends the session and frees the decoder`() = runTest {
        controller.start(single = false, illumination = true)
        controller.close()
        assertTrue(decoder.closed)
        assertEquals(State.IDLE, controller.state)
        assertFalse(controller.decoderVersion != null)
    }

    @Test fun `the camera lock makes another camera scanner busy until the session ends`() = runTest {
        assertEquals(null, lock.claim("other.scanner"))
        val failure = assertThrows<ScannerException> { controller.start(single = true, illumination = true) }
        assertEquals("busy", failure.code)
        assertTrue(failure.message!!.contains("other.scanner"))
        assertEquals(State.IDLE, controller.state)
        assertEquals(0, frames.starts)
        lock.release("other.scanner")

        controller.start(single = false, illumination = true)
        assertEquals("test.scanner", lock.claim("other.scanner"))
        controller.stop()
        assertEquals(null, lock.holder)
        frames.failures += "camera_in_use"
        assertThrows<ScannerException> { controller.start(single = true, illumination = true) }
        assertEquals(null, lock.holder) // a failed start gives the camera back
    }
}
