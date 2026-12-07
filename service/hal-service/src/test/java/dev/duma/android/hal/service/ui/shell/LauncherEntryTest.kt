package dev.duma.android.hal.service.ui.shell

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The launcher entry is the `.service.DashboardActivity` activity-alias (the old launcher component name, kept for
 * pinned shortcuts and kiosk configs) in front of [MainActivity].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LauncherEntryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `the launcher intent of the package resolves to MainActivity through the alias`() {
        val pm = context.packageManager
        val launch = pm.getLaunchIntentForPackage(context.packageName)
        assertNotNull("no launcher intent", launch)
        val component = launch!!.component!!
        assertEquals("${context.packageName}.service.DashboardActivity", component.className)

        val resolved = pm.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0,
        )!!
        assertEquals(component.className, resolved.activityInfo.name)
        assertTrue(resolved.activityInfo.exported)
        assertEquals(MainActivity::class.java.name, resolved.activityInfo.targetActivity)
    }

    @Test fun `the old launcher component name still resolves and has no class of its own`() {
        val name = ComponentName(context.packageName, "${context.packageName}.service.DashboardActivity")
        val info = context.packageManager.getActivityInfo(name, 0)
        assertEquals(MainActivity::class.java.name, info.targetActivity)
        assertTrue(runCatching { Class.forName(name.className) }.isFailure)
    }

    @Test fun `exactly one launcher entry exists`() {
        val launchers = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName),
            PackageManager.MATCH_ALL,
        )
        assertEquals(1, launchers.size)
    }
}
