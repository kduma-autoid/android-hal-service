package dev.duma.android.hal.contract

import android.content.Context
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** Plugin notices and setup codes crossing AIDL, including bundles and hosts of different ages. */
class NoticesAndSetupCodesAidlTest {
    private val codes = listOf(
        SetupCode("hidPos", "USB HID POS", "Lets HAL control the scanner.", "@INTERF5", readerInit = true, group = "Interface"),
        SetupCode("qr", "A QR code", content = "x", format = SetupCode.Format.QR_CODE),
    )
    private val notices = listOf(
        PluginNotice("keyboard", PluginNotice.Level.WARNING, "Keyboard mode", "Scan the HID POS code.", listOf("hidPos")),
    )

    @BeforeEach
    fun mockLog() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
    }

    @AfterEach
    fun unmockLog() = unmockkStatic(Log::class)

    @Test
    fun `adapter decodes the setup codes the bundle encodes`() {
        val json = Json.encodeToString(codes)
        val binder = mockk<IHardwarePlugin> { every { setupCodesJson } returns json }
        assertEquals(codes, AidlPluginAdapter(binder).getSetupCodes())
    }

    @Test
    fun `bundle without setup codes yields none`() {
        val silent = mockk<IHardwarePlugin> { every { setupCodesJson } returns null }
        assertEquals(emptyList(), AidlPluginAdapter(silent).getSetupCodes())
        val throwing = mockk<IHardwarePlugin> { every { setupCodesJson } throws IllegalStateException("old bundle") }
        assertEquals(emptyList(), AidlPluginAdapter(throwing).getSetupCodes())
        val newer = mockk<IHardwarePlugin> { every { setupCodesJson } returns """[{"id":"a","title":"A","content":"x","future":1}]""" }
        assertEquals(listOf(SetupCode("a", "A", content = "x")), AidlPluginAdapter(newer).getSetupCodes())
    }

    @Test
    fun `notices a bundle sets reach the host's context`() {
        val sent = slot<String>()
        val binder = mockk<IPluginContext>(relaxed = true) { every { setNoticesJson(capture(sent)) } returns Unit }
        RemotePluginContext(binder, mockk<Context>()).setNotices(notices)
        assertEquals(notices, Json.decodeFromString<List<PluginNotice>>(sent.captured))

        // What the host's IPluginContext stub does with it (the Binder stub itself needs a device).
        assertEquals(notices, AidlPluginAdapter.decodeList(sent.captured, PluginNotice.serializer(), "notice"))
        assertEquals(emptyList(), AidlPluginAdapter.decodeList("not json", PluginNotice.serializer(), "notice"))
    }

    @Test
    fun `a host too old for notices does not break the bundle`() {
        val binder = mockk<IPluginContext> { every { setNoticesJson(any()) } throws SecurityException("unknown transaction") }
        RemotePluginContext(binder, mockk<Context>()).setNotices(notices)
        verify { binder.setNoticesJson(any()) }
    }
}
