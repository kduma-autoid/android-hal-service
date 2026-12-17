package dev.duma.android.hal.contract

import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Build metadata and contract version crossing AIDL, from bundles of different ages. */
class PluginMetadataAidlTest {

    @BeforeEach
    fun mockLog() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
    }

    @AfterEach
    fun unmockLog() = unmockkStatic(Log::class)

    @Test
    fun `adapter reads what the bundle reports`() {
        val meta = PluginMetadata("p", 1, PluginBuildInfo(20, "0.0.17", "plugin-x"))
        val binder = mockk<IHardwarePlugin> {
            every { metadataJson } returns meta.toJson()
            every { contractVersion } returns PluginContract.CONTRACT_VERSION
        }
        val adapter = AidlPluginAdapter(binder)
        assertEquals(meta.build, adapter.buildInfo)
        assertEquals(PluginContract.CONTRACT_VERSION, adapter.contractVersion)
    }

    @Test
    fun `a v3 bundle has no permission endpoint and never sees the new transaction`() {
        val binder = mockk<IHardwarePlugin> { every { contractVersion } returns 3 }
        val adapter = AidlPluginAdapter(binder)
        assertEquals(emptyList(), adapter.getPermissionRequirements())
        assertNull(adapter.preparePermission("android.permission.CAMERA", "attempt"))
        assertEquals(false, adapter.requestUsbPermission("usb", "attempt"))
        io.mockk.verify(exactly = 0) { binder.permissionController }
    }

    @Test
    fun `old bundle that returns nothing has no build info and contract version 0`() {
        val binder = mockk<IHardwarePlugin> {
            every { metadataJson } returns null
            every { contractVersion } returns 0
        }
        val adapter = AidlPluginAdapter(binder)
        assertNull(adapter.buildInfo)
        assertEquals(0, adapter.contractVersion)
    }

    @Test
    fun `old bundle that throws never fails the host`() {
        val binder = mockk<IHardwarePlugin> {
            every { metadataJson } throws IllegalStateException("unknown transaction")
            every { contractVersion } throws IllegalStateException("unknown transaction")
        }
        val adapter = AidlPluginAdapter(binder)
        assertNull(adapter.buildInfo)
        assertEquals(0, adapter.contractVersion)
    }

    @Test
    fun `garbage metadata is no build info`() {
        val binder = mockk<IHardwarePlugin> { every { metadataJson } returns "{" }
        assertNull(AidlPluginAdapter(binder).buildInfo)
    }

    @Test
    fun `answers are cached`() {
        var calls = 0
        val binder = mockk<IHardwarePlugin> {
            every { metadataJson } answers { calls++; PluginMetadata("p", 1, PluginBuildInfo(1)).toJson() }
            every { contractVersion } returns 2
        }
        val adapter = AidlPluginAdapter(binder)
        adapter.buildInfo
        adapter.buildInfo
        assertEquals(1, calls)
    }
}
