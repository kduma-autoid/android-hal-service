package dev.duma.android.hal.service.auth

import android.app.Application
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.preview.GrantPreviewData
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** Best effort: spike #1 itself (a real overlay on a real window manager) needs the device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrantOverlayWindowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val deferred = CompletableDeferred<GrantDecision>()

    private fun host() = GrantOverlayWindow.Host(app, GrantPreviewData.app) { deferred.complete(it) }

    private fun key(host: GrantOverlayWindow.Host, action: Int, code: Int = KeyEvent.KEYCODE_BACK) =
        host.view.dispatchKeyEvent(KeyEvent(action, code))

    @Test fun `window params are a focusable full screen application overlay`() {
        val p = GrantOverlayWindow.layoutParams()
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, p.type)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.width)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.height)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN != 0)
        assertEquals(0, p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    @Test fun `the window dims what is behind it by at least the M3 scrim`() {
        val p = GrantOverlayWindow.layoutParams()
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
        assertTrue(p.dimAmount >= 0.32f)
    }

    @Test fun `attach resumes the lifecycle and dismiss destroys it without a decision`() {
        val host = host()
        assertEquals(Lifecycle.State.CREATED, host.lifecycle.currentState)
        host.attach(app.getSystemService(WindowManager::class.java))
        assertEquals(Lifecycle.State.RESUMED, host.lifecycle.currentState)
        host.dismiss()
        assertEquals(Lifecycle.State.DESTROYED, host.lifecycle.currentState)
        host.dismiss() // idempotent
        assertFalse(deferred.isCompleted)
    }

    @Test fun `back denies once and is consumed on both edges`() {
        val host = host()
        host.attach(app.getSystemService(WindowManager::class.java))
        assertTrue(key(host, KeyEvent.ACTION_DOWN))
        assertFalse(deferred.isCompleted)
        assertTrue(key(host, KeyEvent.ACTION_UP))
        assertEquals(GrantDecision.Deny, deferred.getCompleted())
        assertEquals(Lifecycle.State.DESTROYED, host.lifecycle.currentState)
    }

    @Test fun `a decision after dismiss is ignored`() {
        val host = host()
        host.attach(app.getSystemService(WindowManager::class.java))
        host.dismiss()
        key(host, KeyEvent.ACTION_UP)
        assertFalse(deferred.isCompleted)
    }

    @Test fun `touches are filtered when obscured as configured`() {
        assertEquals(GrantOverlayWindow.FILTER_TOUCHES_WHEN_OBSCURED, host().view.filterTouchesWhenObscured)
    }

    @Test fun `themed context follows night mode and locale of the app`() {
        val cfg = Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            setLocales(android.os.LocaleList(Locale.forLanguageTag("pl")))
        }
        val source = app.createConfigurationContext(cfg)
        val themed = GrantOverlayWindow.themedContext(app, source)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, themed.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals("pl", themed.resources.configuration.locales[0].language)
    }

    @Test fun `fallback remembers a failure until reset`() {
        GrantOverlayFallback.reset(app)
        assertFalse(GrantOverlayFallback.legacyForced(app))
        GrantOverlayFallback.record(app, "BadTokenException: x")
        assertTrue(GrantOverlayFallback.legacyForced(app))
        assertEquals("BadTokenException: x", GrantOverlayFallback.failure(app))
        GrantOverlayFallback.reset(app)
        assertFalse(GrantOverlayFallback.legacyForced(app))
        assertNull(GrantOverlayFallback.failure(app))
    }

    @Test fun `an attempt of this process is not a failure, a shown window clears it`() {
        GrantOverlayFallback.reset(app)
        GrantOverlayFallback.markAttempt(app)
        assertFalse(GrantOverlayFallback.legacyForced(app))
        GrantOverlayFallback.markShown(app)
        assertFalse(GrantOverlayFallback.legacyForced(app))
    }

    @Test fun `an attempt left by a dead process forces the legacy dialog`() {
        GrantOverlayFallback.reset(app)
        val prefs = app.getSharedPreferences("grant_overlay", 0)
        prefs.edit().putString("attempt_process", "dead-process")
            .putLong("attempt_install", app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime).commit()
        assertTrue(GrantOverlayFallback.legacyForced(app))
        assertTrue(GrantOverlayFallback.failure(app)!!.contains("died"))
        GrantOverlayFallback.reset(app)
    }
}
