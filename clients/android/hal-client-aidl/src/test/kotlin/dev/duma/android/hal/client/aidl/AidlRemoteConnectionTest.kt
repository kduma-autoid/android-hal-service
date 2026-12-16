@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.aidl

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import android.os.RemoteException
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.core.BackgroundStartRestrictedException
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalCancelledException
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.PayloadTooLargeException
import dev.duma.android.hal.client.core.ProtocolMismatchException
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AidlRemoteConnectionTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val pkg = "dev.duma.android.hal.service"
    private val component = ComponentName(pkg, "$pkg.service.HalService")
    private val service = FakeHalService()
    private val config = HalClientConfig(clientId = "test", maxReconnectDelayMs = 4_000)

    private fun install() {
        shadowOf(app.packageManager).addServiceIfNotPresent(component)
        shadowOf(app.packageManager).addIntentFilterForService(component, IntentFilter("dev.duma.hal.HAL_SERVICE"))
        shadowOf(app).setComponentNameAndServiceForBindService(component, service)
    }

    private fun TestScope.connection(config: HalClientConfig = this@AidlRemoteConnectionTest.config): AidlRemoteConnection {
        service.clock = { testScheduler.currentTime }
        return AidlRemoteConnection(
            app, config,
            scope = backgroundScope,
            sessionDispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    /** Runs pending main-looper work (ServiceConnection callbacks, broadcasts) and the test dispatcher until quiet. */
    private fun TestScope.settle() {
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
        }
    }

    private suspend fun TestScope.connected(conn: AidlRemoteConnection): RemoteSession {
        val d = async { conn.connect() }
        settle()
        return d.await()
    }

    /** The ServiceConnection the connection bound with, to simulate platform callbacks. */
    private fun boundConnection() = shadowOf(app).boundServiceConnections.last()

    @Test
    fun `not installed fails with HalNotInstalledException and is unavailable`() = runTest {
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is HalNotInstalledException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        assertNull(conn.sessions.value)
    }

    @Test
    fun `protocol mismatch is reported once and does not loop`() = runTest {
        install()
        service.version = 1
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ProtocolMismatchException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        advanceTimeBy(120_000); settle()
        assertEquals(1, service.handshakes.get())
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        assertTrue(service.sessions.isEmpty())
    }

    @Test
    fun `binder of another interface (v1 HAL) is a terminal protocol mismatch`() = runTest {
        install()
        val v1 = object : android.os.Binder() {
            override fun getInterfaceDescriptor() = "dev.duma.android.hal.transport.aidl.IHalService"
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean {
                data.enforceInterface("dev.duma.android.hal.transport.aidl.IHalService"); return true
            }
        }
        shadowOf(app).setComponentNameAndServiceForBindService(component, v1)
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        val e = d.await().exceptionOrNull()
        assertTrue(e is ProtocolMismatchException, "was $e")
        assertTrue(e.message!!.contains("too old"))
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        advanceTimeBy(120_000); settle()
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty(), "no rebind attempts")
        assertEquals(0, service.handshakes.get())
    }

    @Test
    fun `SecurityException from getProtocolVersion is a terminal protocol mismatch`() = runTest {
        install()
        // Same descriptor as IHalService, but the transaction is rejected the way a v1 stub's enforceInterface does.
        val odd = object : android.os.Binder() {
            override fun getInterfaceDescriptor() = dev.duma.android.hal.client.contract.IHalService.DESCRIPTOR
            override fun queryLocalInterface(descriptor: String): android.os.IInterface? = null
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean =
                throw SecurityException("Binder invocation to an incorrect interface")
        }
        shadowOf(app).setComponentNameAndServiceForBindService(component, odd)
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ProtocolMismatchException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        advanceTimeBy(120_000); settle()
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty(), "no rebind attempts")
    }

    @Test
    fun `connect binds opens a session and is idempotent`() = runTest {
        install()
        val conn = connection()
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
        val d = async { conn.connect() }
        runCurrent()
        assertEquals(ConnectionState.CONNECTING, conn.state.value)
        settle()
        val s = d.await()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        assertSame(s, conn.sessions.value)
        assertSame(s, conn.connect())
        assertEquals(1, service.sessions.size)
        assertEquals(1, shadowOf(app).boundServiceConnections.size)
    }

    @Test
    fun `concurrent connect calls share one attempt`() = runTest {
        install()
        val conn = connection()
        val a = async { conn.connect() }
        val b = async { conn.connect() }
        settle()
        assertSame(a.await(), b.await())
        assertEquals(1, service.handshakes.get())
    }

    @Test
    fun `a cancelled connect caller does not abort the shared attempt`() = runTest {
        install()
        val conn = connection()
        val a = launch { conn.connect() }
        runCurrent()
        a.cancel()
        settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
    }

    @Test
    fun `execute round trip with params and result above the inline limit`() = runTest {
        install()
        service.configure = {
            it.onExecute = { s, id, _, params -> s.reply(id, HalResponse.success(params, "p", "src")) }
        }
        val session = connected(connection())
        val big = "\"" + "x".repeat(300_000) + "\""
        val d = async { session.execute("echo.big", big) }
        settleUntil(d)
        val r = d.await()
        assertEquals(big, r.body)
        assertEquals("p", r.provider)
        assertEquals("src", r.sourceId)
        assertFalse(r.executedLocally)
    }

    @Test
    fun `small execute with null params and failure mapping`() = runTest {
        install()
        val session = connected(connection())
        val ok = async { session.execute("a.b", null) }
        settle()
        assertEquals("""{"method":"a.b","len":-1}""", ok.await().body)

        service.last.onExecute = { s, id, _, _ -> s.reply(id, HalResponse.failure("unauthorized", "no token", "UNAUTHORIZED")) }
        val e1 = async { runCatching { session.execute("a.b", "{}") } }
        settle()
        assertTrue(e1.await().exceptionOrNull() is HalUnauthorizedException)

        service.last.onExecute = { s, id, _, _ -> s.reply(id, HalResponse.failure("payload_too_large", "big", "BAD_REQUEST")) }
        val e2 = async { runCatching { session.execute("a.b", "{}") } }
        settle()
        assertTrue(e2.await().exceptionOrNull() is PayloadTooLargeException)

        service.last.onExecute = { s, id, _, _ -> s.reply(id, HalResponse.failure("session_closed", "gone", "UNAVAILABLE")) }
        val e3 = async { runCatching { session.execute("a.b", "{}") } }
        settle()
        assertTrue(e3.await().exceptionOrNull() is ServiceUnavailableException)

        service.last.onExecute = { s, id, _, _ -> s.reply(id, HalResponse.failure("printer_jam", "jam", "INTERNAL")) }
        val e4 = async { runCatching { session.execute("a.b", "{}") } }
        settle()
        val ex = e4.await().exceptionOrNull() as CommandFailedException
        assertEquals("printer_jam", ex.code)
        assertEquals("INTERNAL", ex.errorType)
    }

    @Test
    fun `authenticate subscribe unsubscribe and requestToken use the session`() = runTest {
        install()
        val session = connected(connection())
        val a = async { session.authenticate("tok") }
        val t = async { session.requestToken("""{"client_id":"x"}""") }
        val s = async { session.subscribe(listOf("a.*", "b.c")) }
        val u = async { session.unsubscribe(listOf("a.*")) }
        settle()
        assertTrue(a.await().contains("authenticated"))
        assertTrue(t.await().contains("\"token\""))
        assertEquals("{}", s.await())
        u.await()
        val calls = service.last.calls
        assertTrue(calls.any { it.startsWith("authenticate:") && it.endsWith(":tok") })
        assertTrue(calls.any { it.endsWith(":a.*,b.c") && it.startsWith("subscribe:") })
        assertTrue(calls.any { it.startsWith("unsubscribe:") })
        assertEquals(service.last.ids.size, service.last.ids.toSet().size, "request ids are unique")
    }

    @Test
    fun `cancelling a waiting call sends cancel and forgets the request`() = runTest {
        install()
        service.configure = { it.onExecute = { _, _, _, _ -> /* never replies */ } }
        val session = connected(connection()) as AidlRemoteSession
        val job = launch { session.execute("slow", "{}") }
        settle()
        assertEquals(1, session.pendingCount)
        val id = service.last.ids.single()
        job.cancel()
        settle()
        assertEquals(0, session.pendingCount)
        assertTrue("cancel:$id" in service.last.calls)
        // a late reply for the cancelled request is dropped without effect
        service.last.reply(id, HalResponse.failure("cancelled", "x", "INTERNAL"))
        assertEquals(0, session.pendingCount)
    }

    @Test
    fun `a call whose reply already arrived does not send cancel`() = runTest {
        install()
        val session = connected(connection()) as AidlRemoteSession
        val job = launch { session.execute("fast", "{}") }
        job.cancel() // cancelled before it even ran; nothing was registered
        settle()
        assertTrue(service.last.calls.none { it.startsWith("cancel") })
    }

    @Test
    fun `losing the service fails pending calls and reconnects with a new session`() = runTest {
        install()
        service.configure = { it.onExecute = { _, _, _, _ -> } }
        val conn = connection()
        val first = connected(conn)
        val pending = async { runCatching { first.execute("slow", "{}") } }
        settle()

        boundConnection().onServiceDisconnected(component)
        settle()
        val failure = pending.await().exceptionOrNull()
        assertTrue(failure is ServiceUnavailableException, "was $failure")
        assertEquals(ConnectionState.RECONNECTING, conn.state.value)
        assertNull(conn.sessions.value)

        advanceTimeBy(499); settle()
        assertEquals(ConnectionState.RECONNECTING, conn.state.value)
        advanceTimeBy(2); settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        val second = conn.sessions.value
        assertNotNull(second)
        assertNotSame(first, second)
        assertEquals(2, service.sessions.size)
        // connect() now returns the new session
        assertSame(second, conn.connect())
        // the old one is dead
        assertTrue(runCatching { first.execute("x", null) }.exceptionOrNull() is ServiceUnavailableException)
    }

    @Test
    fun `binder death triggers the same reconnect`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        assertNotNull(service.deathRecipient)
        service.deathRecipient!!.binderDied()
        settle()
        assertEquals(ConnectionState.RECONNECTING, conn.state.value)
        advanceTimeBy(501); settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        assertEquals(2, service.sessions.size)
    }

    @Test
    fun `a connect call during reconnecting waits for the reconnect`() = runTest {
        install()
        val conn = connection()
        val first = connected(conn)
        boundConnection().onServiceDisconnected(component)
        settle()
        val d = async { conn.connect() }
        settle()
        assertFalse(d.isCompleted)
        advanceTimeBy(501); settle()
        assertNotSame(first, d.await())
    }

    @Test
    fun `reconnect delays follow 500 ms doubling up to the cap`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        service.versionQueries.clear()
        service.openFailure = RemoteException("boom")
        boundConnection().onServiceDisconnected(component)
        val lost = testScheduler.currentTime
        settle()
        repeat(400) { advanceTimeBy(100); settle() } // the main looper must run between steps
        val stamps = service.versionQueries.map { it - lost }
        // attempts at 500, then +1000, +2000, +4000 (cap), +4000 ...
        assertEquals(listOf(500L, 1500L, 3500L, 7500L, 11_500L, 15_500L), stamps.take(6))
        assertEquals(ConnectionState.RECONNECTING, conn.state.value)

        service.openFailure = null
        repeat(50) { advanceTimeBy(100); settle() }
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
    }

    @Test
    fun `disconnect stops reconnecting closes the session and unbinds`() = runTest {
        install()
        val conn = connection()
        val s = connected(conn)
        conn.disconnect()
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
        assertNull(conn.sessions.value)
        assertTrue(service.last.closed)
        assertTrue((s as AidlRemoteSession).isDead)
        assertTrue(shadowOf(app).boundServiceConnections.isEmpty())
        advanceTimeBy(120_000); settle()
        assertEquals(1, service.sessions.size)
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
        // and it can be used again
        val s2 = connected(conn)
        assertNotSame(s, s2)
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
    }

    @Test
    fun `disconnect during a reconnect backoff cancels it`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        boundConnection().onServiceDisconnected(component)
        settle()
        val waiting = async { runCatching { conn.connect() } }
        settle()
        conn.disconnect()
        settle()
        assertTrue(waiting.await().exceptionOrNull() is HalCancelledException)
        advanceTimeBy(60_000); settle()
        assertEquals(1, service.sessions.size)
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
    }

    @Test
    fun `dispose is final`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        conn.dispose()
        assertEquals(ConnectionState.DISPOSED, conn.state.value)
        assertNull(conn.sessions.value)
        assertTrue(service.last.closed)
        assertFailsWith<HalDisposedException> { conn.connect() }
        conn.disconnect() // no effect
        conn.dispose()
        assertEquals(ConnectionState.DISPOSED, conn.state.value)
    }

    @Test
    fun `handshake failure on the first connect is reported without retrying`() = runTest {
        install()
        service.openFailure = RemoteException("nope")
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ServiceUnavailableException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        advanceTimeBy(60_000); settle()
        assertEquals(1, service.handshakes.get())
    }

    @Test
    fun `a null session from the service is service unavailable`() = runTest {
        install()
        service.returnNullSession = true
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ServiceUnavailableException)
    }

    @Test
    fun `bind failing with an illegal state means background start restricted`() = runTest {
        install()
        // Make bindService throw: the framework shadow rejects an unknown binder mapping, so use a throwing context instead.
        val throwing = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext() = this
            override fun bindService(service: Intent, conn: android.content.ServiceConnection, flags: Int): Boolean =
                throw IllegalStateException("app is in background")
        }
        val conn = AidlRemoteConnection(throwing, config, scope = backgroundScope)
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is BackgroundStartRestrictedException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
    }

    @Test
    fun `bind throwing a security exception is service unavailable and bind false too`() = runTest {
        install()
        val secure = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext() = this
            override fun bindService(service: Intent, conn: android.content.ServiceConnection, flags: Int): Boolean =
                throw SecurityException("denied")
        }
        val c1 = AidlRemoteConnection(secure, config, scope = backgroundScope)
        val d1 = async { runCatching { c1.connect() } }
        settle()
        assertTrue(d1.await().exceptionOrNull() is ServiceUnavailableException)

        val refusing = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext() = this
            override fun bindService(service: Intent, conn: android.content.ServiceConnection, flags: Int): Boolean = false
        }
        val c2 = AidlRemoteConnection(refusing, config, scope = backgroundScope)
        val d2 = async { runCatching { c2.connect() } }
        settle()
        assertTrue(d2.await().exceptionOrNull() is ServiceUnavailableException)
        assertEquals(ConnectionState.UNAVAILABLE, c2.state.value)
    }

    @Test
    fun `no connection within the timeout fails the attempt`() = runTest {
        install()
        // Never deliver onServiceConnected: do not idle the main looper.
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        runCurrent()
        advanceTimeBy(AidlRemoteConnection.DEFAULT_CONNECT_TIMEOUT_MS + 1)
        runCurrent()
        assertTrue(d.await().exceptionOrNull() is ServiceUnavailableException)
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
    }

    @Test
    fun `events are delivered with their source and survive reconnects`() = runTest {
        install()
        val conn = connection()
        val got = ArrayList<dev.duma.android.hal.client.core.HalEvent>()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) { conn.events.collect { got += it } }
        runCurrent()
        connected(conn)
        service.last.event("scanner.onScan", """{"code":"1"}""", "sunmi")
        val large = "\"" + "y".repeat(200_000) + "\""
        service.last.event("big.event", large, null)
        settle(); Thread.sleep(200); settle()
        assertEquals(listOf("scanner.onScan", "big.event"), got.map { it.name })
        assertEquals("sunmi", got[0].source)
        assertEquals("""{"code":"1"}""", got[0].data)
        assertEquals(large, got[1].data)
        assertNull(got[1].source)

        boundConnection().onServiceDisconnected(component)
        settle(); advanceTimeBy(501); settle()
        service.last.event("after.reconnect", "{}")
        settle(); Thread.sleep(100); settle()
        assertEquals("after.reconnect", got.last().name)
    }

    @Test
    fun `events carry the identity of the emitting implementation, unknown stays null`() = runTest {
        install()
        val conn = connection()
        val got = ArrayList<dev.duma.android.hal.client.core.HalEvent>()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) { conn.events.collect { got += it } }
        runCurrent()
        connected(conn)
        service.last.event("scanner.onScan", "{}", "sunmi", "com.app/.Slot1", 42L)
        service.last.event("scanner.onScan", "{}", "sunmi", "builtin:Sunmi", 0L) // a built-in without build info
        service.last.event("scanner.onScan", "{}", "sunmi") // legacy / no plugin emitter
        settle(); Thread.sleep(200); settle()
        assertEquals(3, got.size)
        assertEquals("com.app/.Slot1", got[0].sourceId)
        assertEquals(42L, got[0].buildVersionCode)
        assertEquals("builtin:Sunmi", got[1].sourceId)
        assertNull(got[1].buildVersionCode)
        assertNull(got[2].sourceId)
        assertNull(got[2].buildVersionCode)
    }

    @Test
    fun `token invalidations reach the session flow and a service ended session reconnects`() = runTest {
        install()
        val conn = connection()
        val session = connected(conn)
        val reasons = ArrayList<String>()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) { session.invalidations.collect { reasons += it } }
        runCurrent()
        service.last.callback.onSessionInvalidated("token_revoked")
        service.last.callback.onSessionInvalidated("token_expired")
        assertEquals(listOf("token_revoked", "token_expired"), reasons)
        assertEquals(ConnectionState.CONNECTED, conn.state.value)

        service.last.callback.onSessionInvalidated("service_stopping")
        settle()
        assertEquals(listOf("token_revoked", "token_expired"), reasons)
        assertEquals(ConnectionState.RECONNECTING, conn.state.value)
        advanceTimeBy(501); settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        assertNotSame(session, conn.sessions.value)
    }

    @Test
    fun `removing the HAL package makes the connection unavailable and installing it reconnects`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        val data = Uri.parse("package:$pkg")
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REMOVED, data))
        settle()
        assertEquals(ConnectionState.UNAVAILABLE, conn.state.value)
        assertNull(conn.sessions.value)

        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, data))
        settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        assertEquals(2, service.sessions.size)
    }

    @Test
    fun `a package update is handled by the reconnect and not by the removal broadcast`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REMOVED, Uri.parse("package:$pkg")).putExtra(Intent.EXTRA_REPLACING, true))
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REMOVED, Uri.parse("package:other.app")))
        settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
    }

    @Test
    fun `installing the HAL while unavailable because it was missing connects`() = runTest {
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is HalNotInstalledException)
        install()
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:$pkg")))
        settle()
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
    }

    @Test
    fun `after disconnect package broadcasts are ignored`() = runTest {
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        d.await()
        conn.disconnect()
        install()
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:$pkg")))
        settle()
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
        assertTrue(service.sessions.isEmpty())
    }

    @Test
    fun `a session discarded by a disconnect while openSession runs is closed on the service`() = runTest {
        install()
        val conn = connection()
        service.duringOpen = { conn.disconnect() }
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is HalCancelledException)
        assertEquals(1, service.sessions.size)
        assertEquals(0, service.openSessions)
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
    }

    @Test
    fun `a session discarded by a loss while openSession runs is closed on the service`() = runTest {
        install()
        val conn = connection()
        service.duringOpen = { boundConnection().onServiceDisconnected(component) }
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ServiceUnavailableException)
        assertEquals(1, service.sessions.size)
        assertEquals(0, service.openSessions)
    }

    @Test
    fun `a session whose binder cannot be linked to death is closed on the service`() = runTest {
        install()
        service.linkFailure = RemoteException("dead")
        val conn = connection()
        val d = async { runCatching { conn.connect() } }
        settle()
        assertTrue(d.await().exceptionOrNull() is ServiceUnavailableException)
        assertEquals(1, service.sessions.size)
        assertEquals(0, service.openSessions)
    }

    @Test
    fun `repeated discarded handshakes never accumulate service-side sessions`() = runTest {
        install()
        val conn = connection()
        repeat(10) {
            service.duringOpen = { conn.disconnect() }
            val d = async { runCatching { conn.connect() } }
            settle()
            d.await()
        }
        assertEquals(10, service.sessions.size)
        assertEquals(0, service.openSessions)
    }

    @Test
    fun `a service that dies right after the handshake keeps escalating the backoff`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        service.versionQueries.clear()
        var handled = service.sessions.size
        val lost = testScheduler.currentTime
        boundConnection().onServiceDisconnected(component)
        settle()
        repeat(600) {
            advanceTimeBy(100); settle()
            if (service.sessions.size > handled && conn.state.value == ConnectionState.CONNECTED) {
                handled = service.sessions.size
                boundConnection().onServiceDisconnected(component) // crashes immediately after connecting
                settle()
            }
        }
        val stamps = service.versionQueries.map { it - lost }
        // 500 after the first loss, then 1000, 2000, 4000 (cap), 4000 ... measured between loss and next attempt
        assertEquals(listOf(500L, 1500L, 3500L, 7500L, 11_500L), stamps.take(5))
    }

    @Test
    fun `the backoff resets after the connection stayed up for the stability window`() = runTest {
        install()
        val conn = connection()
        connected(conn)
        boundConnection().onServiceDisconnected(component)
        settle()
        repeat(10) { advanceTimeBy(100); settle() } // reconnected at 500 ms
        assertEquals(ConnectionState.CONNECTED, conn.state.value)
        repeat(50) { advanceTimeBy(100); settle() } // 5 s > 4 s window (maxReconnectDelayMs = 4 s in this config)
        service.versionQueries.clear()
        val lost = testScheduler.currentTime
        boundConnection().onServiceDisconnected(component)
        settle()
        repeat(12) { advanceTimeBy(100); settle() }
        assertEquals(listOf(500L), service.versionQueries.map { it - lost })
    }

    /** Streamed payloads are fed by a real writer thread: keep stepping the test dispatcher until [d] completes. */
    private fun TestScope.settleUntil(d: kotlinx.coroutines.Deferred<*>) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!d.isCompleted) {
            check(System.nanoTime() < deadline) { "timed out waiting for the deferred" }
            settle()
            Thread.sleep(5)
        }
    }
}
