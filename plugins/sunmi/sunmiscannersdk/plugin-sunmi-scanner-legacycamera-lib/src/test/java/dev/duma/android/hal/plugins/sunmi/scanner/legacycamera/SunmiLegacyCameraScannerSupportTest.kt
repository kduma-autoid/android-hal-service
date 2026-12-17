package dev.duma.android.hal.plugins.sunmi.scanner.legacycamera

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.sunmi.scanner.sdk.CameraScanner
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class SunmiLegacyCameraScannerSupportTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val packages = shadowOf(app.packageManager)
    private val plugin = SunmiLegacyCameraScannerPlugin(app)
    private val scanner = ComponentName("com.sunmi.sunmiqrcodescanner", "com.sunmi.sunmiqrcodescanner.ScanActivity")

    @Before fun setUp() {
        ShadowBuild.setBrand("SUNMI")
        packages.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }

    private fun installScannerApp() {
        val action = requireNotNull(CameraScanner.getCameraScannerIntent(app).action)
        packages.addActivityIfNotPresent(scanner).exported = true
        packages.addIntentFilterForActivity(scanner, IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    @Test fun `a Sunmi with a camera and the scanner app is supported`() {
        installScannerApp()
        assertTrue(plugin.isSupported())
    }

    @Test fun `a Sunmi without a camera cannot launch the installed scanner app`() = runTest {
        installScannerApp()
        packages.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)

        assertFalse(plugin.isSupported())
        val status = plugin.execute("${plugin.pluginId}.getStatus", "{}") as CommandResult.Success
        val body = Json.parseToJsonElement(status.body!!).jsonObject
        assertEquals(JsonPrimitive(scanner.packageName), body.getValue("app"))
        assertEquals(JsonPrimitive(false), body.getValue("available"))
        for (method in listOf("${plugin.pluginId}.trigger", "barcodeScanner.trigger")) {
            val failure = plugin.execute(method, "{}") as CommandResult.Failure
            assertEquals("unavailable", failure.code)
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    @Test fun `a Sunmi with a camera but no scanner app is unsupported`() {
        assertFalse(plugin.isSupported())
    }

    @Test fun `another brand with a camera and the scanner app is unsupported`() {
        installScannerApp()
        ShadowBuild.setBrand("google")
        assertFalse(plugin.isSupported())
    }
}
