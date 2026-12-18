package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.DriverException
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.Ss2222Driver
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.UsbMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SunmiSs2222PluginLifecycleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val listeners = mutableListOf<Ss2222Driver.Listener>()
    private val drivers = mutableListOf<Ss2222Driver>()
    private val events = mutableListOf<Pair<String, String>>()
    private val callback = object : HalPluginEventCallback {
        override fun onEvent(eventName: String, jsonData: String) { events += eventName to jsonData }
        override fun onError(deviceType: String, code: Int, message: String) = Unit
    }
    private val plugin = SunmiSs2222ScannerPlugin(context) { _, listener ->
        listeners += listener
        mockk<Ss2222Driver>(relaxed = true).also {
            every { it.state } returns Ss2222Driver.State.IDLE
            every { it.deviceInfo } returns null
            drivers += it
        }
    }

    private fun pluginContext() = mockk<PluginContext>(relaxed = true).also {
        every { it.applicationContext } returns context
    }

    @Test fun supportDependsOnUsbHostNotCurrentAttachment() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_USB_HOST, false)
        assertFalse(plugin.isSupported())
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_USB_HOST, true)
        assertTrue(plugin.isSupported())
        val owner = pluginContext()
        plugin.initialize(owner)
        verify { owner.setPluginAvailable(false) }
        listeners.single().onStateChanged(Ss2222Driver.State.IDLE)
        verify { owner.setPluginAvailable(true) }
    }

    @Test fun barcodePreservesRawBytesAndNeverGuessesFormat() {
        plugin.setEventCallback(callback)
        plugin.initialize(pluginContext())
        listeners.single().onBarcode("  QR\n\r".encodeToByteArray())
        assertEquals(listOf("sunmi.scanner.ss2222.barcode", "barcodeScanner.onScan"), events.map { it.first })
        val body = Json.parseToJsonElement(events.first().second).jsonObject
        assertEquals("  QR\n", body.getValue("data").jsonPrimitive.content)
        assertEquals("UNKNOWN", body.getValue("format").jsonPrimitive.content)
        assertEquals("ICBRUgo=", body.getValue("rawData").jsonPrimitive.content)
        assertEquals(events[0].second, events[1].second)
    }

    @Test fun dataModeNamesTheSymbologyAndKeepsTheIdOutOfTheCode() {
        plugin.setEventCallback(callback)
        plugin.initialize(pluginContext())
        every { drivers.single().usbMode } returns UsbMode.DATA
        listeners.single().onBarcode("]E05901234123457\r".encodeToByteArray())
        val body = Json.parseToJsonElement(events.first().second).jsonObject
        assertEquals("5901234123457", body.getValue("data").jsonPrimitive.content)
        assertEquals("EAN13", body.getValue("format").jsonPrimitive.content)
        assertEquals("]E0", body.getValue("aimId").jsonPrimitive.content)
        assertEquals("NTkwMTIzNDEyMzQ1Nw==", body.getValue("rawData").jsonPrimitive.content)
    }

    @Test fun onlyTheOneCrTheScannerAddsIsDropped() {
        plugin.setEventCallback(callback)
        plugin.initialize(pluginContext())
        val payload = byteArrayOf(0, 0x41, 0x0d, 0x0a, 0x0d, 0xff.toByte(), 0x0d)
        listeners.single().onBarcode(payload + 0x0d)
        val raw = Json.parseToJsonElement(events.first().second).jsonObject.getValue("rawData").jsonPrimitive.content
        assertArrayEquals(payload, android.util.Base64.decode(raw, android.util.Base64.DEFAULT))
    }

    @Test fun keyboardModeLeavesACodeThatLooksLikeAnIdAlone() {
        plugin.setEventCallback(callback)
        plugin.initialize(pluginContext())
        every { drivers.single().usbMode } returns UsbMode.KEYBOARD_HID
        listeners.single().onBarcode("]Q1text\r".encodeToByteArray())
        val body = Json.parseToJsonElement(events.first().second).jsonObject
        assertEquals("]Q1text", body.getValue("data").jsonPrimitive.content)
        assertEquals("UNKNOWN", body.getValue("format").jsonPrimitive.content)
    }

    @Test fun onlyTheInterfaceTriggerReportsAStatus() = runTest {
        plugin.initialize(pluginContext())
        fun body(result: CommandResult) = (result as CommandResult.Success).body
        assertEquals("{}", body(plugin.execute("sunmi.scanner.ss2222.trigger", "{}")))
        assertEquals("{}", body(plugin.execute("sunmi.scanner.ss2222.startContinuous", "{}")))
        assertEquals("""{"status":"scanning"}""", body(plugin.execute("barcodeScanner.trigger", "{}")))
    }

    @Test fun errorTypesTellAClientWhatToDo() = runTest {
        plugin.initialize(pluginContext())
        for ((code, type) in listOf(
            "closing" to CommandResult.ErrorType.UNAVAILABLE,
            "desynchronized" to CommandResult.ErrorType.UNAVAILABLE,
            "invalid_parameter" to CommandResult.ErrorType.BAD_REQUEST,
            "nak" to CommandResult.ErrorType.INTERNAL,
        )) {
            coEvery { drivers.single().stop() } throws DriverException(code, code)
            assertEquals(type, (plugin.execute("barcodeScanner.stop", "{}") as CommandResult.Failure).type)
        }
    }

    @Test fun disposedAndReplacedDriverCallbacksCannotChangeNewGeneration() {
        plugin.setEventCallback(callback)
        val oldOwner = pluginContext()
        plugin.initialize(oldOwner)
        val old = listeners.single()
        plugin.dispose()
        verify { drivers.first().close() }
        plugin.setEventCallback(callback)
        val currentOwner = pluginContext()
        plugin.initialize(currentOwner)
        old.onStateChanged(Ss2222Driver.State.IDLE)
        old.onBarcode("old".encodeToByteArray())
        old.onError("old", "old")
        assertTrue(events.isEmpty())
        verify(exactly = 0) { oldOwner.setPluginAvailable(true) }
        listeners.last().onStateChanged(Ss2222Driver.State.IDLE)
        verify { currentOwner.setPluginAvailable(true) }
        assertEquals("sunmi.scanner.ss2222.stateChanged", events.single().first)
        verify { drivers.last().open(currentOwner) }
    }

    @Test fun diagnosticsAndNamedWritesShareValidationBeforeUsb() = runTest {
        plugin.initialize(pluginContext())
        val calls = listOf(
            "setSymbologies" to """{"MICROPDF417":true}""",
            "setParams" to """{"parameters":[{"id":138,"value":12}]}""",
            "rawCommand" to """{"opcode":198,"data":"FF F3 03 01"}""",
            "rawCommand" to """{"opcode":198,"data":"FF 03 01","status":8}""",
            "rawCommand" to """{"opcode":200}""",
        )
        for ((method, params) in calls) {
            val result = plugin.execute("sunmi.scanner.ss2222.$method", params) as CommandResult.Failure
            assertEquals(if (!BuildConfig.WITH_EXPERIMENTAL && method != "setSymbologies") "unsupported_method" else "bad_request", result.code)
        }
        coVerify(exactly = 0) { drivers.single().writeParams(any()) }
    }

    @Test fun controlRepliesWaitForDriverAndExposeTimeoutAsTimeout() = runTest {
        plugin.initialize(pluginContext())
        coEvery { drivers.single().start(true) } throws DriverException("command_timeout", "No ACK")
        val result = plugin.execute("barcodeScanner.trigger", "{}") as CommandResult.Failure
        assertEquals(CommandResult.ErrorType.TIMEOUT, result.type)
        assertEquals("command_timeout", result.code)
    }
}
