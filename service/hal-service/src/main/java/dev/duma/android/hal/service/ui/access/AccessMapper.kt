package dev.duma.android.hal.service.ui.access

import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.auth.channelEnum
import dev.duma.android.hal.service.auth.decisionEnum
import dev.duma.android.hal.service.auth.permissionList
import dev.duma.android.hal.service.ui.grant.GrantRequestMapper
import java.util.Calendar
import java.util.TimeZone

/** Tokens stored in the database to what the UI shows. Pure: no Android types. */
object TokenMapper {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    fun isActive(e: TokenEntity, now: Long) = e.expiresAt == null || e.expiresAt > now

    fun map(e: TokenEntity, now: Long): TokenUi {
        val permissions = e.permissionList
        val full = "*" in permissions
        val type = when (e.clientType) {
            "android" -> ClientTypeUi.Android
            "web" -> ClientTypeUi.Web
            else -> ClientTypeUi.Service
        }
        val origin = e.boundOrigin?.takeIf { it.isNotBlank() }
        val pkg = e.boundPackageName?.takeIf { it.isNotBlank() }
        return TokenUi(
            id = e.id,
            name = e.clientId,
            type = type,
            identity = origin ?: pkg,
            identityIsOrigin = origin != null,
            fullAccess = full,
            permissions = if (full) emptyList() else permissions,
            grantedAt = e.grantedAt,
            expiresAt = e.expiresAt,
            expiry = expiry(e.expiresAt, now),
            grantedBy = grantedBy(e.grantedBy),
            certificate = e.boundCertHash?.takeIf { it.isNotBlank() }?.let { it.take(12) + "…" },
            tokenPreview = preview(e.token),
            permissionRows = if (full || permissions.isNotEmpty()) GrantRequestMapper.rows(if (full) listOf("*") else permissions, emptyMap()) else emptyList(),
        )
    }

    /** Newest first, expired tokens left out (they are removed from the database at service start). */
    fun list(entities: List<TokenEntity>, now: Long): List<TokenUi> =
        entities.filter { isActive(it, now) }.sortedWith(compareByDescending<TokenEntity> { it.grantedAt }.thenByDescending { it.id }).map { map(it, now) }

    fun expiry(expiresAt: Long?, now: Long): ExpiryUi {
        if (expiresAt == null) return ExpiryUi.Never
        val left = (expiresAt - now).coerceAtLeast(0)
        return when {
            left < HOUR -> ExpiryUi.In(maxOf(1, ((left + MINUTE - 1) / MINUTE).toInt()), ExpiryUnit.Minutes)
            left < DAY -> ExpiryUi.In((left / HOUR).toInt(), ExpiryUnit.Hours)
            else -> ExpiryUi.In((left / DAY).toInt(), ExpiryUnit.Days)
        }
    }

    /** `user`, `developer_key:dev-42`, `device_key`. */
    fun grantedBy(raw: String): GrantedByUi {
        val kind = raw.substringBefore(':')
        val subject = raw.substringAfter(':', "").takeIf { it.isNotEmpty() }
        return when (kind) {
            "user" -> GrantedByUi.Person
            "developer_key" -> GrantedByUi.ServiceKey(subject)
            "device_key" -> GrantedByUi.DeviceKey(subject)
            else -> GrantedByUi.Other(raw)
        }
    }

    /** First and last characters only: enough to tell tokens apart, useless to anyone who sees it. */
    fun preview(token: String): String = if (token.length <= 10) "…" else token.take(5) + "…" + token.takeLast(5)

    /** Where the selection goes when [removed] is gone: the token now in its place, else the one before it. */
    fun nextSelection(before: List<TokenUi>, after: List<TokenUi>, removed: Long): Long? {
        val index = before.indexOfFirst { it.id == removed }
        if (index < 0) return after.firstOrNull()?.id
        return after.getOrNull(index.coerceAtMost(after.lastIndex))?.id
    }
}

/** Request log rows to the UI, with the filter and the day groups. */
object RequestMapper {

    fun map(e: AccessRequestEntity): RequestUi {
        val origin = e.origin?.takeIf { it.isNotBlank() }
        val pkg = e.packageName?.takeIf { it.isNotBlank() }
        val permissions = e.permissions.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return RequestUi(
            id = e.id,
            atMillis = e.requestedAt,
            clientId = e.clientId,
            identity = origin ?: pkg,
            identityIsOrigin = origin != null,
            permissionRows = GrantRequestMapper.rows(permissions.ifEmpty { listOf("*") }, emptyMap()),
            decision = e.decisionEnum,
            channel = e.channelEnum,
            waitedMs = e.waitedMs,
        )
    }

    fun list(entities: List<AccessRequestEntity>): List<RequestUi> =
        entities.sortedWith(compareByDescending<AccessRequestEntity> { it.requestedAt }.thenByDescending { it.id }).map(::map)

    /** Timed out includes the requests whose client gave up first: for both, nobody answered. */
    fun matches(filter: RequestFilter, d: AccessDecision) = when (filter) {
        RequestFilter.All -> true
        RequestFilter.Allowed -> d == AccessDecision.AllowedAlways || d == AccessDecision.AllowedToday
        RequestFilter.Denied -> d == AccessDecision.Denied
        RequestFilter.TimedOut -> d == AccessDecision.TimedOut || d == AccessDecision.Cancelled
        RequestFilter.NotShown -> d == AccessDecision.NotShown
    }

    /** Requests passing [filter], grouped by calendar day, newest first. */
    fun groups(items: List<RequestUi>, filter: RequestFilter, now: Long, zone: TimeZone = TimeZone.getDefault()): List<RequestDayGroup> {
        val today = dayStart(now, zone)
        val result = mutableListOf<RequestDayGroup>()
        items.filter { matches(filter, it.decision) }.sortedByDescending { it.atMillis }.groupBy { dayStart(it.atMillis, zone) }.forEach { (start, list) ->
            val label = when (start) {
                today -> DayLabel.Today
                dayStart(today - 1, zone) -> DayLabel.Yesterday
                else -> DayLabel.Date(start)
            }
            result += RequestDayGroup(label, list)
        }
        return result
    }

    fun dayStart(millis: Long, zone: TimeZone): Long = Calendar.getInstance(zone).apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
