package dev.duma.android.hal.service.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for the person's answer for at most [timeoutMs] ([GrantDecision.Timeout] when none came).
 *
 * `await()` is cancellable even when the answer has already arrived: if the waiting coroutine is cancelled
 * (the last client left) between the tap and the resumption, it throws and the answer would be lost, the
 * log would say "cancelled" and no token would be issued. An answer that was given is honoured instead: it
 * is returned, and the caller's non-cancellable step records and acts on it. A cancellation with no answer
 * is rethrown as usual.
 */
internal suspend fun awaitDecision(deferred: CompletableDeferred<GrantDecision>, timeoutMs: Long): GrantDecision =
    try {
        withTimeoutOrNull(timeoutMs) { deferred.await() } ?: GrantDecision.Timeout
    } catch (e: CancellationException) {
        if (deferred.isCompleted && !deferred.isCancelled) deferred.getCompleted() else throw e
    }
