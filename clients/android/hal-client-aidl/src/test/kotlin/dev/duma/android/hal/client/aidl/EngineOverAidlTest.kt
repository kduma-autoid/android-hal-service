package dev.duma.android.hal.client.aidl

import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.RemoteOnlyRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [HalEngine] over the real [AidlRemoteConnection] and a fake in-process HAL Service, on real threads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EngineOverAidlTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val pkg = "dev.duma.android.hal.service"
    private val component = ComponentName(pkg, "$pkg.service.HalService")
    private val service = FakeHalService()

    private suspend fun until(what: String, cond: () -> Boolean) = withTimeout(15_000) {
        while (!cond()) delay(10)
    }.also { check(cond()) { what } }

    @Test
    fun `execute and subscribe round trip through the engine`() = runBlocking {
        shadowOf(app.packageManager).addServiceIfNotPresent(component)
        shadowOf(app.packageManager).addIntentFilterForService(component, IntentFilter("dev.duma.hal.HAL_SERVICE"))
        shadowOf(app).setComponentNameAndServiceForBindService(component, service)
        shadowOf(app).setBindServiceCallsOnServiceConnectedDirectly(true)
        service.configure = { session ->
            session.onExecute = { s, id, method, params ->
                val body = when (method) {
                    "system.describe" -> """{"plugins":[],"interfaces":[]}"""
                    else -> """{"echo":${params ?: "null"}}"""
                }
                s.reply(id, HalResponse.success(body, "prov", "src"))
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val config = HalClientConfig(clientId = "it", initialToken = "tok")
        val connection = AidlRemoteConnection(app, config, scope = scope)
        val engine = HalEngine(config, connection, null, RemoteOnlyRouter, scope)
        try {
            val big = """{"data":"${"z".repeat(150_000)}"}"""
            val result = withTimeout(15_000) { engine.execute("printer.print", big) }
            assertEquals("""{"echo":$big}""", result.body)
            assertEquals("prov", result.provider)
            assertEquals(ConnectionState.CONNECTED, engine.connectionState.value)
            assertTrue(service.last.calls.any { it.startsWith("authenticate:") && it.endsWith(":tok") })

            val received = ArrayList<HalEvent>()
            val collector = scope.launch { engine.events("scanner.*").collect { received += it } }
            until("subscribed") { service.last.calls.any { it.startsWith("subscribe:") && it.endsWith(":scanner.*") } }
            service.last.event("scanner.onScan", """{"code":"42"}""", "sunmi")
            until("event") { received.isNotEmpty() }
            assertEquals("scanner.onScan", received.single().name)
            assertEquals("""{"code":"42"}""", received.single().data)
            assertEquals("sunmi", received.single().source)
            collector.cancel()
        } finally {
            engine.close()
            connection.dispose()
            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        }
    }
}
