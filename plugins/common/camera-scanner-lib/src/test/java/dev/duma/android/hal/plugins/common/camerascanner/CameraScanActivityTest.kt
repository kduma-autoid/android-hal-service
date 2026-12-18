package dev.duma.android.hal.plugins.common.camerascanner

import android.Manifest.permission.CAMERA
import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CameraScanActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After fun clear() = CameraScanActivity.hide()

    private fun window(legacy: Boolean, saved: Bundle? = null): CameraScanActivity {
        shadowOf(app).denyPermissions(CAMERA)
        val intent = Intent(app, CameraScanActivity::class.java)
            .putExtra(CameraScanActivity.EXTRA_ALLOW_PROMPT, legacy)
        return Robolectric.buildActivity(CameraScanActivity::class.java, intent).create(saved).get()
    }

    @Test fun coordinatedWindowClosesWithoutAnotherDialogIfGrantWasRevoked() {
        val activity = window(legacy = false)
        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test fun legacyWindowAsksForTheCameraOnlyOnFirstCreation() {
        val activity = window(legacy = true)
        assertFalse(activity.isFinishing)
        assertEquals(listOf(CAMERA), shadowOf(activity).lastRequestedPermission.requestedPermissions.toList())
        activity.finish()
        assertNull(shadowOf(window(legacy = true, saved = Bundle())).lastRequestedPermission)
    }
}
