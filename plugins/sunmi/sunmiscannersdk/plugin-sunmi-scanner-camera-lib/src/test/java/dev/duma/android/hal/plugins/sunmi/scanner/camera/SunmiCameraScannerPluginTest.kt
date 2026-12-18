package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.common.camerascanner.CameraScannerPlugin
import dev.duma.android.hal.plugins.common.camerascanner.PreviewCamera
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder.Decoded
import dev.duma.android.hal.contract.PermissionState
import io.mockk.coEvery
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
    private val ui = FakeScanUi()

    private val plugin = SunmiCameraScannerPlugin(
        context,
        newBeeper = { beeper },
        newDecoder = { decoder },
        newFrameSource = { frames },
        ui = ui,
    )

    @Before fun setUp() {
        ShadowBuild.setBrand("SUNMI")
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        plugin.setEventCallback(object : HalPluginEventCallback {
            override fun onEvent(eventName: String, jsonData: String) { events += eventName to jsonData }
            override fun onError(deviceType: String, code: Int, message: String) {}
        })
    }

    private fun initialize(illumination: Boolean = true, beep: Boolean = true, preview: Boolean = false, permission: PermissionState = PermissionState.Unknown) {
        plugin.initialize(mockk<PluginContext>(relaxed = true).also {
            every { it.applicationContext } returns context
            coEvery { it.ensureRuntimePermission(android.Manifest.permission.CAMERA) } returns permission
            every { it.getBooleanSetting("illumination", any()) } returns illumination
            every { it.getBooleanSetting("deviceBeep", true) } returns beep
            every { it.getBooleanSetting("preview", true) } returns preview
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

    @Test fun `a camera Android refuses in the background is opened again after gaining camera access, which is kept`() {
        initialize()
        frames.failures += "camera_disabled"
        assertTrue(run("barcodeScanner.trigger") is CommandResult.Success)
        assertEquals(1, ui.acquired)
        assertEquals(2, frames.starts)
        assertEquals("true", body(run("sunmi.scanner.camera.getStatus"))["cameraService"].toString())
        decoder.queue += listOf(Decoded(Sym.QRCODE, "x".toByteArray()))
        frames.frame()
        assertEquals(listOf("STARTING", "SCANNING", "IDLE"), states()) // the refused first try is not reported
        // Access is kept for the next session; it is given back when the plugin is disposed.
        run("barcodeScanner.trigger")
        assertEquals(1, ui.acquired)
        plugin.dispose()
        assertEquals(1, ui.released)
    }

    @Test fun `the preview opens once the camera runs, shows its frames and codes, and a touch stops reading`() {
        initialize(preview = true)
        run("sunmi.scanner.camera.startContinuous")
        assertEquals(listOf(PreviewCamera(1280, 720, 0, front = true)), ui.previews)
        decoder.queue += listOf(Decoded(Sym.QRCODE, "HAL".toByteArray()))
        frames.frame()
        assertEquals(1, ui.frames)
        assertEquals(listOf("HAL"), ui.codes)
        assertEquals("true", body(run("sunmi.scanner.camera.getStatus"))["previewShown"].toString())
        ui.tap!!.invoke()
        assertEquals("IDLE", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
        assertEquals("false", body(run("sunmi.scanner.camera.getStatus"))["previewShown"].toString())
    }

    @Test fun `without the overlay permission reading goes on with no preview`() {
        initialize()
        ui.overlayAllowed = false
        run("sunmi.scanner.camera.setPreview", """{"enabled":true}""")
        assertEquals("true", body(run("sunmi.scanner.camera.isPreview"))["enabled"].toString())
        assertTrue(run("sunmi.scanner.camera.startContinuous") is CommandResult.Success)
        val status = body(run("sunmi.scanner.camera.getStatus"))
        assertEquals("SCANNING", status["state"]!!.jsonPrimitive.content)
        assertEquals("false", status["previewAllowed"].toString())
        assertEquals("false", status["previewShown"].toString())
    }

    @Test fun `a missing grant in a shared app directs the operator to HAL without a local prompt`() {
        initialize(permission = PermissionState.Missing)
        frames.failures += "permission_denied"
        val failure = run("barcodeScanner.trigger") as CommandResult.Failure
        assertEquals("permission_denied", failure.code)
        assertTrue(failure.message.contains("Device and permissions"))
        assertEquals(0, ui.acquired)
    }

    @Test fun `denied by coordinator does not open a second permission window`() {
        initialize(permission = PermissionState.Denied)
        frames.failures += "permission_denied"
        assertEquals("permission_denied", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(0, ui.acquired)
        assertEquals(1, frames.starts)
    }

    @Test fun `camera access that cannot be gained fails the trigger with the camera's code`() {
        initialize()
        ui.accessWorks = false
        frames.failures += "permission_denied"
        assertEquals("permission_denied", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(1, frames.starts)
        assertEquals("IDLE", body(run("sunmi.scanner.camera.getStatus"))["state"]!!.jsonPrimitive.content)
        assertEquals(listOf("STARTING", "IDLE"), states())
    }

    @Test fun `without the overlay permission a failed camera access says the permission is needed`() {
        initialize()
        ui.accessWorks = false
        ui.overlayAllowed = false
        frames.failures += "camera_disabled"
        val failure = run("barcodeScanner.trigger") as CommandResult.Failure
        assertEquals("camera_disabled", failure.code)
        assertTrue(failure.message.contains("display-over-other-apps"))
    }

    @Test fun `other camera failures are not retried`() {
        initialize()
        frames.failures += "camera_in_use"
        assertEquals("camera_in_use", (run("barcodeScanner.trigger") as CommandResult.Failure).code)
        assertEquals(0, ui.acquired)
    }

    @Test fun `status and device info have the keys of the descriptor's examples`() {
        initialize()
        assertEquals(
            Json.parseToJsonElement(CameraScannerPlugin.EXAMPLE_STATUS).jsonObject.keys,
            body(run("sunmi.scanner.camera.getStatus")).keys,
        )
        run("barcodeScanner.trigger")
        val info = body(run("sunmi.scanner.camera.getDeviceInfo"))
        assertEquals(Json.parseToJsonElement(plugin.exampleDevice).jsonObject.keys, info.keys)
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
        assertEquals(Json.parseToJsonElement(CameraScannerPlugin.EXAMPLE_DUPLICATE_FILTER), body(run("sunmi.scanner.camera.getDuplicateFilter")))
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
