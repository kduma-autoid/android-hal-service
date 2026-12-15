package dev.duma.android.hal.service.auth

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The notification can be tapped twice, leaving two screens for one request. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrantPermissionActivityTest {
    private val deferred = CompletableDeferred<GrantDecision>()
    private val id = PendingGrants.register(deferred)

    private fun launch() = Robolectric.buildActivity(
        GrantPermissionActivity::class.java,
        Intent(ApplicationProvider.getApplicationContext(), GrantPermissionActivity::class.java)
            .putExtra(GrantPermissionActivity.EXTRA_REQUEST_ID, id)
            .putExtra(GrantPermissionActivity.EXTRA_CLIENT_ID, "app")
    ).setup()

    @Test fun `back on one of two screens does not deny while the other is still asking`() {
        val first = launch()
        val second = launch()

        first.get().onBackPressedDispatcher.onBackPressed()
        assertTrue(first.get().isFinishing)
        assertFalse(second.get().isFinishing)
        assertFalse(deferred.isCompleted)

        second.get().onBackPressedDispatcher.onBackPressed()
        assertEquals(GrantDecision.Deny, deferred.getCompleted())
    }

    @Test fun `a decision from the notification closes every screen of the request`() {
        val first = launch()
        val second = launch()

        assertTrue(GrantPermissionActivity.denyPending(id))

        assertEquals(GrantDecision.Deny, deferred.getCompleted())
        assertTrue(first.get().isFinishing)
        assertTrue(second.get().isFinishing)
    }

    @Test fun `dismissing a timed out request closes every screen without a decision`() {
        val first = launch()
        val second = launch()

        GrantPermissionActivity.dismissPending(id)

        assertTrue(first.get().isFinishing && second.get().isFinishing)
        assertFalse(deferred.isCompleted)
        first.destroy(); second.destroy()
        assertFalse(deferred.isCompleted)
    }

    @Test fun `a screen for a request that is no longer pending closes at once`() {
        PendingGrants.release(id)
        assertTrue(launch().get().isFinishing)
    }
}
