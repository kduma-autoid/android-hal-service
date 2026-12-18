package dev.duma.android.hal.contract

import android.Manifest
import android.app.PendingIntent
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import dev.duma.android.hal.contract.buildinfo.ok.OkPlugin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginPermissionsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val camera = Manifest.permission.CAMERA

    private open class Host : PluginContext {
        override val applicationContext: Context get() = RuntimeEnvironment.getApplication()
        override suspend fun execute(method: String, params: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun emitEvent(eventName: String, jsonData: String) {}
        override fun onEvent(pattern: String, callback: (String, String) -> Unit) {}
    }

    private class Driver : HalPlugin by OkPlugin() {
        lateinit var remote: PluginContext
        override fun initialize(pluginContext: PluginContext) { remote = pluginContext }
        override fun getPermissionRequirements() = listOf(PermissionRequirement(Manifest.permission.CAMERA))
        override fun requestUsbPermission(deviceKey: String, attempt: String) =
            remote.reportUsbPermission(deviceKey, PermissionState.Denied, attempt)
    }

    @Test
    fun inspectionDoesNotAuthorizeRequestsAndOldControllerExpires() {
        val driver = Driver()
        val wrapper = PluginServiceWrapper(driver, app)
        val adapter = AidlPluginAdapter(wrapper)
        assertEquals(driver.getPermissionRequirements(), adapter.getPermissionRequirements())
        assertFalse(adapter.requestUsbPermission("usb", "first"))
        var lastAttempt = ""
        var lastReason: UnavailableReason? = null
        val host = object : Host() {
            override fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String): Boolean {
                assertEquals("usb", deviceKey)
                assertEquals(PermissionState.Denied, state)
                lastAttempt = attempt
                return true
            }

            override fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String?) {
                lastReason = reason
            }
        }
        adapter.initialize(host)
        shadowOf(Looper.getMainLooper()).idle()
        val active = assertNotNull(wrapper.permissionController)
        assertTrue(adapter.requestUsbPermission("usb", "second"))
        assertEquals("second", lastAttempt)
        driver.remote.setPluginAvailability(false, UnavailableReason.UsbPermissionDenied)
        assertEquals(UnavailableReason.UsbPermissionDenied, lastReason)
        adapter.initialize(host)
        assertFalse(active.requestUsbPermission("usb", "stale"))
        assertEquals("second", lastAttempt)
        adapter.dispose()
        wrapper.dispose()
    }

    @Test
    fun standaloneChecksPermissionCallerOnEveryTransaction() {
        val wrapper = PluginServiceWrapper(Driver(), app)
        val endpoint = assertNotNull(wrapper.permissionController)
        val localOnly = PluginServiceWrapper(Driver())
        val callback = IPluginEventCallback.Default()
        try {
            ShadowBinder.setCallingUid(android.os.Process.myUid() + 1)
            for (service in listOf(wrapper, localOnly)) {
                assertFailsWith<SecurityException> { service.permissionController }
                assertFailsWith<SecurityException> { service.initialize(IPluginContext.Default()) }
                assertFailsWith<SecurityException> { service.execute("trigger", "{}") }
                assertFailsWith<SecurityException> { service.executePayload("trigger", null) }
                assertFailsWith<SecurityException> { service.onSettingChanged("key", true) }
                assertFailsWith<SecurityException> { service.registerEventCallback(callback) }
                assertFailsWith<SecurityException> { service.unregisterEventCallback(callback) }
                assertFailsWith<SecurityException> { service.releaseForHandover(100L) }
            }
            assertFailsWith<SecurityException> { endpoint.preparePermission(camera, "forged") }
            assertFailsWith<SecurityException> { endpoint.requestUsbPermission("usb", "forged") }
        } finally {
            ShadowBinder.reset()
            wrapper.dispose()
            localOnly.dispose()
        }
    }

    @Test
    fun onlyAnAbsentPermissionHostAllowsLegacyLocalPrompts() = runBlocking {
        val legacy = RemotePluginContext(IPluginContext.Default(), app)
        assertEquals(PermissionState.Unknown, legacy.ensureRuntimePermission(camera))
        var death: IBinder.DeathRecipient? = null
        val token = object : IBinder by Binder() {
            override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {
                assertNull(death)
                death = recipient
            }

            override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean {
                if (death !== recipient) return false
                death = null
                return true
            }
        }
        val host = object : IPermissionHost.Default() {
            override fun asBinder(): IBinder = token
            override fun ensureRuntimePermission(permission: String, callback: IPermissionResult) {
                when (permission) {
                    camera -> assertNotNull(death).binderDied()
                    "unknown" -> callback.complete("Unknown")
                    else -> callback.complete("FutureState")
                }
            }
        }
        val remote = RemotePluginContext(object : IPluginContext.Default() {
            override fun getPermissionHost(): IPermissionHost = host
        }, app)
        withTimeout(5000L) {
            for (permission in listOf("unknown", "future", camera)) {
                assertEquals(PermissionState.Restricted, remote.ensureRuntimePermission(permission))
                assertNull(death)
            }
        }
    }

    @Test
    fun firstUseCanResolveOrCancelAcrossTheBinder() = runBlocking {
        val driver = Driver()
        val wrapper = PluginServiceWrapper(driver, app)
        val adapter = AidlPluginAdapter(wrapper)
        val waiting = CompletableDeferred<Unit>()
        val canceled = CompletableDeferred<Unit>()
        adapter.initialize(object : Host() {
            override suspend fun ensureRuntimePermission(permission: String): PermissionState {
                if (permission == camera) return PermissionState.Granted
                waiting.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    canceled.complete(Unit)
                }
            }
        })
        shadowOf(Looper.getMainLooper()).idle()
        withTimeout(5000L) {
            assertEquals(PermissionState.Granted, driver.remote.ensureRuntimePermission(camera))
            val request = async { driver.remote.ensureRuntimePermission("other") }
            waiting.await()
            request.cancelAndJoin()
            canceled.await()
        }
        adapter.dispose()
        wrapper.dispose()
    }

    @Suppress("DEPRECATION")
    private fun installCameraPermission() {
        val pm = app.packageManager
        val info = pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions = arrayOf(camera, Manifest.permission.RECORD_AUDIO)
        info.requestedPermissionsFlags = intArrayOf(0, 0)
        shadowOf(pm).installPackage(info)
        shadowOf(pm).addPermissionInfo(PermissionInfo().apply {
            name = camera
            protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
        })
    }

    @Test
    fun onlyDeclaredRuntimePermissionsYieldPrivateOneShotTokens() {
        val wrapper = PluginServiceWrapper(Driver(), app)
        val adapter = AidlPluginAdapter(wrapper)
        adapter.initialize(Host())
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(adapter.preparePermission(camera, "absent-from-manifest"))
        installCameraPermission()
        assertNull(adapter.preparePermission(Manifest.permission.RECORD_AUDIO, "not-used-by-plugin"))
        val token = assertNotNull(adapter.preparePermission(camera, "one"))
        assertNotEquals(token, adapter.preparePermission(camera, "two"))
        assertTrue(token.isImmutable)
        assertTrue(shadowOf(token).flags and PendingIntent.FLAG_ONE_SHOT != 0)
        val intent = shadowOf(token).savedIntent
        assertEquals(PluginPermissionActivity::class.java.name, intent.component?.className)
        assertEquals("one", intent.getStringExtra(PluginPermissionActivity.EXTRA_ATTEMPT))
        shadowOf(app).grantPermissions(camera)
        val activity = Robolectric.buildActivity(PluginPermissionActivity::class.java, intent).create().get()
        assertTrue(activity.isFinishing)
        val result = shadowOf(activity).resultIntent
        assertEquals("one", result.getStringExtra(PluginPermissionActivity.EXTRA_ATTEMPT))
        assertEquals(PermissionState.Granted.name, result.getStringExtra(PluginPermissionActivity.EXTRA_STATE))
        adapter.dispose()
        wrapper.dispose()
    }
}
