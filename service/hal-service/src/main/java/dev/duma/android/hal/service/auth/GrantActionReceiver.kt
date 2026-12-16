package dev.duma.android.hal.service.auth

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.duma.android.hal.service.service.HalNotifications

/**
 * "Don't allow" button of the access request notification: denies the request named in the intent and
 * closes its dialog activity if it is open. There is deliberately no "Allow" action: consent needs the
 * full dialog on screen (spec 7.1).
 */
class GrantActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DENY) return
        val id = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
        // Only the notification of a request that was still waiting is removed: a late tap on an old
        // "Don't allow" must not take down the notification of the request that is on screen now.
        if (GrantPermissionActivity.denyPending(id)) {
            context.getSystemService(NotificationManager::class.java)?.cancel(HalNotifications.GRANT_NOTIFICATION_ID)
        }
    }

    companion object {
        const val ACTION_DENY = "dev.duma.android.hal.service.GRANT_DENY"
        const val EXTRA_REQUEST_ID = "request_id"
    }
}
