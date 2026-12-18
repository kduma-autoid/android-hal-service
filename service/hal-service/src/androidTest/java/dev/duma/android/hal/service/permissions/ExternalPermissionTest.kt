package dev.duma.android.hal.service.permissions

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.onboarding.OnboardingPrefs
import dev.duma.android.hal.service.ui.shell.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt in on an isolated, unlocked AOSP test device with a fresh ML Kit bundle. See docs/spec/e2e-device-checklist.md. */
@RunWith(AndroidJUnit4::class)
class ExternalPermissionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val camera = Manifest.permission.CAMERA
    private val plugin = "mlkit.scanner.camera"
    private val bundle = "dev.duma.android.hal.plugins.mlkit"

    @Test
    fun declineThenGrantCameraInTheOwningApk() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("halPermissionBundle") == "true")
        val pm = context.packageManager
        val original = pm.checkPermission(camera, context.packageName)
        assertEquals(PackageManager.PERMISSION_DENIED, pm.checkPermission(camera, bundle))
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val previous = automation.serviceInfo
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        val restoreOnboarding = OnboardingPrefs.temporarilyDoneForTest(context)
        try {
            // Isolate the bundle's manual dialog from automatic first-run requests.
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val registry = await("HAL startup") { HalService.pluginRegistry }
                val slot = await("ML Kit bundle discovery") {
                    registry.getPluginSlot(plugin)?.slot?.takeIf { slot -> slot.candidates.any { it.packageName == bundle } }
                }
                val source = slot.candidates.single { it.packageName == bundle }.sourceId
                scenario.onActivity { registry.setPreferredImplementation(plugin, source) }
                try {
                    val row = await("the bundle's camera row") { rowWithState(PermissionState.Missing) }
                    assertFalse("The v4 bundle must support the in-app dialog", row.settingsOnly)
                    scenario.onActivity { DevicePermissions.request(row.key) }
                    clickPermissionButton(automation, "permission_deny_button")
                    await("first denial") { rowWithState(PermissionState.Denied) }
                    assertEquals(PackageManager.PERMISSION_DENIED, pm.checkPermission(camera, bundle))

                    scenario.onActivity { DevicePermissions.request(row.key) }
                    clickPermissionButton(automation, "permission_allow_foreground_only_button")
                    await("camera grant") { rowWithState(PermissionState.Granted) }
                    assertEquals(PackageManager.PERMISSION_GRANTED, pm.checkPermission(camera, bundle))
                    assertEquals(original, pm.checkPermission(camera, context.packageName))
                } finally {
                    scenario.onActivity { registry.setPreferredImplementation(plugin, slot.preferredSourceId) }
                }
            }
        } finally {
            restoreOnboarding()
            automation.serviceInfo = previous
            // This opt-in fixture starts with the bundle denied. Restore that precondition
            // and clear the user's decision flags, including after an assertion failure.
            if (pm.checkPermission(camera, bundle) == PackageManager.PERMISSION_GRANTED) {
                shell(automation, "pm revoke $bundle $camera")
            }
            if (Build.VERSION.SDK_INT >= 30) {
                shell(automation, "pm clear-permission-flags $bundle $camera user-set user-fixed")
            }
            assertEquals(PackageManager.PERMISSION_DENIED, pm.checkPermission(camera, bundle))
        }
    }

    private fun shell(automation: UiAutomation, command: String) {
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
        check(output.isBlank()) { "Could not reset the test bundle permission: $output" }
    }

    private fun rowWithState(state: PermissionState): PermissionRow? =
        DevicePermissions.rows(context).singleOrNull {
            it.owner == bundle && it.permission == camera && plugin in it.pluginIds && it.state == state
        }

    private fun clickPermissionButton(automation: UiAutomation, id: String) {
        await("system permission button $id") {
            val root = automation.rootInActiveWindow ?: return@await null
            val pkg = root.packageName.toString()
            if (pkg != "com.android.permissioncontroller" && pkg != "com.google.android.permissioncontroller") return@await null
            val button = root.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/$id")
                .firstOrNull { it.isEnabled && it.isClickable } ?: return@await null
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK).takeIf { it }
        }
    }

    private fun <T : Any> await(description: String, read: () -> T?): T {
        val until = SystemClock.elapsedRealtime() + 20_000
        do {
            read()?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < until)
        error("Timed out waiting for $description")
    }
}
