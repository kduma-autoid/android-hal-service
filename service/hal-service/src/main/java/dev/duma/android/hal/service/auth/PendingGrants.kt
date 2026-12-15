package dev.duma.android.hal.service.auth

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The consent requests whose dialog is shown through a notification and [GrantPermissionActivity].
 *
 * The notification, its "Don't allow" button and the activity are separate Android components that can
 * only talk through intents, so each request gets an id that travels in those intents and finds its
 * [CompletableDeferred] here. This replaces a single static "the pending request": with an id, a late tap
 * on an old notification, or a second activity, can only ever act on its own request and can no longer
 * complete, orphan or dismiss another one.
 *
 * Ids are never reused within a process, so an id that is not found means "already decided, timed out or
 * cancelled": the caller then ignores the tap and closes the stale screen.
 */
object PendingGrants {
    private val ids = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<GrantDecision>>()

    /** Starts tracking [deferred]; the returned id goes into the notification and activity intents. */
    fun register(deferred: CompletableDeferred<GrantDecision>): Long {
        val id = ids.getAndIncrement()
        pending[id] = deferred
        return id
    }

    fun isPending(id: Long): Boolean = pending.containsKey(id)

    /** Delivers [decision] to request [id]. False when it is not pending any more (nothing happened). */
    fun complete(id: Long, decision: GrantDecision): Boolean {
        val deferred = pending.remove(id) ?: return false
        return deferred.complete(decision)
    }

    /** Stops tracking [id] without a decision (timed out, or the client went away). */
    fun release(id: Long) {
        pending.remove(id)
    }
}
