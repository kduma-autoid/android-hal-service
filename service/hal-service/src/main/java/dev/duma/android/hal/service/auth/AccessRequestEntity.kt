package dev.duma.android.hal.service.auth

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** How an access request ended (improvement #11). Stored by name, so never rename a value. */
enum class AccessDecision {
    AllowedAlways,
    AllowedToday,
    Denied,

    /** Nobody answered the dialog within [dev.duma.android.hal.service.service.HalService.GRANT_DIALOG_TIMEOUT_MS]. */
    TimedOut,

    /** The requesting client went away before anybody answered. */
    Cancelled,

    /**
     * Nobody could have answered: neither the overlay nor a notification could be shown, or the request
     * waited so long behind other dialogs that it gave up before its turn.
     */
    NotShown,
}

/** Where the request was presented to the operator. Stored by name. */
enum class GrantChannel {
    /** Dialog over other apps. */
    Overlay,

    /** The dialog activity, opened from the notification, was on screen. */
    Activity,

    /** Notification only: nobody opened it. */
    Notification,

    /** Neither could be shown. */
    None,
}

/**
 * One access request that needed a person's answer, as the operator experienced it. Deliberately holds
 * no secrets: no token, no JWT, no request payload, only who asked for what and how it ended.
 * Written by [AccessRequestLog], kept by its retention policy.
 */
@Entity(tableName = "access_requests", indices = [Index(value = ["requestedAt"])])
data class AccessRequestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** When the request arrived (epoch ms). */
    val requestedAt: Long,
    val clientId: String,
    val packageName: String?,
    val origin: String?,
    /** Comma-separated permissions the client asked for; `*` when it asked for everything. */
    val permissions: String,
    /** [AccessDecision] name. */
    val decision: String,
    /** [GrantChannel] name. */
    val channel: String,
    /** How long the request waited for its outcome. */
    val waitedMs: Long,
)

val AccessRequestEntity.decisionEnum: AccessDecision
    get() = AccessDecision.entries.firstOrNull { it.name == decision } ?: AccessDecision.TimedOut

val AccessRequestEntity.channelEnum: GrantChannel
    get() = GrantChannel.entries.firstOrNull { it.name == channel } ?: GrantChannel.None
