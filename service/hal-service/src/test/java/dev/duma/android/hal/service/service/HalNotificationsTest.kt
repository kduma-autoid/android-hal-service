package dev.duma.android.hal.service.service

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.preview.GrantPreviewData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalNotificationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `foreground notification has a Stop action and an open intent`() {
        val n = HalNotifications.foreground(context, "127.0.0.1", 8400)
        assertEquals(1, n.actions.size)
        assertEquals("Stop", n.actions[0].title.toString())
        assertNotNull(n.contentIntent)
        assertEquals("Listening on 127.0.0.1:8400", n.extras.getCharSequence("android.text").toString())
    }

    @Test fun `lan binding says so`() {
        val n = HalNotifications.foreground(context, "0.0.0.0", 8400)
        assertEquals("Reachable from the network on port 8400", n.extras.getCharSequence("android.text").toString())
    }

    @Test fun `grant notification counts down, times out and can only review or deny`() {
        val deadline = System.currentTimeMillis() + 60_000
        val n = HalNotifications.grantRequest(context, Intent(), GrantPreviewData.app, deadline, requestId = 1L)
        assertEquals(listOf("Review", "Don't allow"), n.actions.map { it.title.toString() })
        assertEquals(deadline, n.`when`)
        assertTrue(n.extras.getBoolean("android.showChronometer"))
        assertTrue(n.extras.getBoolean("android.chronometerCountDown"))
        assertTrue(n.timeoutAfter in 1..60_000)
        assertNotNull(n.publicVersion)
    }

    @Test fun `a blocked grant channel counts as notifications disabled`() {
        assertEquals(false, HalNotifications.grantNotificationsBlocked(context))
        HalNotifications.createChannels(context)
        assertEquals(false, HalNotifications.grantNotificationsBlocked(context))

        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.deleteNotificationChannel(HalNotifications.GRANT_CHANNEL_ID)
        nm.createNotificationChannel(
            android.app.NotificationChannel(HalNotifications.GRANT_CHANNEL_ID, "Grant", android.app.NotificationManager.IMPORTANCE_NONE),
        )
        assertTrue(HalNotifications.grantNotificationsBlocked(context))
    }
}
