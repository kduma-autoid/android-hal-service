package dev.duma.android.hal.service.auth

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.duma.android.hal.service.service.HalNotifications

/**
 * "Don't allow" button of the access request notification: completes the pending decision with deny and
 * closes the dialog activity if it is open. There is deliberately no "Allow" action: consent needs the
 * full dialog on screen (spec 7.1).
 */
class GrantActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DENY) return
        GrantPermissionActivity.denyPending()
        context.getSystemService(NotificationManager::class.java)?.cancel(HalNotifications.GRANT_NOTIFICATION_ID)
    }

    companion object {
        const val ACTION_DENY = "dev.duma.android.hal.service.GRANT_DENY"
    }
}
