package dev.duma.android.hal.service.auth

import dev.duma.android.hal.transport.core.CallerContext
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Consent dialogs are serialized HAL-wide, identical concurrent requests share one dialog and one token,
 * and a request whose caller left is removed from the queue. Real dispatchers and real (short) waits:
 * the point is the interleaving of independent coroutines.
 */
class AuthManagerConsentQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tokenManager = mockk<TokenManager>()
    private val verifier = mockk<ServiceKeyVerifier>()
    private val caller = CallerContext(transport = "aidl", packageName = "com.acme", certHash = "cert")

    /** Dialogs in the order they were shown, and what each is waiting for. */
    private val shown = CopyOnWriteArrayList<String>()
    private val answers = ConcurrentHashMap<String, CompletableDeferred<GrantDecision>>()
    private val cancelledDialogs = CopyOnWriteArrayList<String>()
    private val onScreen = AtomicInteger()
    private val maxOnScreen = AtomicInteger()
    private val created = AtomicInteger()

    private val store = CopyOnWriteArrayList<TokenEntity>()

    init {
        coEvery { tokenManager.findExistingToken(any(), any(), any(), any(), any(), any()) } answers {
            val client = firstArg<String>()
            val required = thirdArg<List<String>>()
            val pkg = arg<String?>(3)
            store.firstOrNull { it.clientId == client && it.boundPackageName == pkg && (it.permissions == "*" || required.all { r -> it.permissions.split(",").contains(r) }) }
        }
        coEvery { tokenManager.findOrCreateToken(any(), any(), any(), any(), any(), any(), any()) } answers {
            val client = firstArg<String>()
            val perms = secondArg<List<String>>()
            val pkg = arg<String?>(4)
            synchronized(store) {
                store.firstOrNull { it.clientId == client && it.boundPackageName == pkg && it.permissions == perms.joinToString(",") }
                    ?: TokenEntity(
                        created.incrementAndGet().toLong(), "token-${created.get()}", client, "android",
                        perms.joinToString(","), "user", 0, null, pkg, null, null,
                    ).also { store += it }
            }
        }
    }

    /**
     * The answer a client's dialog waits for, shared by the dialog (a Default thread) and the test (which answers as
     * soon as it sees the dialog in [shown]). One instance per client, whichever side asks first: with a plain map
     * both could miss at once and each keep its own, the dialog then waiting for an answer nobody gives.
     */
    private fun answerFor(client: String): CompletableDeferred<GrantDecision> = answers.computeIfAbsent(client) { CompletableDeferred() }

    /** Budgets handed to the dialogs (what HalService turns into the dialog's timeout), in order. */
    private val budgets = CopyOnWriteArrayList<Long>()

    private fun manager(
        clientTimeoutMs: Long = AuthManager.CLIENT_TOKEN_TIMEOUT_MS,
        minBudgetMs: Long = AuthManager.MIN_DIALOG_BUDGET_MS,
    ) = AuthManager(
        tokenManager, verifier,
        showGrantDialog = { _, request ->
            val id = request.clientId + ":" + (request.requestedPermissions?.joinToString(",") ?: "*")
            // The answer exists before the dialog is announced: the test answers as soon as it sees it in [shown].
            val answer = answerFor(request.clientId)
            shown += id
            maxOnScreen.accumulateAndGet(onScreen.incrementAndGet(), ::maxOf)
            val budget = coroutineContext[ConsentBudget]!!.timeoutMs
            budgets += budget
            try {
                // Like HalService: the dialog times out by itself after its budget.
                withTimeoutOrNull(budget) { answer.await() } ?: GrantDecision.Timeout
            } catch (e: CancellationException) {
                cancelledDialogs += id
                throw e
            } finally {
                onScreen.decrementAndGet()
            }
        },
        consentScope = scope,
        clientTokenTimeoutMs = clientTimeoutMs,
        minDialogBudgetMs = minBudgetMs,
    )

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    private fun request(client: String, vararg perms: String) =
        TokenRequest(serviceKey = null, clientId = client, requestedPermissions = perms.toList().ifEmpty { null })

    private fun <T> blocking(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T =
        runBlocking { withTimeout(10_000) { block() } }

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(500) { if (condition()) return; delay(10) }
        error("Timed out waiting for $what")
    }

    /** Lets a just-launched request reach the coordinator (it has nothing observable to wait on while queued). */
    private suspend fun settle() = delay(100)

    @Test fun `requests are shown one at a time in arrival order`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()
        val c = async(Dispatchers.Default) { auth.requestToken(request("c", "x"), caller) }
        settle()
        assertEquals(listOf("a:x"), shown.toList(), "b and c wait while a is on screen")

        answerFor("a").complete(GrantDecision.AllowDay)
        waitUntil("b on screen") { shown.size == 2 }
        assertEquals(listOf("a:x", "b:x"), shown.toList())
        answerFor("b").complete(GrantDecision.Deny)
        waitUntil("c on screen") { shown.size == 3 }
        answerFor("c").complete(GrantDecision.AllowPermanent)

        assertIs<TokenResponse.Success>(a.await())
        assertEquals("user_denied", (b.await() as TokenResponse.Error).code)
        assertIs<TokenResponse.Success>(c.await())
        assertEquals(listOf("a:x", "b:x", "c:x"), shown.toList())
        assertEquals(1, maxOnScreen.get())
    }

    @Test fun `identical concurrent requests share one dialog and one token`() = blocking {
        val auth = manager()
        val first = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller) }
        waitUntil("dialog") { shown.size == 1 }
        // Same binding, client and permission set (different order / duplicate spelling of the same set).
        val second = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller.copy(transport = "ws")) }
        settle()
        answerFor("app").complete(GrantDecision.AllowDay)

        val r1 = first.await() as TokenResponse.Success
        val r2 = second.await() as TokenResponse.Success
        assertEquals(1, shown.size)
        assertEquals(r1.token, r2.token)
        assertEquals(1, created.get())
    }

    @Test fun `different permissions or different callers are not merged`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller) }
        waitUntil("first dialog") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("app", "scanner"), caller) }
        val c = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller.copy(packageName = "com.other")) }
        settle()
        assertEquals(1, shown.size)
        // One answer deferred per client id: all three share it here, which is fine for counting dialogs.
        answerFor("app").complete(GrantDecision.AllowDay)
        listOf(a, b, c).forEach { assertIs<TokenResponse.Success>(it.await()) }
        assertEquals(3, shown.size)
        assertEquals(1, maxOnScreen.get())
    }

    @Test fun `a queued request whose caller is cancelled is never shown`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()
        val c = async(Dispatchers.Default) { auth.requestToken(request("c", "x"), caller) }
        settle()

        b.cancelAndJoin()
        answerFor("a").complete(GrantDecision.AllowDay)
        waitUntil("c on screen") { shown.size == 2 }
        answerFor("c").complete(GrantDecision.AllowDay)
        assertIs<TokenResponse.Success>(a.await())
        assertIs<TokenResponse.Success>(c.await())
        assertEquals(listOf("a:x", "c:x"), shown.toList())
    }

    @Test fun `cancelling the only caller of the dialog on screen dismisses it and frees the queue`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()

        a.cancelAndJoin()
        waitUntil("a dismissed") { cancelledDialogs.contains("a:x") }
        waitUntil("b on screen") { shown.size == 2 }
        answerFor("b").complete(GrantDecision.AllowDay)
        assertIs<TokenResponse.Success>(b.await())
        assertEquals(1, maxOnScreen.get())
    }

    @Test fun `a deduplicated request survives the cancellation of one of its callers`() = blocking {
        val auth = manager()
        val first = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller) }
        waitUntil("dialog") { shown.size == 1 }
        val second = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller) }
        settle()

        first.cancelAndJoin()
        settle()
        assertTrue(cancelledDialogs.isEmpty(), "the other caller still needs the answer")
        answerFor("app").complete(GrantDecision.AllowDay)
        assertIs<TokenResponse.Success>(second.await())
        assertEquals(1, shown.size)
    }

    @Test fun `a request whose deadline passes in the queue is dropped without being shown`() = blocking {
        val auth = manager(clientTimeoutMs = 300, minBudgetMs = 100)
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }

        val b = auth.requestToken(request("b", "x"), caller)
        assertEquals("timeout", (b as TokenResponse.Error).code)
        assertEquals(listOf("a:x"), shown.toList())
        assertEquals("timeout", (a.await() as TokenResponse.Error).code)

        // The gate was not leaked by the give-up: the next request still gets its turn.
        val c = async(Dispatchers.Default) { auth.requestToken(request("c", "x"), caller) }
        waitUntil("c on screen") { shown.size == 2 }
        answerFor("c").complete(GrantDecision.Deny)
        assertEquals("user_denied", (c.await() as TokenResponse.Error).code)
    }

    @Test fun `an unanswered dialog times out and the next request is shown`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()
        answerFor("a").complete(GrantDecision.Timeout)
        assertEquals("timeout", (a.await() as TokenResponse.Error).code)
        waitUntil("b on screen") { shown.size == 2 }
        answerFor("b").complete(GrantDecision.AllowDay)
        assertIs<TokenResponse.Success>(b.await())
    }

    @Test fun `a queued request already covered by an earlier grant is answered without a dialog`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("app"), caller) } // everything
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("app", "printer"), caller) }
        settle()
        answerFor("app").complete(GrantDecision.AllowPermanent)
        val ra = a.await() as TokenResponse.Success
        val rb = b.await() as TokenResponse.Success
        assertEquals(ra.token, rb.token)
        assertEquals(1, shown.size)
    }

    @Test fun `a failing dialog fails every caller of the shared request and leaves the queue usable`() = blocking {
        var fail = true
        val auth = AuthManager(
            tokenManager, verifier,
            showGrantDialog = { _, _ -> if (fail) error("boom") else GrantDecision.AllowDay },
            consentScope = scope,
        )
        val result = runCatching { auth.requestToken(request("app", "x"), caller) }
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        fail = false
        assertIs<TokenResponse.Success>(auth.requestToken(request("app", "x"), caller))
        assertFalse(scope.coroutineContext[kotlinx.coroutines.Job]!!.isCancelled)
    }


    @Test fun `a dialog gets the usual timeout when the caller has plenty of time`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        answerFor("a").complete(GrantDecision.Deny)
        a.await()
        assertEquals(listOf(AuthManager.DIALOG_TIMEOUT_MS), budgets.toList())
    }

    @Test fun `a request is not shown when too little of the client's time is left`() = blocking {
        val auth = manager(clientTimeoutMs = 400, minBudgetMs = 300)
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()
        delay(100) // b has now waited ~200 ms of its 400: less than the 300 a dialog needs
        answerFor("a").complete(GrantDecision.Deny)
        a.await()
        assertEquals("timeout", (b.await() as TokenResponse.Error).code)
        assertEquals(listOf("a:x"), shown.toList())
    }

    @Test fun `the dialog timeout shrinks to what the caller has left`() = blocking {
        val auth = manager(clientTimeoutMs = 5_000, minBudgetMs = 100)
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        answerFor("a").complete(GrantDecision.Deny)
        a.await()
        assertTrue(budgets.single() in 1..5_000, budgets.toString())
    }

    @Test fun `a vanished client that is never cancelled cannot block the queue past its deadline`() = blocking {
        // Ktor does not cancel the handler when an HTTP client drops: nobody cancels A, nobody answers it.
        val auth = manager(clientTimeoutMs = 400, minBudgetMs = 10)
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()
        // A's dialog times out by itself with its budget; B's own deadline passes about then.
        assertEquals("timeout", (a.await() as TokenResponse.Error).code)
        assertEquals("timeout", (b.await() as TokenResponse.Error).code)
        // And the queue is free for a new request straight away.
        val c = async(Dispatchers.Default) { auth.requestToken(request("c", "x"), caller) }
        waitUntil("c on screen") { shown.contains("c:x") }
        answerFor("c").complete(GrantDecision.AllowDay)
        assertIs<TokenResponse.Success>(c.await())
    }

    @Test fun `a grant is kept when the caller is cancelled right after the decision`() = blocking {
        val issuing = CompletableDeferred<Unit>()
        coEvery { tokenManager.findOrCreateToken(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            issuing.complete(Unit)
            delay(200) // a cancellation arriving here must not abort the issuing
            TokenEntity(1, "kept-token", "app", "android", "x", "user", 0, null, "com.acme", null, null).also { store += it }
        }
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("app", "x"), caller) }
        waitUntil("dialog") { shown.size == 1 }
        answerFor("app").complete(GrantDecision.AllowDay)
        issuing.await()
        a.cancelAndJoin()
        waitUntil("token stored") { store.isNotEmpty() }

        // The next identical request finds the token and shows no dialog.
        val again = auth.requestToken(request("app", "x"), caller) as TokenResponse.Success
        assertEquals("kept-token", again.token)
        assertEquals(1, shown.size)
    }

    @Test fun `a grant is stored even when the only caller is cancelled right after the answer`() = blocking {
        var dialogs = 0
        lateinit var caller0: kotlinx.coroutines.Job
        val auth = AuthManager(
            tokenManager, verifier,
            showGrantDialog = { _, _ ->
                dialogs++
                // The person taps Allow, and before the dialog lambda returns the caller is gone: the shared
                // work is cancelled (the last waiter left) while the decision is still on its way back.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { caller0.cancelAndJoin() }
                GrantDecision.AllowDay
            },
            consentScope = scope,
        )
        val a = async(Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            auth.requestToken(request("app", "x"), caller)
        }
        caller0 = a
        a.start()
        a.join()
        waitUntil("token stored") { store.isNotEmpty() }

        val again = auth.requestToken(request("app", "x"), caller) as TokenResponse.Success
        assertEquals(store.single().token, again.token)
        assertEquals(1, dialogs)
    }

    @Test fun `close refuses queued requests, dismisses the visible one and accepts nothing new`() = blocking {
        val auth = manager()
        val a = async(Dispatchers.Default) { auth.requestToken(request("a", "x"), caller) }
        waitUntil("a on screen") { shown.size == 1 }
        val b = async(Dispatchers.Default) { auth.requestToken(request("b", "x"), caller) }
        settle()

        auth.close()

        assertEquals("unavailable", (b.await() as TokenResponse.Error).code)
        assertEquals("unavailable", (a.await() as TokenResponse.Error).code)
        waitUntil("a dismissed") { cancelledDialogs.contains("a:x") }
        assertEquals(listOf("a:x"), shown.toList(), "the queued request was never shown")
        assertTrue(store.isEmpty(), "nothing was granted")
        assertEquals("unavailable", (auth.requestToken(request("c", "x"), caller) as TokenResponse.Error).code)
        assertEquals(1, shown.size)
        auth.close() // idempotent
    }
}
