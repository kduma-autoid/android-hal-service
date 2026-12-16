package dev.duma.android.hal.client.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.InternalHalApi
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.SubscriptionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real [HalClient]s (builder + the SDK's internal test hook) over a scripted connection instead of AIDL. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoControllerTest {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "controller-test") }
    private val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
    private val connections = CopyOnWriteArrayList<FakeConnection>()
    private val clients = CopyOnWriteArrayList<HalClient>()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private var tick = 0L
    private val controllers = mutableListOf<DemoController>()

    @Before
    fun setUp() {
        HalRuntimeRegistry.localRuntime = null
    }

    @After
    fun tearDown() {
        controllers.forEach { it.close() }
        scope.cancel()
        thread.shutdownNow()
        HalRuntimeRegistry.localRuntime = null
    }

    @OptIn(InternalHalApi::class)
    private fun controller(initial: DemoMode = DemoMode.REMOTE, configure: (FakeConnection) -> Unit = {}): DemoController {
        val c = DemoController(
            scope = scope,
            clientFactory = { mode ->
                val connection = FakeConnection().also { configure(it); connections += it }
                HalClient.builder(ctx)
                    .clientId("example-test")
                    .requestedPermissions(ExampleClients.DEMO_PERMISSION)
                    .token("tok")
                    .mode(mode.halMode)
                    .remoteConnectionFactory { _, _ -> connection }
                    .build()
                    .also { clients += it }
            },
            hasLocalRuntime = { HalRuntimeRegistry.localRuntime != null },
            initialMode = initial,
            now = { ++tick },
        )
        controllers += c
        return c
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun DemoController.awaitState(predicate: (DemoUiState) -> Boolean) = await { state.first(predicate) }

    @Test
    fun startBuildsAClientForTheInitialModeAndLoadsTheCatalog() {
        val c = controller(DemoMode.HYBRID)
        c.start()
        val s = c.awaitState { it.catalog != null }
        assertEquals(DemoMode.HYBRID, s.mode)
        assertEquals("demo.alpha", s.catalog!!.plugins.single().pluginId)
        assertEquals(1, clients.size)
        assertTrue(connections.single().session.executed.all { it.first == "system.describe" })
    }

    @Test
    fun switchingModeClosesThePreviousClientAndBuildsANewOne() {
        HalRuntimeRegistry.localRuntime = FakeRuntime()
        val c = controller(DemoMode.REMOTE)
        c.start()
        c.awaitState { it.catalog != null }
        val first = clients.single()

        c.selectMode(DemoMode.STANDALONE)

        assertEquals(ConnectionState.DISPOSED, first.connectionState.value)
        assertTrue(connections[0].disposed)
        assertEquals(2, clients.size)
        assertEquals(DemoMode.STANDALONE, clients[1].mode.let { if (it == dev.duma.android.hal.client.HalMode.LOCAL_ONLY) DemoMode.STANDALONE else null })
        assertEquals(DemoMode.STANDALONE, c.state.value.mode)
        assertNull(c.state.value.token)

        c.selectMode(DemoMode.HYBRID)
        assertEquals(ConnectionState.DISPOSED, clients[1].connectionState.value)
        assertEquals(3, clients.size)
        assertNotNull(c.currentClient)
        assertFalse(c.currentClient === clients[1])
    }

    @Test
    fun standaloneWithoutEmbeddedPluginsIsRefusedAndTheOldClientStillCloses() {
        val c = controller(DemoMode.REMOTE)
        c.start()
        c.awaitState { it.catalog != null }
        assertEquals(setOf(DemoMode.REMOTE, DemoMode.HYBRID), c.state.value.availableModes)

        c.selectMode(DemoMode.STANDALONE)

        assertEquals(ConnectionState.DISPOSED, clients.single().connectionState.value)
        assertNull(c.currentClient)
        assertNotNull(c.state.value.clientError)
        // Commands are rejected, not crashing.
        c.execute("demo.ping", "")
        assertIs<ConsoleOutcome.Rejected>(c.state.value.console)
    }

    @Test
    fun consoleSendsMethodAtProviderAndShowsTheResultMetadata() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }

        c.execute("  demo.echo@demo.beta ", """{"text":"x"}""")
        val ok = c.awaitState { it.console is ConsoleOutcome.Success }.console as ConsoleOutcome.Success

        assertEquals("demo.echo@demo.beta", ok.request)
        assertEquals("demo.beta", ok.provider)
        assertEquals("svc/.Slot0", ok.sourceId)
        assertFalse(ok.executedLocally)
        assertEquals("demo.echo@demo.beta" to """{"text":"x"}""", connections.single().session.executed.last())
    }

    @Test
    fun providerSelectionRunsEchoPinnedToThatProvider() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }
        c.executeOnProvider("demo.echo", "demo.alpha", """{"text":"a"}""")
        c.awaitState { it.console is ConsoleOutcome.Success }
        assertEquals("demo.echo@demo.alpha", connections.single().session.executed.last().first)
    }

    @Test
    fun consoleRejectsBadInputWithoutCallingTheClient() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }
        val before = connections.single().session.executed.size

        c.execute("", "{}")
        assertIs<ConsoleOutcome.Rejected>(c.state.value.console)
        c.execute("demo.echo", "{not json")
        assertIs<ConsoleOutcome.Rejected>(c.state.value.console)
        c.execute("demo.echo@", "{}")
        assertIs<ConsoleOutcome.Rejected>(c.state.value.console)

        assertEquals(before, connections.single().session.executed.size)
    }

    @Test
    fun consoleReportsCommandFailures() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }
        // A plugin-side failure surfaces as a HalException with the wire code.
        connections.single().session.failure = { m -> if (m == "demo.nope") CommandFailedException("not_found", "No such method") else null }
        c.execute("demo.nope", "")
        val failure = c.awaitState { it.console is ConsoleOutcome.Failure }.console as ConsoleOutcome.Failure
        assertEquals("not_found", failure.code)
    }

    @Test
    fun requestTokenPublishesTheTokenOrTheDenial() {
        val c = controller { it.session.tokenResult = { throw CommandFailedException("user_denied", "The user said no") } }
        c.start()
        c.awaitState { it.catalog != null }
        c.requestToken()
        val denied = c.awaitState { !it.tokenBusy && it.tokenError != null }
        assertTrue(denied.tokenError!!.contains("user_denied"))
        assertNull(denied.token)

        connections.single().session.tokenResult = { """{"token":"t2","permissions":["demo"],"expires_at":null}""" }
        c.requestToken()
        val granted = c.awaitState { it.token != null }
        assertEquals(listOf("demo"), granted.token!!.permissions)
        assertNull(granted.tokenError)
    }

    @Test
    fun monitorStartsAndStopsAndRecordsEventsWithTheirSource() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }

        c.startMonitor("demo.*")
        c.awaitState { it.subscriptions["demo.*"]?.status == SubscriptionState.Status.ACTIVE }
        assertTrue(c.state.value.monitor.running)
        assertTrue("demo.*" in connections.single().session.subscribed)

        connections.single().eventFlow.tryEmit(HalEvent("demo.notice", """{"message":"hi"}""", "demo.alpha"))
        val withEvent = c.awaitState { it.monitor.events.isNotEmpty() }
        val e = withEvent.monitor.events.single()
        assertEquals("demo.notice", e.name)
        assertEquals("demo.alpha", e.source)

        c.stopMonitor()
        assertFalse(c.state.value.monitor.running)
        c.awaitState { it.subscriptions["demo.*"] == null }
        connections.single().eventFlow.tryEmit(HalEvent("demo.notice", "{}", "demo.alpha"))
        Thread.sleep(200)
        assertEquals(1, c.state.value.monitor.events.size)

        c.clearEvents()
        assertTrue(c.state.value.monitor.events.isEmpty())
    }

    @Test
    fun monitorRefusesAnEmptyPattern() {
        val c = controller()
        c.start()
        c.startMonitor("   ")
        assertFalse(c.state.value.monitor.running)
        assertNotNull(c.state.value.monitor.error)
    }

    @Test
    fun switchingModeStopsTheMonitor() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }
        c.startMonitor("demo.*")
        c.awaitState { it.subscriptions["demo.*"] != null }

        c.selectMode(DemoMode.HYBRID)

        assertFalse(c.state.value.monitor.running)
        assertTrue(c.state.value.monitor.events.isEmpty())
        assertTrue(c.state.value.subscriptions.isEmpty())
    }

    @Test
    fun catalogRefreshLogsAChangedActiveImplementation() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }

        connections.single().session.describeBody =
            DESCRIBE_BODY.replace("builtin:Alpha", "pos/.HalPluginSlot0").replace("built_in", "app_embedded").replace("\"buildVersionCode\":20", "\"buildVersionCode\":1020")
        c.refreshCatalog()
        val s = c.awaitState { st -> st.log.any { it.kind == LogKind.CATALOG } }

        val line = s.log.first { it.kind == LogKind.CATALOG }.text
        assertTrue(line.startsWith("Active implementation of demo.alpha"), line)
        assertTrue("1020" in line, line)
    }

    @Test
    fun closeReleasesTheClient() {
        val c = controller()
        c.start()
        c.awaitState { it.catalog != null }
        c.close()
        assertEquals(ConnectionState.DISPOSED, clients.single().connectionState.value)
        assertNull(c.currentClient)
    }
}
