package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.Ss2222Driver
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SunmiSs2222DeviceBeepTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val beeper = mockk<Beeper>(relaxed = true)
    private val driver = mockk<Ss2222Driver>(relaxed = true).also {
        every { it.state } returns Ss2222Driver.State.IDLE
    }
    private lateinit var listener: Ss2222Driver.Listener
    private val plugin = SunmiSs2222ScannerPlugin(context, { beeper }) { _, l -> listener = l; driver }

    private fun initialize(deviceBeep: Boolean) = plugin.initialize(
        mockk<PluginContext>(relaxed = true).also {
            every { it.applicationContext } returns context
            every { it.getBooleanSetting(any(), any()) } answers { secondArg() }
            every { it.getBooleanSetting("deviceBeep", any()) } returns deviceBeep
        },
    )

    private suspend fun execute(method: String, params: String) =
        assertTrue(plugin.execute("sunmi.scanner.ss2222.$method", params) is CommandResult.Success)

    private fun scan() = listener.onBarcode("CODE\r".encodeToByteArray())

    @Test
    fun beepsOncePerAcceptedCodeAndKeepsTheScannerSilent() {
        initialize(deviceBeep = true)
        scan()
        verify(exactly = 1) { beeper.beep() }
        verify { driver.muteGoodReadBeep = true }
    }

    @Test
    fun leavesTheBeepToTheScannerWhenTurnedOff() = runTest {
        initialize(deviceBeep = false)
        scan()
        execute("beep", """{"kind":"ok"}""")
        execute("setBeep", """{"enabled":false}""")
        verify(exactly = 0) { beeper.beep() }
        verify { driver.muteGoodReadBeep = false }
        coVerify { driver.beep(error = false) }
        coVerify { driver.writeParams(mapOf(0x38 to 0)) }
    }

    @Test
    fun setBeepSwitchesTheDeviceBeepNotTheScanners() = runTest {
        initialize(deviceBeep = true)
        execute("setBeep", """{"enabled":false}""")
        scan()
        verify(exactly = 0) { beeper.beep() }

        execute("beep", """{"kind":"ok"}""")
        verify(exactly = 1) { beeper.beep() }
        execute("setBeep", """{"enabled":true}""")
        scan()
        verify(exactly = 2) { beeper.beep() }
        coVerify(exactly = 0) { driver.writeParams(match { 0x38 in it }) }
        coVerify(exactly = 0) { driver.beep(any()) }
    }

    @Test
    fun errorSoundComesFromTheDevice() = runTest {
        initialize(deviceBeep = true)
        execute("beep", """{"kind":"error"}""")
        verify { beeper.errorBeep() }
        coVerify(exactly = 0) { driver.beep(any()) }
    }

    @Test
    fun statusTellsWhatBeeps() = runTest {
        for (deviceBeep in listOf(true, false)) {
            initialize(deviceBeep)
            val status = (plugin.execute("sunmi.scanner.ss2222.getStatus", "{}") as CommandResult.Success).body!!
            assertTrue(status, """"deviceBeep":$deviceBeep""" in status)
        }
    }

    @Test
    fun disposeReleasesTheSound() {
        initialize(deviceBeep = true)
        plugin.dispose()
        verify { beeper.release() }
    }
}
