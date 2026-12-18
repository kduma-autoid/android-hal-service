package dev.duma.android.hal.dotnet

import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.PluginExposure
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class DotnetHalClientTest {
    // The main looper dispatches the real SDK callbacks on its own thread in instrumentation mode.
    private class Reply : DotnetCallback {
        private val value = CompletableFuture<String>()
        override fun onSuccess(json: String) {
            value.complete(json)
        }
        override fun onError(code: String, message: String, errorType: String?) {
            value.completeExceptionally(AssertionError("$code: $message"))
        }
        fun result(): JsonObject = Json.parseToJsonElement(value.get(10, TimeUnit.SECONDS)).jsonObject
    }

    private fun DotnetHalClient.call(method: String, params: String? = null): JsonObject {
        val reply = Reply()
        execute(method, params, reply)
        val result = reply.result()
        assertEquals(JsonPrimitive(true), result["executedLocally"])
        return result
    }

    @Test
    fun embeddedDemoRunsAndAdvertisesItsOfflineCatalogWithoutHalService() {
        val app = RuntimeEnvironment.getApplication()
        HalEmbeddedPlugins.install(app) {
            register(factory = { DemoInterface() })
            register(factory = { DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
        }
        val client = DotnetHalClient(app, """{"clientId":"dotnet-test","mode":"LOCAL_ONLY"}""")
        try {
            val echo = client.call("demo.echo", """{"text":"Hello"}""")
            assertEquals(JsonPrimitive("demo.alpha"), echo["provider"])
            assertEquals(JsonPrimitive("HELLO"), echo.getValue("body").jsonObject["result"])

            val describe = client.call("system.describe").getValue("body").jsonObject
            assertEquals(JsonPrimitive("offline"), describe["mode"])
            val plugins = describe.getValue("plugins").jsonArray
            assertTrue(plugins.any { it.jsonObject["pluginId"] == JsonPrimitive("demo.alpha") })

            val status = client.call("system.status").getValue("body").jsonObject
            assertEquals(JsonPrimitive("offline"), status["mode"])
            val local = status.getValue("local").jsonObject.getValue("plugins").jsonArray
            val alpha = local.single { it.jsonObject["pluginId"] == JsonPrimitive("demo.alpha") }
            assertEquals(JsonPrimitive(true), alpha.jsonObject["shared"])
        } finally {
            client.close()
        }
        client.close()
        val failure = CompletableFuture<String>()
        client.execute("demo.ping", null, object : DotnetCallback {
            override fun onSuccess(json: String) {
                failure.completeExceptionally(AssertionError("Closed client accepted a command"))
            }
            override fun onError(code: String, message: String, errorType: String?) {
                failure.complete(code)
            }
        })
        assertEquals("disposed", failure.get(10, TimeUnit.SECONDS))
    }
}
