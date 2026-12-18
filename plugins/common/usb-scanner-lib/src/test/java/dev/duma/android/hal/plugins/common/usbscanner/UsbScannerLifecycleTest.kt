package dev.duma.android.hal.plugins.common.usbscanner

import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.contract.UsbPermissionGate
import io.mockk.every
import io.mockk.verify
import io.mockk.mockk
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsbScannerLifecycleTest {
    private class Open(override val device: UsbDevice) : UsbScannerLifecycle.Connection

    /** Records what the lifecycle asks of it; [connectWith] decides each connect. */
    private class FakeConnector : UsbScannerLifecycle.Connector<Open> {
        val connects = Collections.synchronizedList(mutableListOf<String>())
        val releases = Collections.synchronizedList(mutableListOf<String>())
        val detaches = Collections.synchronizedList(mutableListOf<String>())
        @Volatile var connectWith: suspend (UsbDevice) -> Open = { Open(it) }
        @Volatile var closingCalls = 0
        @Volatile var closedCalls = 0

        override suspend fun connect(device: UsbDevice): Open {
            connects += device.deviceName
            return connectWith(device)
        }

        override suspend fun disconnect(connection: Open, reason: UsbScannerLifecycle.Release) {
            releases += "${connection.device.deviceName}:$reason"
        }

        override fun detached(connection: Open) { detaches += connection.device.deviceName }
        val detachedWhileConnecting = CompletableDeferred<UsbDevice>()
        override fun detachedWhileConnecting(device: UsbDevice) { detachedWhileConnecting.complete(device) }
        override suspend fun closing() { closingCalls++ }
        override fun closed() { closedCalls++ }
    }

    private class Recorder : UsbScannerLifecycle.Listener {
        val links = Collections.synchronizedList(mutableListOf<UsbScannerLifecycle.Link>())
        val errors = Collections.synchronizedList(mutableListOf<String>())
        override fun onLink(link: UsbScannerLifecycle.Link) { links += link }
        override fun onError(code: String, message: String) { errors += code }
    }

    private val usb = mockk<UsbManager>(relaxed = true)
    private val devices = HashMap<String, UsbDevice>()
    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = if (name == Context.USB_SERVICE) usb else super.getSystemService(name)
    }
    private val connector = FakeConnector()
    private val recorder = Recorder()
    private val opened = mutableListOf<UsbScannerLifecycle<Open>>()

    init {
        every { usb.deviceList } answers { HashMap(devices) }
        every { usb.hasPermission(any<UsbDevice>()) } returns true
    }

    @After
    fun tearDown() = opened.forEach { it.close() }

    private fun lifecycle(name: String = "TEST", retry: Boolean = true) =
        UsbScannerLifecycle(context, name, { it.vendorId == VID }, connector, recorder, retryFailedConnect = retry).also { opened += it }

    private fun device(id: Int): UsbDevice = mockk<UsbDevice>().also {
        every { it.vendorId } returns VID
        every { it.productId } returns 1
        every { it.deviceId } returns id
        every { it.deviceName } returns "/dev/bus/usb/001/00$id"
    }

    private fun attach(device: UsbDevice) {
        devices[device.deviceName] = device
        context.sendBroadcast(Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED).putExtra(UsbManager.EXTRA_DEVICE, device))
    }

    private fun detach(device: UsbDevice) {
        devices.remove(device.deviceName)
        context.sendBroadcast(Intent(UsbManager.ACTION_USB_DEVICE_DETACHED).putExtra(UsbManager.EXTRA_DEVICE, device))
    }

    private fun until(what: String, timeoutMs: Long = 3_000, check: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (check()) return
            Thread.sleep(10)
        }
        assertTrue(check(), "Timed out waiting for $what")
    }

    @Test
    fun `legacy owner prompts once and a replacement ignores the old session even on the same path`() {
        val scanner = device(1)
        val key = scanner.deviceName
        val owner = mockk<PluginContext>(relaxed = true)
        val requests = mutableListOf<PendingIntent>()
        every { usb.hasPermission(scanner) } returns false
        every { owner.reportUsbPermission(any(), any(), any()) } returns false
        every { usb.requestPermission(scanner, capture(requests)) } returns Unit
        var opened = 0
        fun gate() = UsbPermissionGate(context, owner, "USB_PERMISSION", { scanner }) { opened++ }
        val old = gate()
        assertFalse(old.observe(scanner))
        assertFalse(old.observe(scanner))
        assertEquals(1, requests.size)
        old.close()
        val replacement = gate()
        assertFalse(replacement.observe(scanner))
        assertEquals(2, requests.size)
        val reply = Intent(shadowOf(requests.first()).savedIntent)
            .putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, true)
        every { usb.hasPermission(scanner) } returns true
        old.onResult(scanner, reply)
        replacement.onResult(scanner, reply)
        assertEquals(0, opened)
        replacement.refresh(key)
        assertEquals(1, opened)
        replacement.close()
    }

    @Test
    fun `local requests take turns after a timeout and recover a grant without a broadcast`() {
        val first = device(1)
        val second = device(2)
        val prompts = mutableListOf<UsbDevice>()
        val replies = mutableListOf<PendingIntent>()
        every { usb.hasPermission(any<UsbDevice>()) } returns false
        every { usb.requestPermission(capture(prompts), capture(replies)) } returns Unit
        val main = shadowOf(Looper.getMainLooper())
        var opened = 0
        val a = UsbPermissionGate(context, null, "A", { first }) { opened++ }
        val b = UsbPermissionGate(context, null, "B", { second }) { opened++ }
        try {
            a.observe(first)
            b.observe(second)
            assertEquals(listOf(first), prompts)
            main.idleFor(60, TimeUnit.SECONDS)
            assertEquals(listOf(first, second), prompts)
            b.onResult(second, Intent(shadowOf(replies[1]).savedIntent))
            main.idle()
            assertEquals(listOf(first, second, first), prompts)
            // Stale refusal must not end the new request for A.
            a.onResult(first, Intent(shadowOf(replies.first()).savedIntent))
            every { usb.hasPermission(first) } returns true
            main.idleFor(2, TimeUnit.SECONDS)
            assertEquals(1, opened)
            main.idleFor(120, TimeUnit.SECONDS)
            assertEquals(3, prompts.size)
            assertEquals(1, opened)
        } finally {
            a.close()
            b.close()
        }
    }

    @Test
    fun `a late local refusal cancels a retry still waiting behind another device`() {
        val first = device(1)
        val second = device(2)
        val prompts = mutableListOf<PendingIntent>()
        every { usb.hasPermission(any<UsbDevice>()) } returns false
        every { usb.requestPermission(any<UsbDevice>(), capture(prompts)) } returns Unit
        val main = shadowOf(Looper.getMainLooper())
        val a = UsbPermissionGate(context, null, "A", { first }) {}
        val b = UsbPermissionGate(context, null, "B", { second }) {}
        try {
            a.observe(first)
            b.observe(second)
            main.idleFor(60, TimeUnit.SECONDS)
            assertEquals(2, prompts.size)
            a.onResult(first, Intent(shadowOf(prompts.first()).savedIntent))
            b.reset(second)
            main.idleFor(120, TimeUnit.SECONDS)
            assertEquals(2, prompts.size)
        } finally {
            a.close()
            b.close()
        }
    }

    @Test
    fun `an embedded reader resumes locally and a new host adopts its existing prompt`() {
        val scanner = device(1)
        val owner = mockk<PluginContext>(relaxed = true)
        val key = scanner.deviceName
        var managed = true
        every { owner.reportUsbPermission(any(), any(), any()) } answers { managed }
        every { usb.hasPermission(scanner) } returns false
        val prompts = mutableListOf<PendingIntent>()
        every { usb.requestPermission(scanner, capture(prompts)) } returns Unit
        val gate = UsbPermissionGate(context, owner, "USB", { scanner }) {}
        try {
            gate.observe(scanner)
            assertTrue(prompts.isEmpty())
            managed = false
            gate.hostChanged(false)
            assertEquals(1, prompts.size)
            managed = true
            gate.hostChanged(true)
            assertTrue(gate.request(scanner.deviceName, "new"))
            shadowOf(Looper.getMainLooper()).idleFor(62, TimeUnit.SECONDS)
            assertEquals(1, prompts.size)
            gate.onResult(scanner, Intent(shadowOf(prompts.single()).savedIntent))
            verify { owner.reportUsbPermission(key, PermissionState.Denied, "new") }
            managed = false
            gate.hostChanged(false)
            shadowOf(Looper.getMainLooper()).idleFor(62, TimeUnit.SECONDS)
            assertEquals(1, prompts.size)
        } finally {
            gate.close()
        }
    }

    @Test
    fun `a failed permission launch leaves waiting and an explicit retry can start`() {
        val scanner = device(1)
        val key = scanner.deviceName
        devices[key] = scanner
        val owner = mockk<PluginContext>(relaxed = true)
        every { owner.reportUsbPermission(any(), any(), any()) } returns true
        every { usb.hasPermission(scanner) } returns false
        every { usb.requestPermission(scanner, any()) } throws SecurityException()
        val lifecycle = lifecycle()
        lifecycle.open(owner)
        verify { owner.reportUsbPermission(key, PermissionState.Missing, "") }
        assertFalse(lifecycle.requestUsbPermission(scanner.deviceName, "first"))
        assertEquals(UsbScannerLifecycle.Link.ERROR, lifecycle.link)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("permission_request_failed"), recorder.errors)
        verify { owner.setPluginAvailability(false, UnavailableReason.DriverError, null) }
        every { usb.requestPermission(scanner, any()) } returns Unit
        assertTrue(lifecycle.requestUsbPermission(scanner.deviceName, "retry"))
        assertEquals(UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION, lifecycle.link)
    }

    @Test
    fun `managed requests wait for a turn and ignore stale replies across retry and detach`() {
        val scanner = device(1)
        val key = scanner.deviceName
        devices[key] = scanner
        val owner = mockk<PluginContext>(relaxed = true)
        val requests = mutableListOf<PendingIntent>()
        every { usb.hasPermission(scanner) } returns false
        every { owner.reportUsbPermission(any(), any(), any()) } returns true
        every { usb.requestPermission(scanner, capture(requests)) } returns Unit
        val lifecycle = lifecycle()
        lifecycle.open(owner)
        until("queued") { lifecycle.link == UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION }
        verify(timeout = 3000) { owner.reportUsbPermission(key, PermissionState.Missing, "") }
        assertTrue(requests.isEmpty())
        assertFalse(lifecycle.requestUsbPermission("wrong device", "first"))
        assertTrue(lifecycle.requestUsbPermission(key, "first"))
        assertTrue(lifecycle.requestUsbPermission(key, "retry"))
        assertEquals(2, requests.size)
        fun deny(index: Int, device: UsbDevice = scanner) {
            context.sendBroadcast(
                Intent(shadowOf(requests[index]).savedIntent)
                    .putExtra(UsbManager.EXTRA_DEVICE, device)
                    .putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false),
            )
            shadowOf(Looper.getMainLooper()).idle()
        }
        deny(0)
        deny(1, device(2))
        verify(exactly = 0) { owner.reportUsbPermission(any(), PermissionState.Denied, any()) }
        deny(1)
        verify { owner.reportUsbPermission(key, PermissionState.Denied, "retry") }
        verify { owner.setPluginAvailability(false, UnavailableReason.UsbPermissionDenied, null) }
        assertTrue(lifecycle.requestUsbPermission(key, "manual"))
        assertEquals(UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION, lifecycle.link)
        detach(scanner)
        until("detached") { lifecycle.link == UsbScannerLifecycle.Link.DISCONNECTED }
        deny(2)
        verify(exactly = 1) { owner.reportUsbPermission(any(), PermissionState.Denied, any()) }
        verify { owner.reportUsbPermission(key, PermissionState.NotApplicable, "") }
        assertFalse(lifecycle.requestUsbPermission(key, "gone"))
    }

    @Test
    fun `refresh recovers a lost grant broadcast and reconnects once`() {
        val scanner = device(1)
        val key = scanner.deviceName
        devices[key] = scanner
        val owner = mockk<PluginContext>(relaxed = true)
        every { usb.hasPermission(scanner) } returns false
        every { owner.reportUsbPermission(any(), any(), any()) } returns true
        val lifecycle = lifecycle()
        lifecycle.open(owner)
        until("waiting") { lifecycle.link == UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION }
        assertTrue(lifecycle.requestUsbPermission(key, "turn"))
        lifecycle.refreshUsbPermission(key)
        assertTrue(connector.connects.isEmpty())
        every { usb.hasPermission(scanner) } returns true
        lifecycle.refreshUsbPermission(key)
        lifecycle.refreshUsbPermission(key)
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        assertEquals(listOf(key), connector.connects)
        verify(exactly = 1) { owner.reportUsbPermission(key, PermissionState.Granted, "turn") }
        assertTrue(lifecycle.requestUsbPermission(key, "already granted"))
        verify { owner.reportUsbPermission(key, PermissionState.Granted, "already granted") }
        verify(exactly = 1) { usb.requestPermission(scanner, any()) }
        lifecycle.close()
        verify { owner.reportUsbPermission(key, PermissionState.NotApplicable, "") }
    }

    @Test
    fun `a scanner is connected, lost on detach without I-O and connected again on attach`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }

        detach(scanner)
        until("detached") { connector.releases == listOf("${scanner.deviceName}:DETACHED") }
        assertEquals(listOf(scanner.deviceName), connector.detaches)
        assertEquals(UsbScannerLifecycle.Link.DISCONNECTED, lifecycle.link)

        attach(scanner)
        until("reconnected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        assertEquals(2, connector.connects.size)
    }

    @Test
    fun `a second scanner is an error, also when one is open, and the open one is handed back`() {
        val first = device(1)
        devices[first.deviceName] = first
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }

        attach(device(2))
        until("ambiguous") { recorder.errors.contains("ambiguous_device") }
        assertEquals(UsbScannerLifecycle.Link.ERROR, lifecycle.link)
        assertEquals(listOf("${first.deviceName}:CLOSE"), connector.releases)
        assertEquals(null, lifecycle.connection)
    }

    @Test
    fun `a failed connect is retried only if asked, and a reported failure is not reported again`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        connector.connectWith = { throw ReportedFailure(ScannerException("unexpected_model", "no")) }
        val lifecycle = lifecycle(retry = false)
        lifecycle.open()
        until("error") { recorder.links.contains(UsbScannerLifecycle.Link.ERROR) }
        Thread.sleep(1_300)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, connector.connects.size)
        assertEquals(emptyList(), recorder.errors)
    }

    @Test
    fun `a failed connect is retried with a back-off`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        var failures = 1
        connector.connectWith = { if (failures-- > 0) throw ScannerException("usb_claim_failed", "busy") else Open(it) }
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected after a retry") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        assertEquals(listOf("usb_claim_failed"), recorder.errors)
        assertEquals(2, connector.connects.size)
    }

    @Test
    fun `a scanner switching its USB identity stays CONNECTING until it comes back`() {
        val keyboard = device(1)
        val data = device(2)
        devices[keyboard.deviceName] = keyboard
        connector.connectWith = { if (it === keyboard) throw Reenumerating(5_000) else Open(it) }
        val lifecycle = lifecycle()
        lifecycle.open()
        until("switching") { connector.connects.size == 1 }

        detach(keyboard)
        until("detach handled") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTING }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        attach(data)
        until("connected under the new identity") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        assertFalse(recorder.links.contains(UsbScannerLifecycle.Link.DISCONNECTED))
    }

    @Test
    fun `a detach while connecting fails that connect at once and quietly`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        connector.connectWith = { device ->
            connector.detachedWhileConnecting.await()
            throw ReportedFailure(ScannerException("device_disconnected", "gone ${device.deviceName}"))
        }
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connecting") { connector.connects.size == 1 }
        detach(scanner)
        until("told") { connector.detachedWhileConnecting.isCompleted }
        until("disconnected") { lifecycle.link == UsbScannerLifecycle.Link.DISCONNECTED }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(UsbScannerLifecycle.Link.DISCONNECTED, lifecycle.link)
        assertFalse(recorder.links.contains(UsbScannerLifecycle.Link.ERROR))
        assertEquals(emptyList(), recorder.errors)
    }

    @Test
    fun `a late replug wait for a scanner already gone does not cut short the next connect`() {
        val old = device(1)
        val scanner = device(2)
        devices[scanner.deviceName] = scanner
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        lifecycle.awaitReplug(old)
        assertEquals(scanner, lifecycle.connection?.device)
        assertEquals(emptyList(), connector.releases)
    }

    @Test
    fun `after a failure nothing connects until the scanner is replugged`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }

        lifecycle.awaitReplug(scanner)
        assertEquals(null, lifecycle.connection)
        attach(device(1)) // an attach of the same scanner without a detach first does not count
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, connector.connects.size)

        detach(scanner)
        until("disconnected") { lifecycle.link == UsbScannerLifecycle.Link.DISCONNECTED }
        attach(scanner)
        until("reconnected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        assertEquals(2, connector.connects.size)
    }

    @Test
    fun `close hands the open scanner back and tells the connector before and after`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        val lifecycle = lifecycle()
        lifecycle.open()
        until("connected") { lifecycle.link == UsbScannerLifecycle.Link.CONNECTED }
        lifecycle.close()
        until("closed") { connector.closedCalls == 1 }
        assertEquals(1, connector.closingCalls)
        assertEquals(listOf("${scanner.deviceName}:CLOSE"), connector.releases)
        assertEquals(UsbScannerLifecycle.Link.DISCONNECTED, recorder.links.last())
    }

    @Test
    fun `a lifecycle connects only after every earlier close of its name, even past one that never connected`() {
        val scanner = device(1)
        devices[scanner.deviceName] = scanner
        val slowClose = Job()
        UsbScannerLifecycle.lastClose["CHAIN"] = slowClose // an earlier owner still handing the scanner back
        try {
            val second = lifecycle("CHAIN")
            second.open()
            val startedAt = System.nanoTime()
            second.close()
            assertTrue((System.nanoTime() - startedAt) / 1_000_000 < 2_000, "close() must not block its caller")

            val third = lifecycle("CHAIN")
            third.open()
            Thread.sleep(500)
            assertEquals(emptyList(), connector.connects, "must wait for the first close")
            slowClose.complete()
            until("connected") { third.link == UsbScannerLifecycle.Link.CONNECTED }
        } finally {
            slowClose.complete()
            UsbScannerLifecycle.lastClose.remove("CHAIN")
        }
    }

    private companion object {
        const val VID = 0x1234
    }
}
