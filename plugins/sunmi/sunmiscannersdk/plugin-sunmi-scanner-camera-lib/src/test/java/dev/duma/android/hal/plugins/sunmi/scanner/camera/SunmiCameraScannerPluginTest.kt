package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.sunmi.scanner.camera.CameraScanSettings.Sym
import dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder.BarcodeDecoder.Decoded
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SunmiCameraScannerPluginTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val decoder = FakeDecoder()
    private val frames = FakeFrameSource()
    private val beeper = mockk<Beeper>(relaxed = true)
    private val events = mutableListOf<Pair<String, String>>()
    private var windowShown = 0
    private var windowHidden = 0
    private var windowWorks = true
    private val previews = mutableListOf<CameraScanActivity.Preview?>()
    private val previewFrames = mutableListOf<Int>()
    private val previewCodes = mutableListOf<String>()
    private var previewTap: (() -> Unit)? = null

    private val plugin = SunmiCameraScannerPlugin(
        context,
        newBeeper = { beeper },
        newDecoder = { decoder },
        newFrameSource = { frames },
        showWindow = { _, preview -> windowShown++; previews += preview; windowWorks },
        hideWindow = { windowHidden++ },
        previewFrame = { _, width, _ -> previewFrames += width },
        previewCode = { previewCodes += it },
        setPreviewTap = { previewTap = it },
    )

    @Before fun setUp() {
        assumeTrue(BuildConfig.WITH_EXPERIMENTAL)
        ShadowBuild.setBrand("SUNMI")
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        plugin.setEventCallback(object : HalPluginEventCallback {
            override fun onEvent(eventName: String, jsonData: String) { events += eventName to jsonData }
            override fun onError(deviceType: String, code: Int, message: String) {}
        })
    }

    private fun initialize(illumination: Boolean = true, beep: Boolean = true, preview: Boolean = false) {
        plugin.initialize(mockk<PluginContext>(relaxed = true).also {
            every { it.applicationContext } returns context
            every { it.getBooleanSetting("illumination", any()) } returns illumination
            every { it.getBooleanSetting("deviceBeep", true) } returns beep
            every { it.getBooleanSetting("preview", false) } returns preview
        })
    }

    private fun run(method: String, params: String = "{}") = runBlocking { plugin.execute(method, params) }

    private fun states() = events.filter { it.first == "sunmi.scanner.camera.stateChanged" }
        .map { Json.parseToJsonElement(it.second).jsonObject["state"]!!.jsonPrimitive.content }

    private fun body(result: CommandResult) = Json.parseToJsonElement((result as CommandResult.Success).body!!).jsonObject

    @Test fun `trigger reads one code with the light on and reports it with its format and AIM id`() {
        initialize()
        assertEquals("""{"status":"scanning"}""", (run("barcodeScanner.trigger") as CommandResult.Success).body)
        assertEquals(true, frames.illumination)
        decoder.queue += listOf(Decoded(Sym.EAN13, "5901234123457".toByteArray()))
        frames.frame()
        val scans = events.filter { it.first == "barcodeScanner.onScan" }.map { Json.parseToJsonElement(it.second).jsonObject }
        assertEquals(1, scans.size)
        assertEquals("5901234123457", scans[0]["data"]!!.jsonPrimitive.content)
        assertEquals("EAN13", scans[0]["format"]!!.jsonPrimitive.content)
        assertEquals("]E0", scans[0]["aimId"]!!.jsonPrimitive.content)
        assertEquals("NTkwMTIzNDEyMzQ1Nw==", scans[0]["rawData"]!!.jsonPrimitive.content)
        assertEquals(1, events.count { it.first == "sunmi.scanner.camera.barcode" })
        assertEquals(
            listOf("STARTING", "SCANNING", "IDLE"),
            events.filter { it.first == "sunmi.scanner.camera.stateChanged" }.map { Json.parseToJsonElement(it.second).jsonObject["state"]!!.jsonPrimitive.content },
        )
        verify(exactly = 1) { beeper.beep() }
        assertEquals("IDLE", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
    }

    @Test fun `the light follows the setting and setIllumination`() {
        initialize(illumination = false)
        run("sunmi.scanner.camera.startContinuous")
        assertEquals(false, frames.illumination)
        run("sunmi.scanner.camera.stop")
        run("sunmi.scanner.camera.setIllumination", """{"enabled":true}""")
        assertEquals("true", body(run("sunmi.scanner.camera.isIllumination"))["enabled"].toString())
        run("sunmi.scanner.camera.startContinuous")
        assertEquals(true, frames.illumination)
    }

    @Test fun `continuous reading reports each code and stop turns the camera off`() {
        initialize(beep = false)
        run("sunmi.scanner.camera.startContinuous")
        decoder.queue += listOf(Decoded(Sym.QRCODE, "HAL-QR-TEST-123".toByteArray()))
        frames.frame()
        decoder.queue += listOf(Decoded(Sym.CODE128, "123".toByteArray()))
        frames.frame()
        assertEquals("SCANNING", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
        assertEquals(2, events.count { it.first == "barcodeScanner.onScan" })
        assertEquals("busy", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        run("barcodeScanner.stop")
        assertEquals(1, frames.stops)
        verify(exactly = 0) { beeper.beep() }
    }

    @Test fun `a camera Android refuses in the background is opened again with the camera window, closed after the session`() {
        initialize()
        frames.failures += "camera_disabled"
        assertTrue(run("barcodeScanner.trigger") is CommandResult.Success)
        assertEquals(1, windowShown)
        assertEquals(2, frames.starts)
        assertEquals("true", body(run("sunmi.scanner.camera.getStatus"))["cameraWindow"].toString())
        decoder.queue += listOf(Decoded(Sym.QRCODE, "x".toByteArray()))
        frames.frame()
        assertEquals(1, windowHidden)
        assertEquals("false", body(run("sunmi.scanner.camera.getStatus"))["cameraWindow"].toString())
        assertEquals(listOf("STARTING", "SCANNING", "IDLE"), states()) // the refused first try is not reported
    }

    @Test fun `the preview window opens before the camera, shows its frames and codes, and a touch stops reading`() {
        initialize(preview = true)
        run("sunmi.scanner.camera.startContinuous")
        assertEquals(listOf(CameraScanActivity.Preview(1280, 720, 0, front = true)), previews)
        assertEquals(1, frames.starts)
        decoder.queue += listOf(Decoded(Sym.QRCODE, "HAL".toByteArray()))
        frames.frame()
        assertEquals(1, previewFrames.size)
        assertEquals(listOf("HAL"), previewCodes)
        assertEquals("true", body(run("sunmi.scanner.camera.getStatus"))["cameraWindow"].toString())
        previewTap!!.invoke()
        assertEquals("IDLE", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
        assertEquals(1, windowHidden)
    }

    @Test fun `setPreview turns the preview on for the next scan, and a camera refused under it is not retried`() {
        initialize()
        run("sunmi.scanner.camera.setPreview", """{"enabled":true}""")
        assertEquals("true", body(run("sunmi.scanner.camera.isPreview"))["enabled"].toString())
        frames.failures += "camera_disabled"
        assertEquals("camera_disabled", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(1, windowShown)
        assertEquals(1, windowHidden)
    }

    @Test fun `a window that cannot be shown fails the trigger with the camera's code`() {
        initialize()
        windowWorks = false
        frames.failures += "permission_denied"
        assertEquals("permission_denied", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(1, frames.starts)
        assertEquals("IDLE", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
        assertEquals(listOf("STARTING", "IDLE"), states())
    }

    @Test fun `other camera failures are not retried`() {
        initialize()
        frames.failures += "camera_in_use"
        assertEquals("camera_in_use", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(0, windowShown)
    }

    @Test fun `status and device info have the keys of the descriptor's examples`() {
        initialize()
        assertEquals(
            Json.parseToJsonElement(SunmiCameraScannerPlugin.EXAMPLE_STATUS).jsonObject.keys,
            body(run("sunmi.scanner.camera.getStatus")).keys,
        )
        run("barcodeScanner.trigger")
        val info = body(run("sunmi.scanner.camera.getDeviceInfo"))
        assertEquals(Json.parseToJsonElement(SunmiCameraScannerPlugin.EXAMPLE_DEVICE).jsonObject.keys, info.keys)
        assertEquals("V1.5.8", info["decoderVersion"]!!.jsonPrimitive.content)
        assertEquals("front", info["facing"]!!.jsonPrimitive.content)
    }

    @Test fun `symbology settings read back what was written`() {
        initialize()
        run("sunmi.scanner.camera.setSymbologies", """{"ITF":true,"QR_CODE":false}""")
        val symbologies = body(run("sunmi.scanner.camera.getSymbologies"))
        assertEquals("true", symbologies["ITF"].toString())
        assertEquals("false", symbologies["QR_CODE"].toString())
        run("sunmi.scanner.camera.setSymbologyOptions", """{"EAN13":{"isbn":"isbn13"},"AZTEC":{"inverse":"normal"}}""")
        val options = body(run("sunmi.scanner.camera.getSymbologyOptions"))
        assertEquals("\"isbn13\"", options["EAN13"]!!.jsonObject["isbn"].toString())
        assertEquals("\"normal\"", options["AZTEC"]!!.jsonObject["inverse"].toString())
        assertEquals("bad_request", (run("sunmi.scanner.camera.setSymbologyOptions", """{"EAN13":{"isbn":true}}""") as CommandResult.Failure).code)
    }

    @Test fun `the duplicate filter reads back what was written and refuses anything else`() {
        initialize()
        assertEquals(Json.parseToJsonElement(SunmiCameraScannerPlugin.EXAMPLE_DUPLICATE_FILTER), body(run("sunmi.scanner.camera.getDuplicateFilter")))
        run("sunmi.scanner.camera.setDuplicateFilter", """{"timeoutMs":2500}""")
        run("sunmi.scanner.camera.setDuplicateFilter", """{"mode":"session"}""")
        assertEquals(
            Json.parseToJsonElement("""{"mode":"session","timeoutMs":2500}"""),
            body(run("sunmi.scanner.camera.getDuplicateFilter")),
        )
        for (bad in listOf("""{"mode":"SESSION"}""", """{"mode":"once"}""", """{"timeoutMs":-1}""", """{"timeoutMs":3600001}""", """{"delay":1}""")) {
            assertEquals(bad, "bad_request", (run("sunmi.scanner.camera.setDuplicateFilter", bad) as CommandResult.Failure).code)
        }
    }

    @Test fun `the scan light is on by default only where the camera is the scanner`() {
        for (model in listOf("D3 MINI", "T2mini", "T2mini_s", "D2mini", "d2_mini")) assertTrue(model, SunmiCameraScannerPlugin.lightByDefault(model))
        for (model in listOf("L3", "FLEX 3", "V2s", "D3 PRO", "T2", null)) assertFalse("$model", SunmiCameraScannerPlugin.lightByDefault(model))
        ShadowBuild.setModel("D3 MINI")
        assertEquals(true, plugin.getSettings().single { it.key == "illumination" }.default)
        ShadowBuild.setModel("L3")
        assertEquals(false, plugin.getSettings().single { it.key == "illumination" }.default)
    }

    @Test fun `only a Sunmi device with a camera is supported`() {
        initialize()
        assertTrue(plugin.isSupported())
        ShadowBuild.setBrand("google")
        assertFalse(plugin.isSupported())
        assertEquals("unavailable", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
    }
}
