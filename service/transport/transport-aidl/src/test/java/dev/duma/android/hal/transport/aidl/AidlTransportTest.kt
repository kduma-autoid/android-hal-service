package dev.duma.android.hal.transport.aidl

import android.os.DeadObjectException
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AidlTransportTest {
    @Test
    fun reviewQueuedEventMustNotCrossTokenBoundary() = queuedScanAfterAuthentication("second")

    @Test
    fun `returning to the original token does not revive queued events`() =
        queuedScanAfterAuthentication("second", "first")

    @Test
    fun `refreshing the same token preserves queued events`() = queuedScanAfterAuthentication("first")

    private fun queuedScanAfterAuthentication(vararg tokens: String) {
        val h = Harness()
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val callback = object : FakeCallback() {
            override fun onEvent(name: String, data: HalPayload, source: String, sourceId: String?, buildVersionCode: Long) {
                entered.countDown()
                resume.await(15, TimeUnit.SECONDS)
                super.onEvent(name, data, source, sourceId, buildVersionCode)
            }
        }
        val (s, cb) = h.authenticated("first", callback)
        try {
            s.subscribeAndWait(cb, 2, "scanner.*")
            h.transport.pushEvent("scanner.scan", "1", "p")
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            h.transport.pushEvent("scanner.scan", "2", "p")
            h.handler.tokens["second"] = null
            var request = 3L
            for (token in tokens) {
                s.authenticate(request, token)
                assertTrue(cb.replyFor(request++).ok)
            }
            val changed = "second" in tokens
            assertEquals(if (changed) 0 else 1, s.subscriptionCount)
            if (changed) s.subscribeAndWait(cb, request, "scanner.*")
            h.transport.pushEvent("scanner.scan", "3", "p")
            resume.countDown()
            assertEquals("1", cb.event().data) // already sent before the switch
            if (!changed) assertEquals("2", cb.event().data)
            assertEquals("3", cb.event().data, "scan 2 must not cross an authorization boundary")
        } finally {
            resume.countDown()
            h.transport.stop()
        }
    }


    private fun waitUntil(timeoutMs: Long = 5_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) error("condition not met in ${timeoutMs}ms")
            Thread.sleep(5)
        }
    }

    @Test
    fun `reports protocol version 2 and captures the caller identity`() {
        val h = Harness()
        assertEquals(HalProtocol.VERSION, h.service.protocolVersion)
        val (s, _) = h.open()
        assertEquals("pkg.10001", s.caller.packageName)
        assertEquals("CERT10001", s.caller.certHash)
        assertEquals(10_001, s.caller.callingUid)
    }

    @Test
    fun `two sessions of the same uid are independent`() {
        val h = Harness()
        val (a, cbA) = h.authenticated("tokA")
        val (b, cbB) = h.authenticated("tokB")
        a.subscribeAndWait(cbA, 2, "scanner.*")
        b.subscribeAndWait(cbB, 2, "printer.*")

        h.transport.pushEvent("scanner.scan", """{"x":1}""", "p1")
        assertEquals("scanner.scan", cbA.event().name)
        cbB.assertNoEvent()

        a.execute(3, "m", null)
        assertEquals("tokA", cbA.replyFor(3).body!!.substringAfter("\"token\":\"").substringBefore("\""))
        b.execute(3, "m", null)
        assertEquals("tokB", cbB.replyFor(3).body!!.substringAfter("\"token\":\"").substringBefore("\""))
    }

    @Test
    fun `onEvent delivers the identity of the emitting implementation, or null and 0 when unknown`() {
        val h = Harness()
        val (a, cb) = h.authenticated("tok")
        a.subscribeAndWait(cb, 2, "scanner.*")

        h.transport.pushEvent("scanner.scan", "{}", "p1", "com.vendor/.Slot1", 42L)
        val known = cb.event()
        assertEquals("p1", known.source)
        assertEquals("com.vendor/.Slot1", known.sourceId)
        assertEquals(42L, known.buildVersionCode)

        h.transport.pushEvent("scanner.scan", "{}", "p1") // a caller that has no identity to give
        val unknown = cb.event()
        assertEquals(null, unknown.sourceId)
        assertEquals(0L, unknown.buildVersionCode)
    }

    @Test
    fun `authenticate relays the validation body and a failure clears the token`() {
        val h = Harness()
        h.handler.tokens["good"] = 4242L
        val (s, cb) = h.open()
        s.authenticate(1, "good")
        val ok = cb.replyFor(1)
        assertTrue(ok.ok)
        assertEquals("""{"authenticated":true,"expires_at":4242}""", ok.body)

        s.authenticate(2, "bad")
        assertEquals("unauthorized", cb.replyFor(2).code)
        assertNull(s.currentToken)
        s.execute(3, "m", null)
        assertEquals("unauthorized", cb.replyFor(3).code)
    }

    @Test
    fun `commands without a token are unauthorized`() {
        val h = Harness()
        val (s, cb) = h.open()
        s.execute(7, "system.ping", null)
        val r = cb.replyFor(7)
        assertFalse(r.ok)
        assertEquals("unauthorized", r.code)
    }

    @Test
    fun `a different token clears subscriptions, the same token keeps them`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t1")
        s.subscribeAndWait(cb, 2, "a.*")
        assertEquals(1, s.subscriptionCount)

        s.authenticate(3, "t1")
        assertTrue(cb.replyFor(3).ok)
        assertEquals(1, s.subscriptionCount)

        h.handler.tokens["t2"] = null
        s.authenticate(4, "t2")
        assertTrue(cb.replyFor(4).ok)
        assertEquals(0, s.subscriptionCount)
        h.transport.pushEvent("a.x", "{}", "p")
        cb.assertNoEvent()
    }

    @Test
    fun `denied subscribe records nothing`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        h.handler.subscribeResult = { _, _ -> CommandResult.forbidden("No permission to subscribe: a.x") }
        s.subscribe(2, arrayOf("a.x"))
        assertEquals("forbidden", cb.replyFor(2).code)
        assertEquals(0, s.subscriptionCount)
        h.transport.pushEvent("a.x", "{}", "p")
        cb.assertNoEvent()
    }

    @Test
    fun `subscribe passes proper names to the handler, unsubscribe removes`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        s.subscribeAndWait(cb, 2, "a.x", "b.y@src")
        assertEquals("t" to "a.x,b.y@src", h.handler.subscribeCalls.single())
        s.unsubscribe(3, arrayOf("a.x"))
        assertTrue(cb.replyFor(3).ok)
        assertEquals(1, s.subscriptionCount)
        h.transport.pushEvent("a.x", "{}", "p")
        cb.assertNoEvent()
        h.transport.pushEvent("b.y", "{}", "src")
        assertEquals("b.y", cb.event().name)
    }

    @Test
    fun `source patterns are honoured`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        s.subscribeAndWait(cb, 2, "x.*@good")
        h.transport.pushEvent("x.a", "{}", "bad")
        cb.assertNoEvent()
        h.transport.pushEvent("x.a", "{}", "good")
        assertEquals("good", cb.event().source)
    }

    @Test
    fun `revocation stops events and invalidates the session once`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        val (s2, cb2) = h.authenticated("other")
        s.subscribeAndWait(cb, 2, "a.*")
        s2.subscribeAndWait(cb2, 2, "a.*")

        h.handler.fire("t", "token_revoked")
        assertEquals("token_revoked", cb.invalidation())
        assertNull(s.currentToken)
        assertEquals(0, s.subscriptionCount)

        h.transport.pushEvent("a.x", "{}", "p")
        assertEquals("a.x", cb2.event().name)
        cb.assertNoEvent()

        h.handler.fire("t", "token_revoked")
        cb.assertNoInvalidation()
        cb2.assertNoInvalidation()
        s.execute(5, "m", null)
        assertEquals("unauthorized", cb.replyFor(5).code)
    }

    @Test
    fun `an expired token stops events and invalidates with token_expired`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t", expiresAt = h.now + 1_000)
        s.subscribeAndWait(cb, 2, "a.*")
        h.transport.pushEvent("a.x", "{}", "p")
        assertEquals("a.x", cb.event().name)

        h.now += 2_000
        h.transport.pushEvent("a.x", "{}", "p")
        assertEquals("token_expired", cb.invalidation())
        cb.assertNoEvent()
        assertEquals(0, s.subscriptionCount)
    }

    @Test
    fun `authenticate then subscribe sent back to back are processed in order`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 150
        val (s, cb) = h.open()
        s.authenticate(1, "t")
        s.subscribe(2, arrayOf("a.*"))
        s.unsubscribe(3, arrayOf("zzz"))
        assertTrue(cb.replyFor(2).ok)
        assertEquals(listOf(1L, 2L, 3L), (1L..3L).map { cb.replyFor(it).requestId })
        assertEquals(listOf(1L, 2L, 3L), cb.allReplies.map { it.requestId })
        assertEquals(1, s.subscriptionCount)
    }

    @Test
    fun `commands run concurrently`() {
        val h = Harness()
        val gate = CompletableDeferred<Unit>()
        h.handler.execute = { _, method, _ ->
            if (method == "slow") gate.await()
            CommandResult.Success("""{"m":"$method"}""")
        }
        val (s, cb) = h.authenticated("t")
        s.execute(10, "slow", null)
        s.execute(11, "fast", null)
        assertEquals("""{"m":"fast"}""", cb.replyFor(11).body)
        assertTrue(cb.allReplies.none { it.requestId == 10L })
        gate.complete(Unit)
        assertEquals("""{"m":"slow"}""", cb.replyFor(10).body)
    }

    @Test
    fun `interface provider travels in the reply`() {
        val h = Harness()
        h.handler.execute = { _, _, _ -> CommandResult.Success("""{"ok":1}""", provider = "printer.x").withSourceId("com.vendor/.Printer") }
        val (s, cb) = h.authenticated("t")
        s.execute(2, "printer.print", null)
        val reply = cb.replyFor(2)
        assertEquals("printer.x", reply.provider)
        assertEquals("com.vendor/.Printer", reply.sourceId)
    }

    @Test
    fun `cancel replies cancelled exactly once and drops a late result`() {
        val h = Harness()
        val gate = CompletableDeferred<Unit>()
        val finished = CountDownLatch(1)
        val started = CountDownLatch(1)
        h.handler.execute = { _, _, _ ->
            started.countDown()
            // Ignores cancellation on purpose: the result arrives after the cancel.
            withContext(NonCancellable) { gate.await() }
            finished.countDown()
            CommandResult.Success("""{"late":true}""")
        }
        val (s, cb) = h.authenticated("t")
        s.execute(5, "m", null)
        waitUntil { s.pendingRequestCount == 1 }
        // "Registered" is not "running": a cancel that beats the handler's start cancels the job before it ever runs
        // (correct, but then there is no late result to drop). Wait for the handler so the test is about the late result.
        assertTrue(started.await(5, TimeUnit.SECONDS))
        s.cancel(5)
        val r = cb.replyFor(5)
        assertFalse(r.ok)
        assertEquals(HalProtocol.ERROR_CANCELLED, r.code)

        gate.complete(Unit)
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        waitUntil { s.pendingRequestCount == 0 }
        // The late result has been produced; give it ample time to (wrongly) arrive, polling instead of one sleep.
        val until = System.currentTimeMillis() + 400
        while (System.currentTimeMillis() < until) {
            assertEquals(1, cb.allReplies.count { it.requestId == 5L }, "a late result must be dropped")
            Thread.sleep(20)
        }
        // cancelling something finished/unknown is a no-op
        s.cancel(5)
        s.cancel(999)
        Thread.sleep(50)
        assertEquals(1, cb.allReplies.size - 1 /* authenticate */)
    }

    @Test
    fun `cancel before the handler starts replies cancelled once and never runs the handler`() {
        val h = Harness()
        val handlerRan = java.util.concurrent.atomic.AtomicBoolean(false)
        h.handler.execute = { _, _, _ -> handlerRan.set(true); CommandResult.Success("{}") }
        val (s, cb) = h.authenticated("t")
        // Hold the control queue so the request cannot reach the handler: it waits for an earlier control op.
        h.handler.validateDelayMs = 600
        s.authenticate(3, "t")
        s.execute(5, "m", null)
        s.cancel(5)
        val r = cb.replyFor(5)
        assertEquals(HalProtocol.ERROR_CANCELLED, r.code)
        waitUntil { s.pendingRequestCount == 0 || cb.allReplies.any { it.requestId == 3L } }
        Thread.sleep(800)
        assertEquals(1, cb.allReplies.count { it.requestId == 5L })
        assertEquals(0, s.pendingRequestCount)
        assertFalse(handlerRan.get(), "the handler body must not have run")
    }

    @Test
    fun `a result that wins the race is not followed by cancelled`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        s.execute(5, "m", null)
        assertTrue(cb.replyFor(5).ok)
        s.cancel(5)
        Thread.sleep(100)
        assertEquals(1, cb.allReplies.count { it.requestId == 5L })
    }

    @Test
    fun `duplicate request id is ignored and the original gets exactly one reply`() {
        val h = Harness()
        val gate = CompletableDeferred<Unit>()
        h.handler.execute = { _, _, _ -> gate.await(); CommandResult.Success("""{"first":1}""") }
        val (s, cb) = h.authenticated("t")
        s.execute(5, "m", null)
        waitUntil { s.pendingRequestCount == 1 }
        s.execute(5, "m", null) // duplicate of a command
        s.subscribe(5, arrayOf("a.*")) // duplicate id on a control op
        Thread.sleep(150)
        assertTrue(cb.allReplies.none { it.requestId == 5L }, "no reply for the duplicate")
        gate.complete(Unit)
        assertEquals("""{"first":1}""", cb.replyFor(5).body)
        Thread.sleep(100)
        assertEquals(1, cb.allReplies.count { it.requestId == 5L })
    }

    @Test
    fun `a command sent right after authenticate sees the token however slow validation is`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 300
        val (s, cb) = h.open()
        s.authenticate(1, "t")
        s.execute(2, "m", null)
        s.execute(3, "m", null)
        assertTrue(cb.replyFor(1).ok)
        assertTrue(cb.replyFor(2).ok, "execute must not race ahead of authenticate")
        assertTrue(cb.replyFor(3).ok)
    }

    @Test
    fun `a command sent after a failing authenticate is unauthorized, not run with the old token`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        h.handler.validateDelayMs = 200
        s.authenticate(2, "bad")
        s.execute(3, "m", null)
        assertEquals("unauthorized", cb.replyFor(3).code)
    }

    @Test
    fun `commands past the in-flight cap are answered busy, the rest still reply once`() {
        val h = Harness(maxInFlight = 2)
        val gate = CompletableDeferred<Unit>()
        h.handler.execute = { _, _, _ -> gate.await(); CommandResult.Success("{}") }
        val (s, cb) = h.authenticated("t")
        s.execute(10, "m", null)
        s.execute(11, "m", null)
        s.execute(12, "m", null)
        assertEquals("busy", cb.replyFor(12).code)
        s.requestToken(13, HalPayload.of("""{"clientId":"c"}"""))
        assertEquals("busy", cb.replyFor(13).code)
        gate.complete(Unit)
        assertTrue(cb.replyFor(10).ok)
        assertTrue(cb.replyFor(11).ok)
        waitUntil { s.pendingRequestCount == 0 }
        s.execute(14, "m", null) // capacity is released
        assertTrue(cb.replyFor(14).ok)
    }

    @Test
    fun `a request cancelled while waiting for authenticate replies cancelled once`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 400
        val (s, cb) = h.open()
        s.authenticate(1, "t")
        s.execute(2, "m", null)
        s.cancel(2)
        assertEquals(HalProtocol.ERROR_CANCELLED, cb.replyFor(2).code)
        assertTrue(cb.replyFor(1).ok)
        Thread.sleep(150)
        assertEquals(1, cb.allReplies.count { it.requestId == 2L })
    }

    @Test
    fun `a failing control handler still answers and releases the request`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        h.handler.subscribeResult = { _, _ -> throw IllegalStateException("boom") }
        s.subscribe(2, arrayOf("a.*"))
        assertEquals("internal_error", cb.replyFor(2).code)
        waitUntil { s.pendingRequestCount == 0 }
    }

    @Test
    fun `result size is measured in UTF-8 bytes`() {
        assertTrue(AidlSession.utf8Exceeds("ż".repeat(60), 100)) // 60 chars, 120 bytes
        assertFalse(AidlSession.utf8Exceeds("ż".repeat(50), 100))
        assertFalse(AidlSession.utf8Exceeds(null, 1))
        val h = Harness(maxPayloadBytes = 100)
        h.handler.execute = { _, _, _ -> CommandResult.Success("ż".repeat(60)) }
        val (s, cb) = h.authenticated("t")
        s.execute(2, "m", null)
        assertEquals(HalProtocol.ERROR_PAYLOAD_TOO_LARGE, cb.replyFor(2).code)
    }

    @Test
    fun `service stop answers every waiting request once, control ops included`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 60_000
        h.handler.execute = { _, _, _ -> CompletableDeferred<Unit>().await(); CommandResult.Success() }
        val (s, cb) = h.open()
        s.authenticate(1, "t") // running (stuck in validation)
        s.subscribe(2, arrayOf("a.*")) // queued
        s.unsubscribe(3, arrayOf("a.*")) // queued
        s.execute(4, "m", null) // waiting for the control ops
        waitUntil { s.pendingRequestCount == 4 }

        h.transport.stop()

        for (id in 1L..4L) assertEquals(HalProtocol.ERROR_SESSION_CLOSED, cb.replyFor(id).code, "request $id")
        assertEquals(HalProtocol.INVALIDATED_SERVICE_STOPPING, cb.invalidation())
        Thread.sleep(150)
        for (id in 1L..4L) assertEquals(1, cb.allReplies.count { it.requestId == id }, "request $id exactly once")
        assertEquals(0, s.pendingRequestCount)
    }

    @Test
    fun `service stop keeps the handler until the sessions are closed`() {
        // A control op that starts while stop() is under way must still see the handler, so shutdown
        // (not "unavailable") is what answers it. Deterministic: the op is sent from inside stop().
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 60_000
        val validating = CountDownLatch(1)
        h.handler.onValidateStart = { validating.countDown() }
        val (s, cb) = h.open()
        h.handler.onSubscriptionClose = {
            s.authenticate(1, "t")
            waitUntil { validating.count == 0L || cb.allReplies.isNotEmpty() }
        }

        h.transport.stop()

        assertEquals(HalProtocol.ERROR_SESSION_CLOSED, cb.replyFor(1).code)
        assertEquals(1, cb.allReplies.size)
        assertEquals(0, s.pendingRequestCount)
    }

    @Test
    fun `client close sends nothing even for waiting control ops`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 60_000
        val (s, cb) = h.open()
        s.authenticate(1, "t")
        s.subscribe(2, arrayOf("a.*"))
        waitUntil { s.pendingRequestCount == 2 }
        s.close()
        Thread.sleep(150)
        assertTrue(cb.allReplies.isEmpty())
        cb.assertNoInvalidation(50)
        assertEquals(0, s.pendingRequestCount)
    }

    @Test
    fun `concurrent openSession respects the per-uid cap`() {
        val h = Harness(maxSessionsPerUid = 5)
        val ok = java.util.concurrent.atomic.AtomicInteger()
        val go = CountDownLatch(1)
        val threads = (1..20).map {
            Thread {
                go.await()
                try { h.service.openSession(FakeCallback()); ok.incrementAndGet() } catch (_: IllegalStateException) {}
            }.also { it.start() }
        }
        go.countDown()
        threads.forEach { it.join(5_000) }
        assertEquals(5, ok.get())
        assertEquals(5, h.transport.sessionCount)
    }

    @Test
    fun `no session survives a stop racing with openSession`() {
        repeat(20) {
            val h = Harness()
            val go = CountDownLatch(1)
            val openers = (1..4).map {
                Thread {
                    go.await()
                    repeat(20) { try { h.service.openSession(FakeCallback()) } catch (_: IllegalStateException) {} }
                }.also { it.start() }
            }
            go.countDown()
            h.transport.stop()
            openers.forEach { it.join(5_000) }
            assertEquals(0, h.transport.sessionCount)
            assertFailsWith<IllegalStateException> { h.service.openSession(FakeCallback()) }
        }
    }

    /** A callback whose death-recipient handling the test controls. Records what the transport did to it. */
    private open class LinkingCallback(private val h: Harness) : FakeCallback() {
        @Volatile var recipient: android.os.IBinder.DeathRecipient? = null
        val unlinked = java.util.concurrent.atomic.AtomicInteger()

        /** The sessions counted while linking: with register-before-link the new one is among them. */
        @Volatile var duringLink: List<AidlSession> = emptyList()

        override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) {
            duringLink = h.transport.sessionsSnapshot()
            this.recipient = recipient
        }

        override fun unlinkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int): Boolean {
            unlinked.incrementAndGet()
            return true
        }
    }

    private fun assertSlotFree(h: Harness) {
        assertEquals(0, h.transport.sessionCount)
        val (s, _) = h.open() // maxSessionsPerUid = 1: only works when no slot is held
        assertEquals(1, h.transport.sessionCount)
        s.close()
        assertEquals(0, h.transport.sessionCount)
    }

    private fun assertCreatedSessionReleased(cb: LinkingCallback) {
        val created = cb.duringLink.single()
        assertTrue(created.isClosed)
        assertFalse(created.isScopeActive)
    }

    @Test
    fun `a callback that dies while it is being linked never holds a session slot`() {
        val h = Harness(maxSessionsPerUid = 1)
        val cb = object : LinkingCallback(h) {
            override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) {
                super.linkToDeath(recipient, flags)
                recipient.binderDied() // the death notification overtakes the registration
            }
        }
        assertFailsWith<IllegalStateException> { h.open(cb) }
        assertCreatedSessionReleased(cb)
        assertSlotFree(h)
    }

    @Test
    fun `an already dead callback is rejected and holds no slot`() {
        val h = Harness(maxSessionsPerUid = 1)
        val cb = object : LinkingCallback(h) {
            override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) {
                super.linkToDeath(recipient, flags)
                throw DeadObjectException()
            }
        }
        assertFailsWith<IllegalStateException> { h.open(cb) }
        assertCreatedSessionReleased(cb)
        assertSlotFree(h)
    }

    @Test
    fun `a failing linkToDeath is rethrown and the session it created is released`() {
        val h = Harness(maxSessionsPerUid = 1)
        val cb = object : LinkingCallback(h) {
            override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) {
                super.linkToDeath(recipient, flags)
                throw SecurityException("denied")
            }
        }
        assertFailsWith<SecurityException> { h.open(cb) }
        assertCreatedSessionReleased(cb)
        assertSlotFree(h)
    }

    @Test
    fun `a callback without a binder is rejected and its session released`() {
        val h = Harness(maxSessionsPerUid = 1)
        var duringLink: List<AidlSession> = emptyList()
        val cb = object : FakeCallback() {
            override fun asBinder(): android.os.IBinder? {
                duringLink = h.transport.sessionsSnapshot()
                return null
            }
        }
        assertFailsWith<NullPointerException> { h.service.openSession(cb) }
        val created = duringLink.single()
        assertTrue(created.isClosed)
        assertFalse(created.isScopeActive)
        assertSlotFree(h)
    }

    @Test
    fun `a death after a normal open frees the slot`() {
        val h = Harness(maxSessionsPerUid = 1)
        val cb = LinkingCallback(h)
        val (s, _) = h.open(cb)
        assertEquals(1, h.transport.sessionCount)
        assertFailsWith<IllegalStateException> { h.open() }

        cb.recipient!!.binderDied() // as the binder driver does on the callback's death
        assertTrue(s.isClosed)
        assertFalse(s.isScopeActive)
        assertSlotFree(h)
    }

    @Test
    fun `stop unlinks every session and empties the set`() {
        val h = Harness()
        val callbacks = (1..3).map { LinkingCallback(h) }
        val sessions = callbacks.map { h.open(it).first }
        assertEquals(3, h.transport.sessionCount)

        h.transport.stop()
        assertEquals(0, h.transport.sessionCount)
        assertTrue(sessions.all { it.isClosed && !it.isScopeActive })
        assertTrue(callbacks.all { it.unlinked.get() == 1 })
        callbacks.forEach { assertEquals(HalProtocol.INVALIDATED_SERVICE_STOPPING, it.invalidation()) }
    }

    @Test
    fun `a shutdown whose step throws still releases the session slot`() {
        class Boom : Error("boom")
        val h = Harness(maxSessionsPerUid = 1)
        val cb = object : LinkingCallback(h) {
            override fun onSessionInvalidated(reason: String) {
                throw Boom()
            }
        }
        val (s, _) = h.open(cb)
        assertEquals(1, h.transport.sessionCount)

        assertFailsWith<Boom> { s.shutdown(HalProtocol.INVALIDATED_SERVICE_STOPPING) }
        assertTrue(s.isClosed)
        assertSlotFree(h)
    }

    @Test
    fun `close cancels running jobs and drops the session`() {
        val h = Harness()
        val cancelled = CountDownLatch(2)
        val started = CountDownLatch(2)
        h.handler.execute = { _, _, _ ->
            started.countDown()
            try {
                CompletableDeferred<Unit>().await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled.countDown()
                throw e
            }
            CommandResult.Success()
        }
        val (s, cb) = h.authenticated("t")
        s.subscribeAndWait(cb, 2, "a.*")
        s.execute(3, "m", null)
        s.execute(4, "m", null)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertEquals(1, h.transport.sessionCount)

        s.close()
        assertTrue(cancelled.await(5, TimeUnit.SECONDS))
        waitUntil { s.pendingRequestCount == 0 }
        assertTrue(s.isClosed)
        assertFalse(s.isScopeActive)
        assertEquals(0, h.transport.sessionCount)
        assertEquals(0, s.subscriptionCount)
        // no replies for the cancelled requests, no invalidation for a client-initiated close
        Thread.sleep(100)
        assertTrue(cb.allReplies.none { it.requestId >= 3 })
        cb.assertNoInvalidation(50)
        h.transport.pushEvent("a.x", "{}", "p")
        cb.assertNoEvent(50)
    }

    @Test
    fun `callback death cleans the session up`() {
        val h = Harness()
        val (s, _) = h.authenticated("t")
        h.handler.execute = { _, _, _ -> CompletableDeferred<Unit>().await(); CommandResult.Success() }
        s.execute(3, "m", null)
        waitUntil { s.pendingRequestCount == 1 }
        s.onClientDied()
        waitUntil { s.pendingRequestCount == 0 && !s.isScopeActive }
        assertEquals(0, h.transport.sessionCount)
    }

    @Test
    fun `a dead callback while replying closes the session`() {
        val h = Harness()
        h.handler.tokens["t"] = null
        val dead = object : FakeCallback() {
            override fun onResult(requestId: Long, response: HalResponse) = throw DeadObjectException()
        }
        val (s, _) = h.open(dead)
        s.authenticate(1, "t")
        waitUntil { s.isClosed && h.transport.sessionCount == 0 }
    }

    @Test
    fun `session calls from another uid are ignored`() {
        val h = Harness()
        val (s, cb) = h.authenticated("t")
        h.uid = 20_002
        s.execute(5, "m", null)
        s.subscribe(6, arrayOf("a.*"))
        s.authenticate(7, "t")
        s.cancel(5)
        s.close()
        Thread.sleep(150)
        assertTrue(cb.allReplies.none { it.requestId in 5L..7L })
        assertFalse(s.isClosed)
        h.uid = 10_001
        s.execute(8, "m", null)
        assertTrue(cb.replyFor(8).ok)
    }

    @Test
    fun `large params, result and event travel through streamed payloads`() {
        val h = Harness()
        val bigParams = """{"d":"${"x".repeat(300_000)}"}"""
        val bigResult = """{"r":"${"y".repeat(400_000)}"}"""
        h.handler.execute = { _, _, params ->
            assertEquals(bigParams, params)
            CommandResult.Success(bigResult)
        }
        val (s, cb) = h.authenticated("t")
        s.subscribeAndWait(cb, 2, "big.*")

        val payload = transferred(bigParams)
        assertTrue(payload.isStreamed)
        s.execute(3, "m", payload)
        val reply = cb.replyFor(3)
        assertEquals(bigResult, reply.body, "ok=${reply.ok} code=${reply.code} ${reply.message}")

        val bigEvent = """{"e":"${"z".repeat(200_000)}"}"""
        h.transport.pushEvent("big.one", bigEvent, "p")
        assertEquals(bigEvent, cb.event().data)
    }

    @Test
    fun `a streamed event is built per session`() {
        // A streamed payload has one reader, so every recipient must get its own instance. (Identity is
        // checked instead of reading both: Robolectric's pipe shadow cannot serve two readers at once.)
        class Capturing : FakeCallback() {
            val payloads = java.util.concurrent.LinkedBlockingQueue<HalPayload>()
            override fun onEvent(name: String, data: HalPayload, source: String, sourceId: String?, buildVersionCode: Long) {
                payloads.add(data)
                events.add(EventRecord(name, null, source, sourceId, buildVersionCode))
            }
        }
        val h = Harness()
        val capA = Capturing()
        val capB = Capturing()
        val (a, _) = h.authenticated("a", capA)
        val (b, _) = h.authenticated("b", capB)
        a.subscribeAndWait(capA, 2, "big.*")
        b.subscribeAndWait(capB, 2, "big.*")
        val bigEvent = """{"e":"${"z".repeat(150_000)}"}"""
        h.transport.pushEvent("big.one", bigEvent, "p")
        capA.event(); capB.event()
        val pa = capA.payloads.poll(5, TimeUnit.SECONDS)!!
        val pb = capB.payloads.poll(5, TimeUnit.SECONDS)!!
        assertTrue(pa.isStreamed && pb.isStreamed)
        assertTrue(pa !== pb)
        assertEquals(bigEvent.toByteArray().size.toLong(), pa.byteLength)
    }

    @Test
    fun `an oversized incoming payload is answered with payload_too_large`() {
        val h = Harness(maxPayloadBytes = 100_000)
        var called = false
        h.handler.execute = { _, _, _ -> called = true; CommandResult.Success() }
        val (s, cb) = h.authenticated("t")
        s.execute(3, "m", transferred("""{"d":"${"x".repeat(200_000)}"}"""))
        val r = cb.replyFor(3)
        assertEquals(HalProtocol.ERROR_PAYLOAD_TOO_LARGE, r.code, r.message)
        assertFalse(called)
    }

    @Test
    fun `requestToken is concurrent and takes a payload`() {
        val h = Harness()
        val (s, cb) = h.open()
        s.requestToken(4, HalPayload.of("""{"clientId":"c"}"""))
        assertTrue(cb.replyFor(4).body!!.contains("issued"))
        assertEquals("pkg.10001", h.handler.contexts.single().packageName)
        s.requestToken(5, null)
        assertEquals("bad_request", cb.replyFor(5).code)
    }

    @Test
    fun `a slow client does not stall others and its queue is bounded drop-oldest`() {
        val h = Harness(eventQueueCapacity = 8)
        val release = CountDownLatch(1)
        val slow = object : FakeCallback() {
            override fun onEvent(name: String, data: HalPayload, source: String, sourceId: String?, buildVersionCode: Long) {
                release.await(10, TimeUnit.SECONDS)
                super.onEvent(name, data, source, sourceId, buildVersionCode)
            }
        }
        val (a, cbA) = h.authenticated("slow", slow)
        val (b, cbB) = h.authenticated("fast")
        a.subscribeAndWait(slow, 2, "e.*")
        b.subscribeAndWait(cbB, 2, "e.*")

        val start = System.nanoTime()
        for (i in 1..200) h.transport.pushEvent("e.n", """{"i":$i}""", "p")
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2_000, "pushEvent must not block")
        // the fast session got them all, in order
        // The fast session's queue is bounded too, so a burst may shed its oldest events; what matters is
        // that it is not held up by the slow one and still gets the newest.
        while (cbB.event().data != """{"i":200}""") { /* drain */ }

        release.countDown()
        val got = ArrayList<String?>()
        while (true) got.add(slow.events.poll(500, TimeUnit.MILLISECONDS)?.data ?: break)
        assertTrue(got.size <= 8 + 2, "queue must be bounded, got ${got.size}")
        assertEquals("""{"i":200}""", got.last(), "newest events survive")
    }

    @Test
    fun `stop invalidates sessions with service_stopping and answers pending requests`() {
        val h = Harness()
        h.handler.execute = { _, _, _ -> CompletableDeferred<Unit>().await(); CommandResult.Success() }
        val (s, cb) = h.authenticated("t")
        s.execute(9, "m", null)
        waitUntil { s.pendingRequestCount == 1 }
        h.transport.stop()
        assertEquals(HalProtocol.INVALIDATED_SERVICE_STOPPING, cb.invalidation())
        assertEquals(HalProtocol.ERROR_SESSION_CLOSED, cb.replyFor(9).code)
        assertTrue(s.isClosed)
        assertEquals(0, h.transport.sessionCount)
        assertEquals(0, h.handler.listenerCount)
        h.transport.stop() // idempotent (registry stops it as command and as event transport)
        assertFailsWith<IllegalStateException> { h.service.openSession(FakeCallback()) }
    }

    @Test
    fun `per-uid session limit`() {
        val h = Harness()
        repeat(64) { h.open() }
        assertFailsWith<IllegalStateException> { h.open() }
        h.uid = 20_002
        h.open()
    }

    @Test
    fun `stuck control handler times out instead of wedging the queue`() {
        val h = Harness(controlTimeoutMs = 200)
        h.handler.tokens["t"] = null
        h.handler.validateDelayMs = 60_000
        val (s, cb) = h.open()
        s.authenticate(1, "t")
        assertEquals("timeout", cb.replyFor(1).code)
        h.handler.validateDelayMs = 0
        s.authenticate(2, "t")
        assertTrue(cb.replyFor(2).ok)
    }
}
