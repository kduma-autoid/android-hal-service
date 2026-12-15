package dev.duma.android.hal.service.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Serializes the user-consent flow HAL-wide and merges identical concurrent requests.
 *
 * - **One at a time.** Consent work runs under a single fair [Mutex]: at most one dialog is on screen and
 *   later requests wait in arrival order (FIFO).
 * - **Dedup.** Requests with an equal `key` that overlap in time (queued or on screen) share one piece of
 *   work and its result, so the operator is asked once and every caller gets the same token.
 * - **Cancellation.** The work runs in the coordinator's own [scope], not in a caller. Each caller only
 *   waits for the shared result; when the *last* interested caller is cancelled the work is cancelled: a
 *   queued request leaves the queue and is never shown, a request on screen has its dialog dismissed (the
 *   dialog lambda reacts to the cancellation). A caller that leaves while others still wait for the same
 *   result changes nothing for them.
 * - **Deadlines instead of trusting cancellation.** Not every transport notices a vanished client (Ktor
 *   does not cancel an HTTP handler when the connection drops; WebSocket has no cancel message). So each
 *   caller carries an absolute deadline set on arrival: [clientTokenTimeoutMs], the time the SDK waits for a
 *   token. An entry whose callers' deadlines have *all* passed is dropped without being shown
 *   (`onAbandoned`); and when its turn comes, [work] is told how much budget the longest-waiting caller has
 *   left, so a dialog is never shown for a client that has certainly stopped waiting or would stop soon
 *   after (the work decides, see [AuthManager]). A gone caller can therefore block the queue for at most
 *   what its own deadline allows, whether or not its transport cancels.
 */
internal class ConsentCoordinator(
    private val scope: CoroutineScope,
    private val clientTokenTimeoutMs: Long,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Entry(val key: Any) {
        val result = CompletableDeferred<TokenResponse>()
        // Guarded by [lock]: one absolute deadline per caller currently waiting.
        val deadlines = ArrayList<Long>()
        lateinit var job: Job
    }

    private val lock = Any()
    private val inflight = HashMap<Any, Entry>()
    private val gate = Mutex()
    private var closedWith: TokenResponse? = null // guarded by [lock]

    /**
     * Runs [work] for [key] once the gate is free, or joins the identical request already in flight, and
     * returns its result. [onQueueTimeout] supplies the result when the turn never came in time.
     */
    suspend fun submit(
        key: Any,
        onAbandoned: suspend () -> TokenResponse,
        work: suspend (remainingBudgetMs: Long) -> TokenResponse,
    ): TokenResponse {
        var created = false
        val myDeadline = nowMs() + clientTokenTimeoutMs
        val entry = synchronized(lock) {
            closedWith?.let { return it }
            inflight[key]?.also { it.deadlines += myDeadline } ?: Entry(key).also { e ->
                e.deadlines += myDeadline
                inflight[key] = e
                // Lazy: the job must be known to the entry before it can run (or be cancelled).
                e.job = scope.launch(start = CoroutineStart.LAZY) { run(e, onAbandoned, work) }
                e.job.invokeOnCompletion {
                    synchronized(lock) { if (inflight[key] === e) inflight.remove(key) }
                    // Cancelled without a result (nobody is waiting any more, or the scope was closed).
                    e.result.cancel()
                }
                created = true
            }
        }
        if (created) entry.job.start()
        try {
            return entry.result.await()
        } catch (e: CancellationException) {
            val last = synchronized(lock) {
                entry.deadlines.remove(myDeadline)
                (entry.deadlines.isEmpty() && !entry.result.isCompleted).also {
                    // Out of the map right away, so a new identical request starts afresh rather than
                    // joining work that is being torn down.
                    if (it && inflight[entry.key] === entry) inflight.remove(entry.key)
                }
            }
            if (last) entry.job.cancel()
            throw e
        }
    }

    /**
     * Shuts the coordinator down: no new work is accepted (callers get [response] at once), every request
     * waiting for its turn is answered with [response] without being shown, and the one on screen (if any)
     * is cancelled, which makes its dialog lambda dismiss it; it counts as not decided. [scope] is the
     * owner's to cancel afterwards.
     */
    fun close(response: TokenResponse) {
        val entries = synchronized(lock) {
            closedWith = response
            inflight.values.toList().also { inflight.clear() }
        }
        entries.forEach {
            it.result.complete(response)
            it.job.cancel()
        }
    }

    /**
     * Takes a finished entry out of the map *before* its result is published, so a new identical request
     * never joins an outcome that is already decided (e.g. a failure or a timeout) but starts afresh.
     */
    private fun unlist(entry: Entry) {
        synchronized(lock) { if (inflight[entry.key] === entry) inflight.remove(entry.key) }
    }

    /** The latest deadline among the callers still waiting; null when nobody is. */
    private fun latestDeadline(entry: Entry): Long? = synchronized(lock) { entry.deadlines.maxOrNull() }

    private suspend fun run(entry: Entry, onAbandoned: suspend () -> TokenResponse, work: suspend (Long) -> TokenResponse) {
        var held = false
        try {
            // Wait for the gate, but not past the point where nobody is waiting for the answer any more.
            // A caller may join meanwhile and move the deadline, hence the loop.
            while (!held) {
                val remaining = (latestDeadline(entry) ?: 0L) - nowMs()
                if (remaining <= 0) break
                // `held` is set right after lock() returns inside the block: a timeout racing with the
                // acquisition must not leak the lock.
                withTimeoutOrNull(remaining) {
                    gate.lock()
                    held = true
                }
            }
            val response = if (held) {
                val budget = (latestDeadline(entry) ?: 0L) - nowMs()
                if (budget <= 0) onAbandoned() else work(budget)
            } else {
                onAbandoned()
            }
            unlist(entry)
            entry.result.complete(response)
        } catch (t: Throwable) {
            if (t is CancellationException) {
                entry.result.cancel()
                throw t
            }
            // Handed to the waiting callers; rethrowing would also reach the scope's exception handler.
            unlist(entry)
            entry.result.completeExceptionally(t)
        } finally {
            if (held) gate.unlock()
        }
    }
}
