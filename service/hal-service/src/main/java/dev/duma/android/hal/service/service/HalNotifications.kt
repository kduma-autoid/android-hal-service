package dev.duma.android.hal.service.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.auth.GrantActionReceiver
import dev.duma.android.hal.service.auth.OperatorDisplay
import dev.duma.android.hal.service.ui.grant.GrantRequestUiState
import dev.duma.android.hal.service.ui.shell.MainActivity
import dev.duma.android.hal.service.ui.state.HalSnapshot

/**
 * The service's two notifications (spec 7.1) on NotificationCompat: the ongoing foreground one and the
 * access request one. Texts come from resources (`strings_notifications.xml`, six languages).
 */
object HalNotifications {
    const val SERVICE_CHANNEL_ID = "hal_service"
    const val SERVICE_NOTIFICATION_ID = 1
    const val GRANT_CHANNEL_ID = "hal_grant_requests"
    const val GRANT_NOTIFICATION_ID = 2

    private const val BRAND_COLOR = 0xFF4C5CF5.toInt()

    /** Channel ids are unchanged so existing user settings survive; re-creating only refreshes name and description. */
    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(SERVICE_CHANNEL_ID, context.getString(R.string.notif_channel_service_name), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.notif_channel_service_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(GRANT_CHANNEL_ID, context.getString(R.string.notif_channel_grant_name), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.notif_channel_grant_desc) }
        )
    }

    /**
     * True when the grant request notification cannot be seen: notifications are off for the app, or the user
     * blocked just the `hal_grant_requests` channel (API 26+).
     */
    fun grantNotificationsBlocked(context: Context): Boolean {
        val nm = androidx.core.app.NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return nm.getNotificationChannel(GRANT_CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
    }

    /**
     * Foreground notification. Tapping it opens the app ([MainActivity]). "Stop" goes to the running
     * service as [HalService.ACTION_STOP] (spike #12 verifies this from the notification on Android 12+).
     */
    fun foreground(context: Context, host: String, port: Int): android.app.Notification {
        createChannels(context)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(
            context, 1,
            Intent(context, HalService::class.java).setAction(HalService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (host == HalSnapshot.ALL_INTERFACES) context.getString(R.string.notif_service_text_lan, port)
        else context.getString(R.string.notif_service_text_local, "$host:$port")

        return NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hal)
            .setColor(BRAND_COLOR)
            .setContentTitle(context.getString(R.string.notif_service_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .addAction(0, context.getString(R.string.notif_action_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun requestCode(requestId: Long, slot: Int): Int = ((requestId and 0x3FFFFFFF).toInt() shl 1) or slot

    /**
     * Access request notification, shown when the overlay dialog is unavailable. [activityIntent] opens
     * [dev.duma.android.hal.service.auth.GrantPermissionActivity]. Counts down to [deadlineMs] with a
     * chronometer and disappears by itself then; "Don't allow" denies without opening anything.
     * Both actions carry [requestId] and use request codes of their own, so the intents of two requests
     * never share (or overwrite) a PendingIntent.
     */
    fun grantRequest(context: Context, activityIntent: Intent, state: GrantRequestUiState, deadlineMs: Long, requestId: Long): android.app.Notification {
        createChannels(context)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        // Launch on the operator's screen even when a customer display is attached (spike #6).
        val review = PendingIntent.getActivity(context, requestCode(requestId, 0), activityIntent, flags, OperatorDisplay.launchOptions())
        val deny = PendingIntent.getBroadcast(
            context, requestCode(requestId, 1),
            Intent(context, GrantActionReceiver::class.java).setAction(GrantActionReceiver.ACTION_DENY).setPackage(context.packageName)
                .putExtra(GrantActionReceiver.EXTRA_REQUEST_ID, requestId),
            flags,
        )
        val remainingMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1_000)
        val seconds = ((remainingMs + 999) / 1000).toInt()
        val names = state.rows.joinToString("\n") { row ->
            val name = when {
                row.isEverything -> context.getString(R.string.grant_everything)
                row.nameRes != null -> context.getString(row.nameRes)
                else -> row.name.orEmpty()
            }
            "$name: " + if (row.isEverything) context.getString(R.string.grant_everything_body) else row.permissions.joinToString(", ")
        }
        val text = context.getString(R.string.notif_grant_text, seconds)
        val public = NotificationCompat.Builder(context, GRANT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hal)
            .setContentTitle(context.getString(R.string.notif_public_title))
            .build()

        return NotificationCompat.Builder(context, GRANT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hal)
            .setColor(BRAND_COLOR)
            .setContentTitle(context.getString(R.string.notif_grant_title, state.name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (names.isEmpty()) text else "$text\n$names"))
            .setContentIntent(review)
            .addAction(0, context.getString(R.string.notif_action_review), review)
            .addAction(0, context.getString(R.string.grant_deny), deny)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(deadlineMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(remainingMs)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
    }
}
