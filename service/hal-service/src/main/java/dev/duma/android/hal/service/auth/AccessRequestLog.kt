package dev.duma.android.hal.service.auth

import android.util.Log
import kotlinx.coroutines.CancellationException

/**
 * Records how access requests that needed a person ended (improvement #11) and applies the retention policy.
 *
 * Retention: at most [MAX_ENTRIES] entries (the spec shows "the last 50 requests") and nothing older than
 * [MAX_AGE_MS] (30 days), whichever leaves less. Pruning runs after every insert, so the table never grows
 * past the limit and needs no background job.
 *
 * Recording is best effort: a failing database must never fail or delay the access request itself.
 */
class AccessRequestLog(
    private val dao: AccessRequestDao,
    /** Called after an entry was stored (the home-screen widget shows the latest requests). Never throws into the request. */
    private val onRecorded: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun record(
        requestedAt: Long,
        clientId: String,
        packageName: String?,
        origin: String?,
        requestedPermissions: List<String>?,
        decision: AccessDecision,
        channel: GrantChannel,
    ) {
        try {
            val now = clock()
            dao.insert(
                AccessRequestEntity(
                    requestedAt = requestedAt,
                    clientId = clientId.take(MAX_FIELD),
                    packageName = packageName?.take(MAX_FIELD),
                    origin = origin?.take(MAX_FIELD),
                    permissions = (requestedPermissions ?: listOf("*"))
                        .take(MAX_PERMISSIONS).joinToString(",") { it.take(MAX_FIELD) },
                    decision = decision.name,
                    channel = channel.name,
                    waitedMs = (now - requestedAt).coerceAtLeast(0),
                ),
            )
            prune(now)
            runCatching { onRecorded() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not record the access request", e)
        }
    }

    suspend fun prune(now: Long = clock()) {
        dao.deleteOlderThan(now - MAX_AGE_MS)
        dao.trimTo(MAX_ENTRIES)
    }

    companion object {
        private const val TAG = "AccessRequestLog"
        const val MAX_ENTRIES = 50

        /** The client controls these values: an unbounded row would break Room's cursor (SQLiteBlobTooBigException). */
        const val MAX_FIELD = 256
        const val MAX_PERMISSIONS = 50
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
