package dev.duma.android.hal.service.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AwaitDecisionTest {
    @Test fun `an answer completed in the same turn as the cancellation is returned`() = runTest {
        val deferred = CompletableDeferred<GrantDecision>()
        var got: GrantDecision? = null
        // A cancelled coroutine's own result is discarded by the Job machinery, so the value is captured here,
        // as the real caller does by passing it on to its non-cancellable step.
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) { got = awaitDecision(deferred, 60_000) }
        // Same dispatcher turn: the tap and the cancellation both happen before the waiter resumes.
        deferred.complete(GrantDecision.AllowDay)
        waiter.cancel()
        waiter.join()
        assertEquals(GrantDecision.AllowDay, got)
    }

    @Test fun `a cancellation without an answer is rethrown`() = runTest {
        val deferred = CompletableDeferred<GrantDecision>()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { awaitDecision(deferred, 60_000) }
        waiter.cancel()
        assertFailsWith<CancellationException> { waiter.await() }
        assertTrue((waiter as Job).isCancelled)
    }

    @Test fun `a cancelled deferred is not an answer`() = runTest {
        val deferred = CompletableDeferred<GrantDecision>()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { awaitDecision(deferred, 60_000) }
        deferred.cancel()
        waiter.cancel()
        assertFailsWith<CancellationException> { waiter.await() }
    }

    @Test fun `no answer in time is a timeout`() = runTest {
        assertEquals(GrantDecision.Timeout, awaitDecision(CompletableDeferred(), 1_000))
    }

    @Test fun `an answer is returned as is`() = runTest {
        val deferred = CompletableDeferred<GrantDecision>()
        val waiter = async { awaitDecision(deferred, 60_000) }
        deferred.complete(GrantDecision.Deny)
        assertEquals(GrantDecision.Deny, waiter.await())
    }
}
