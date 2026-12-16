package dev.duma.android.hal.service.auth

import dev.duma.android.hal.transport.core.CallerContext
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The access request log is written where [AuthManager] resolves a request that needed a person. */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthManagerRequestLogTest {
    private class FakeDao : AccessRequestDao {
        val rows = mutableListOf<AccessRequestEntity>()
        var beforeInsert: suspend () -> Unit = {}
        override suspend fun insert(entity: AccessRequestEntity): Long { beforeInsert(); rows += entity.copy(id = rows.size + 1L); return rows.size.toLong() }
        override fun observeAll() = MutableStateFlow(rows.toList())
        override suspend fun getAll() = rows.toList()
        override suspend fun getRecent(limit: Int) = rows.takeLast(limit).reversed()
        override fun observeNotShownSince(since: Long) = MutableStateFlow(0)
        override suspend fun countNotShownSince(since: Long) = 0
        override suspend fun deleteOlderThan(cutoff: Long) {}
        override suspend fun trimTo(keep: Int) {}
    }

    private val dao = FakeDao()
    private val tokenManager = mockk<TokenManager>()
    private val verifier = mockk<ServiceKeyVerifier>()
    private var channel = GrantChannel.Overlay
    private var time = 5_000L
    private val caller = CallerContext(transport = "http", packageName = "com.acme", origin = null)
    private val token = TokenEntity(1, "secret-token", "app", "android", "printer", "user", 0, null, "com.acme", null, null)

    /** Consent work runs here; tests that observe cancellation point it at the test scheduler. */
    private var consentScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun manager(dialog: suspend (CallerContext, TokenRequest) -> GrantDecision) = AuthManager(
        tokenManager, verifier,
        showGrantDialog = dialog,
        requestLog = AccessRequestLog(dao) { time },
        grantChannel = { channel },
        clock = { time },
        consentScope = consentScope,
    )

    private fun noExisting() {
        coEvery { tokenManager.findExistingToken(any(), any(), any(), any(), any(), any()) } returns null
        coEvery { tokenManager.findOrCreateToken(any(), any(), any(), any(), any(), any(), any()) } returns token
    }

    private val request = TokenRequest(serviceKey = null, clientId = "app", requestedPermissions = listOf("printer.print", "scale.read"))

    @Test fun `each answer is recorded with its decision`() = runTest {
        noExisting()
        val cases = listOf(
            GrantDecision.AllowPermanent to AccessDecision.AllowedAlways,
            GrantDecision.AllowDay to AccessDecision.AllowedToday,
            GrantDecision.Deny to AccessDecision.Denied,
            GrantDecision.Timeout to AccessDecision.TimedOut,
        )
        for ((decision, expected) in cases) {
            manager { _, _ -> time += 3_000; decision }.requestToken(request, caller)
            assertEquals(expected, dao.rows.last().decisionEnum)
        }
        val e = dao.rows.first()
        assertEquals("app", e.clientId)
        assertEquals("com.acme", e.packageName)
        assertEquals("printer.print,scale.read", e.permissions)
        assertEquals(3_000, e.waitedMs)
        assertEquals(GrantChannel.Overlay, e.channelEnum)
    }

    @Test fun `a timeout when nothing could be shown is recorded as not shown`() = runTest {
        noExisting()
        channel = GrantChannel.None
        manager { _, _ -> GrantDecision.Timeout }.requestToken(request, caller)
        assertEquals(AccessDecision.NotShown, dao.rows.single().decisionEnum)
        assertEquals(GrantChannel.None, dao.rows.single().channelEnum)
    }

    @Test fun `the channel is the one asked once the request resolved`() = runTest {
        noExisting()
        val m = manager { _, _ -> channel = GrantChannel.Activity; GrantDecision.Deny }
        m.requestToken(request, caller)
        assertEquals(GrantChannel.Activity, dao.rows.single().channelEnum)
    }

    @Test fun `a client that goes away is recorded as cancelled`() = runTest(UnconfinedTestDispatcher()) {
        consentScope = backgroundScope
        noExisting()
        val never = CompletableDeferred<GrantDecision>()
        val job = async { manager { _, _ -> never.await() }.requestToken(request, caller) }
        job.cancelAndJoin()
        assertEquals(AccessDecision.Cancelled, dao.rows.single().decisionEnum)
    }

    @Test fun `an answer is still recorded when the client cancels right after it`() = runTest(UnconfinedTestDispatcher()) {
        consentScope = backgroundScope
        noExisting()
        dao.beforeInsert = { kotlinx.coroutines.yield() } // a suspension point where a cancelled caller would stop
        lateinit var job: kotlinx.coroutines.Job
        val m = AuthManager(
            tokenManager, verifier,
            showGrantDialog = { _, _ -> GrantDecision.Deny },
            requestLog = AccessRequestLog(dao) { time },
            grantChannel = { job.cancel(); channel },
            clock = { time },
            consentScope = consentScope,
        )
        job = async(start = kotlinx.coroutines.CoroutineStart.LAZY) { m.requestToken(request, caller) }
        job.start()
        job.join()
        assertEquals(AccessDecision.Denied, dao.rows.single().decisionEnum)
    }

    @Test fun `requests answered by an existing token or a service key are not logged`() = runTest {
        coEvery { tokenManager.findExistingToken(any(), any(), any(), any(), any(), any()) } returns token
        var asked = false
        manager { _, _ -> asked = true; GrantDecision.Deny }.requestToken(request, caller)

        every { verifier.verify(any(), any(), any()) } returns VerificationResult.Error(ServiceKeyError.INVALID_SIGNATURE)
        manager { _, _ -> asked = true; GrantDecision.Deny }.requestToken(TokenRequest(serviceKey = "jwt", clientId = "app"), caller)

        assertTrue(!asked)
        assertTrue(dao.rows.isEmpty())
    }

    @Test fun `no secrets reach the log`() = runTest {
        noExisting()
        manager { _, _ -> GrantDecision.AllowPermanent }.requestToken(request, caller)
        val dump = dao.rows.single().toString()
        assertTrue("secret-token" !in dump)
    }
}
