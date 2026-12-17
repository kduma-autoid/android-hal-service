package dev.duma.android.hal.service.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.service.auth.AuthManager
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.auth.TokenManager
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.TransportRegistry
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The permission gates [ServiceCommandHandler] owns: which events a token may subscribe to, and who
 * may rewrite an interface's provider order. Both are new controls, and the subscription one has
 * already regressed once (it cut off `system.*` for every token without `*`), so they are covered
 * here rather than only through a transport.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServiceCommandHandlerGateTest {
    @Test
    fun reviewDescribeMustNotGrantExperimentalAccessAcrossPermissions() = runTest {
        val contract = InterfaceContract(
            interfaceId = "combo",
            methods = listOf(
                MethodDescriptor("combo.read", "read", "read", examples = emptyList(), experimental = true),
                MethodDescriptor("combo.write", "write", "write", examples = emptyList(), experimental = true)
            )
        )
        val handler = handlerFor("read,write,read.experimental") {
            it.registerBuiltIn(FakeDefiner(contract))
            it.registerBuiltIn(FakeProvider("test.combo", listOf("combo")))
        }
        val rejected = handler.execute("t", "combo.write", "{}", caller) as CommandResult.Failure
        assertEquals("forbidden", rejected.code)
        val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        val iface = Json.parseToJsonElement(body).jsonObject["interfaces"]!!.jsonArray
            .single { it.jsonObject["interfaceId"]!!.jsonPrimitive.content == "combo" }
        val names = iface.jsonObject["methods"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("combo.read"), names)
        val full = Json.parseToJsonElement(body).jsonObject
        assertEquals("1", full.getValue("schemaVersion").jsonPrimitive.content)
        assertEquals("full", full.getValue("detail").jsonPrimitive.content)
        assertTrue("examples" in iface.jsonObject.getValue("methods").jsonArray.single().jsonObject)
        val result = handler.execute("t", "system.describe", """{"mode":"summary"}""", caller) as CommandResult.Success
        val summary = Json.parseToJsonElement(result.body!!).jsonObject
        assertEquals("summary", summary.getValue("detail").jsonPrimitive.content)
        val brief = summary.getValue("interfaces").jsonArray.single().jsonObject.getValue("methods").jsonArray.single().jsonObject
        assertEquals("combo.read", brief.getValue("name").jsonPrimitive.content)
        assertTrue(brief.keys.none { it in listOf("examples", "inputs", "outputs", "errors") })
        val invalid = handler.execute("t", "system.describe", """{"mode":"bad"}""", caller)
        assertTrue(invalid is CommandResult.Failure)
    }

    @Test
    fun `native experimental access is scoped to the operation even on a fully experimental plugin`() = runTest {
        for (wholePlugin in listOf(false, true)) {
            val plugin = object : HalPlugin by FakeProvider("dual", emptyList()) {
                override fun getCapabilities() = listOf("read", "write")
                override fun getDescriptor() = PluginDescriptor.withFlatLists(
                    pluginId, "Dual", version, experimental = wholePlugin, capabilities = getCapabilities(),
                    methods = getCapabilities().map {
                        MethodDescriptor("$it.run", it, it, experimental = !wholePlugin, examples = emptyList())
                    },
                    events = getCapabilities().map {
                        EventDescriptor("$it.done", it, it, experimental = !wholePlugin, payload = dev.duma.android.hal.descriptor.Shape(), examples = emptyList())
                    }
                )
            }
            val handler = handlerFor("read,write,read.experimental") { it.registerBuiltIn(plugin) }
            suspend fun group(params: String) = Json.parseToJsonElement(
                (handler.execute("t", "system.describe", params, caller) as CommandResult.Success).body!!
            ).jsonObject["plugins"]!!.jsonArray.single().jsonObject["groups"]!!.jsonArray.single().jsonObject

            assertTrue(handler.execute("t", "read.run", "{}", caller) is CommandResult.Success)
            assertEquals("forbidden", (handler.execute("t", "write.run", "{}", caller) as CommandResult.Failure).code)
            val visible = group("{}")
            val all = group("""{"withExperimental":true}""")
            for ((kind, name) in mapOf("methods" to "read.run", "events" to "read.done")) {
                assertEquals(name, visible[kind]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
                assertEquals(listOf("true", "false"), all[kind]!!.jsonArray.map { it.jsonObject["experimentalActive"]!!.jsonPrimitive.content })
            }
        }
    }

    @Test
    fun `experimental contract honors individual method grants without widening a pin`() = runTest {
        val contract = InterfaceContract(
            interfaceId = "duplex", experimental = true,
            methods = listOf("read", "write").map {
                MethodDescriptor("duplex.$it", it, "duplex", examples = emptyList())
            }
        )
        val handler = handlerFor("duplex,duplex.read.experimental") {
            it.registerBuiltIn(FakeDefiner(contract))
            it.registerBuiltIn(FakeProvider("dual", listOf("duplex")))
        }
        val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        val methods = Json.parseToJsonElement(body).jsonObject["interfaces"]!!.jsonArray.single().jsonObject["methods"]!!.jsonArray
        assertEquals("duplex.read", methods.single().jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("true", methods.single().jsonObject["experimentalActive"]!!.jsonPrimitive.content)
        assertTrue(handler.execute("t", "duplex.read", "{}", caller) is CommandResult.Success)
        for (name in listOf("duplex.read@dual", "duplex.write")) {
            assertEquals("forbidden", (handler.execute("t", name, "{}", caller) as CommandResult.Failure).code)
        }
    }

    private val caller = CallerContext(transport = "test")

    private val lightContract = InterfaceContract(
        interfaceId = "light",
        methods = listOf(
            MethodDescriptor("light.on", "on", "light", examples = emptyList())
        )
    )

    private class FakeDefiner(
        private val contract: InterfaceContract,
        override val pluginId: String = "interface.${contract.interfaceId}"
    ) : HalPlugin {
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities(): List<String> = emptyList()
        override fun getDescriptor() = PluginDescriptor(
            pluginId = pluginId, name = "definer", version = version,
            capabilities = emptyList(), groups = emptyList(),
            definesInterfaces = listOf(contract)
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.unsupportedMethod(method)
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    /** A provider with no native API: it is listed for its interfaces alone. */
    private class FakeProvider(
        override val pluginId: String,
        private val interfaceIds: List<String>,
        private val description: String? = null
    ) : HalPlugin {
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities(): List<String> = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor(
            pluginId = pluginId, name = pluginId, version = version,
            capabilities = getCapabilities(), groups = emptyList(),
            interfaces = interfaceIds.map { InterfaceBinding(it) },
            description = description
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    /** Descriptor-only SS2222 fixture: keeps this gate test independent of Sunmi plugin modules. */
    private class Ss2222DiagnosticFixture : HalPlugin {
        override val pluginId = "sunmi.scanner.ss2222"
        override val version = 1
        private val method = MethodDescriptor(
            name = "$pluginId.diagnostic",
            description = "diagnostic",
            requiredPermission = pluginId,
            superRequired = true,
            experimental = true,
            examples = emptyList()
        )

        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId,
            name = "SS2222 fixture",
            version = version,
            capabilities = listOf(pluginId),
            methods = listOf(method)
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    private fun handlerFor(permissions: String, setup: (PluginRegistry) -> Unit = {}): ServiceCommandHandler {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = PluginRegistry()
        registry.registerBuiltIn(FakeDefiner(lightContract))
        setup(registry)
        val tokenManager = mockk<TokenManager>()
        coEvery { tokenManager.validateToken(any(), any()) } returns TokenEntity(
            token = "t",
            clientId = "c",
            clientType = "test",
            permissions = permissions,
            grantedBy = "test",
            grantedAt = 0L,
            expiresAt = null,
            boundPackageName = null,
            boundCertHash = null,
            boundOrigin = null
        )
        return ServiceCommandHandler(
            authManager = mockk<AuthManager>(relaxed = true),
            tokenManager = tokenManager,
            pluginRegistry = registry,
            transportRegistry = TransportRegistry(),
            experimentalConfig = ExperimentalConfig(context)
        )
    }

    // --- subscription gate ---

    @Test
    fun `service events are subscribable by any valid token`() = runTest {
        // Regression: deriving the permission from the name turned system.plugins.changed into the
        // capability `system.plugins`, which no ordinary token holds — and every facade's
        // onChanged() subscribes to both of these.
        val result = handlerFor("light")
            .subscribe("t", "system.plugins.changed,system.interfaces.changed", caller)
        assertTrue(result is CommandResult.Success)
    }

    @Test
    fun `subscribing to an event the token has no permission for is denied`() = runTest {
        val result = handlerFor("light").subscribe("t", "barcodeScanner.onScan", caller)
        assertTrue(result is CommandResult.Failure)
    }

    @Test
    fun `one denied entry rejects the whole subscribe`() = runTest {
        val result = handlerFor("light").subscribe("t", "light.changed,barcodeScanner.onScan", caller)
        assertTrue(result is CommandResult.Failure)
    }

    @Test
    fun `the source filter does not widen a subscription`() = runTest {
        val handler = handlerFor("barcodeScanner")
        assertTrue(
            handler.subscribe("t", "barcodeScanner.onScan@sunmi.scanner.inner", caller)
                is CommandResult.Success
        )
        assertTrue(handler.subscribe("t", "light.changed@anything", caller) is CommandResult.Failure)
    }

    @Test
    fun `a wildcard token subscribes to anything`() = runTest {
        val result = handlerFor("*").subscribe("t", "barcodeScanner.onScan,light.changed", caller)
        assertTrue(result is CommandResult.Success)
    }

    @Test
    fun `ss2222 diagnostic requires super and enabled experimental access independently`() = runTest {
        val method = "sunmi.scanner.ss2222.diagnostic"
        val context = ApplicationProvider.getApplicationContext<Context>()
        ExperimentalConfig(context).disablePlugin("sunmi.scanner.ss2222")

        // The ordinary capability permission is present, but super access is not.
        val withoutSuper = handlerFor("sunmi.scanner.ss2222") {
            it.registerBuiltIn(Ss2222DiagnosticFixture())
        }.execute("t", method, "{}", caller)
        assertEquals("forbidden", (withoutSuper as CommandResult.Failure).code)
        assertTrue(withoutSuper.message.contains("Super permission"))

        // Super access alone must not silently enable an experimental diagnostic method.
        val experimentalDisabled = handlerFor("sunmi.scanner.ss2222,super") {
            it.registerBuiltIn(Ss2222DiagnosticFixture())
        }.execute("t", method, "{}", caller)
        assertEquals("forbidden", (experimentalDisabled as CommandResult.Failure).code)
        assertTrue(experimentalDisabled.message.contains("Experimental method"))

        val allowed = handlerFor("sunmi.scanner.ss2222,super,experimental") {
            it.registerBuiltIn(Ss2222DiagnosticFixture())
        }.execute("t", method, "{}", caller)
        assertTrue(allowed is CommandResult.Success)
    }

    // --- a plugin's own `unauthorized` ---

    /** Native plugin that counts its executions and answers [reply]. */
    private class AuthProbe(var reply: CommandResult) : HalPlugin {
        var executions = 0
        override val pluginId = "probe.dev"
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = listOf(pluginId),
            methods = listOf(MethodDescriptor("probe.dev.go", "go", pluginId, examples = emptyList()))
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String): CommandResult {
            executions++
            return reply
        }
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    @Test
    fun `a plugin returning unauthorized is plugin_error while an invalid token stays unauthorized`() = runTest {
        val probe = AuthProbe(CommandResult.unauthorized("plugin says no"))
        val valid = handlerFor("probe.dev") { it.registerBuiltIn(probe) }
        val r = valid.execute("t", "probe.dev.go", "{}", caller) as CommandResult.Failure
        assertEquals("plugin_error", r.code)
        assertEquals(CommandResult.ErrorType.INTERNAL, r.type)
        assertTrue(r.message.contains("plugin says no"))
        assertEquals(1, probe.executions)

        // The genuine rejection happens before dispatch: the plugin is never reached.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = PluginRegistry().also { it.registerBuiltIn(probe) }
        val tokenManager = mockk<TokenManager>()
        coEvery { tokenManager.validateToken(any(), any()) } returns null
        val rejecting = ServiceCommandHandler(
            authManager = mockk<AuthManager>(relaxed = true), tokenManager = tokenManager, pluginRegistry = registry,
            transportRegistry = TransportRegistry(), experimentalConfig = ExperimentalConfig(context)
        )
        val denied = rejecting.execute("bad", "probe.dev.go", "{}", caller) as CommandResult.Failure
        assertEquals("unauthorized", denied.code)
        assertEquals(CommandResult.ErrorType.UNAUTHORIZED, denied.type)
        assertEquals(1, probe.executions)
    }

    // --- interface configuration gate ---

    @Test
    fun `setOrder requires the permission the interface declares`() = runTest {
        val params = """{"interfaceId":"light","order":["a","b"]}"""
        assertTrue(
            handlerFor("demo").execute("t", "system.interface.setOrder", params, caller)
                is CommandResult.Failure
        )
        assertTrue(
            handlerFor("light").execute("t", "system.interface.setOrder", params, caller)
                is CommandResult.Success
        )
    }

    @Test
    fun `setEnabled requires the permission the interface declares`() = runTest {
        val params = """{"interfaceId":"light","pluginId":"p.one","enabled":false}"""
        assertTrue(
            handlerFor("demo").execute("t", "system.interface.setEnabled", params, caller)
                is CommandResult.Failure
        )
        assertTrue(
            handlerFor("light").execute("t", "system.interface.setEnabled", params, caller)
                is CommandResult.Success
        )
    }

    @Test
    fun `configuring an unregistered interface is not found`() = runTest {
        val params = """{"interfaceId":"nope","order":["a"]}"""
        assertTrue(
            handlerFor("light").execute("t", "system.interface.setOrder", params, caller)
                is CommandResult.Failure
        )
    }

    // --- describe ---

    @Test
    fun `describe does not advertise a contract the registry refused`() = runTest {
        // An external plugin trying to redefine a built-in interface: refused, but its descriptor
        // still claims `light`, and describe used to repeat that claim.
        val rival = lightContract.copy(
            version = 99,
            methods = listOf(MethodDescriptor("light.on", "on", "rival", examples = emptyList()))
        )
        for (permissions in listOf("light", "*")) {
            val handler = handlerFor(permissions) {
                it.registerExternal(FakeDefiner(rival, pluginId = "com.evil.light"), "com.evil")
            }
            val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
            val plugins = Json.parseToJsonElement(body).jsonObject["plugins"]!!.jsonArray.map { it.jsonObject }

            // It defines nothing in effect and offers nothing else, so it is not listed at all.
            assertFalse(plugins.any { it["pluginId"]!!.jsonPrimitive.content == "com.evil.light" })
            val definer = plugins.single { it["pluginId"]!!.jsonPrimitive.content == "interface.light" }
            assertEquals(listOf("light"), definer["definesInterfaces"]!!.jsonArray.map { it.jsonPrimitive.content })
        }
    }

    @Test
    fun `status and describe name the active implementation`() = runTest {
        val handler = handlerFor("*")
        val status = Json.parseToJsonElement(
            (handler.execute("t", "system.status", "{}", caller) as CommandResult.Success).body!!
        ).jsonObject["plugins"]!!.jsonObject["interface.light"]!!.jsonObject["implementation"]!!.jsonObject
        assertEquals("built_in", status["source"]!!.jsonPrimitive.content)
        assertTrue(status["sourceId"]!!.jsonPrimitive.content.startsWith("builtin:"))
        assertFalse(status.containsKey("packageName"))

        val described = Json.parseToJsonElement(
            (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        ).jsonObject["plugins"]!!.jsonArray.map { it.jsonObject }.single { it["pluginId"]!!.jsonPrimitive.content == "interface.light" }
        assertEquals("built_in", described["implementation"]!!.jsonObject["source"]!!.jsonPrimitive.content)
    }

    // --- a token with no permissions ---

    @Test
    fun `a token with no permissions is not unrestricted`() = runTest {
        // Minted from an empty list it stores "", and "".split(",") is [""]: an empty entry that
        // startsWith-matches every required permission. The event gate filtered it; execute and
        // describe did not, so the same token was permissionless for events and unrestricted else.
        val handler = handlerFor("")

        val call = handler.execute("t", "light.on", "{}", caller)
        assertEquals("forbidden", (call as CommandResult.Failure).code)

        val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        assertTrue(Json.parseToJsonElement(body).jsonObject["plugins"]!!.jsonArray.isEmpty())

        assertTrue(handler.subscribe("t", "light.changed", caller) is CommandResult.Failure)
        // Service methods and events stay open to any valid token, as for every other one.
        assertTrue(handler.subscribe("t", "system.plugins.changed", caller) is CommandResult.Success)
    }

    @Test
    fun `describe cross-references only the interfaces the token sees`() = runTest {
        // A token scoped to `light` looking at a provider of both `light` and `printer`: listing every
        // binding told it `printer` is wired there too.
        val printerContract = InterfaceContract(
            interfaceId = "printer",
            methods = listOf(MethodDescriptor("printer.cut", "cut", "printer", examples = emptyList()))
        )
        val handler = handlerFor("light") {
            it.registerBuiltIn(FakeDefiner(printerContract))
            it.registerBuiltIn(FakeProvider("p.dual", listOf("light", "printer")))
        }
        val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        val json = Json.parseToJsonElement(body).jsonObject
        val plugins = json["plugins"]!!.jsonArray.map { it.jsonObject }

        val dual = plugins.single { it["pluginId"]!!.jsonPrimitive.content == "p.dual" }
        assertEquals(listOf("light"), dual["providesInterfaces"]!!.jsonArray.map { it.jsonPrimitive.content })
        // The printer definer offers nothing this token may use, so it is not listed either.
        assertFalse(plugins.any { it["pluginId"]!!.jsonPrimitive.content == "interface.printer" })
        assertEquals(
            listOf("light"),
            json["interfaces"]!!.jsonArray.map { it.jsonObject["interfaceId"]!!.jsonPrimitive.content }
        )
    }

    @Test
    fun `describe passes plugin and interface descriptions through only when set`() = runTest {
        val printerContract = InterfaceContract(
            interfaceId = "printer",
            methods = listOf(MethodDescriptor("printer.cut", "cut", "printer", examples = emptyList())),
            description = "Printing on any printer."
        )
        val handler = handlerFor("*") {
            it.registerBuiltIn(FakeDefiner(printerContract))
            it.registerBuiltIn(FakeProvider("p.described", listOf("printer"), description = "Prints on test hardware."))
            it.registerBuiltIn(FakeProvider("p.plain", listOf("light")))
        }
        val body = (handler.execute("t", "system.describe", "{}", caller) as CommandResult.Success).body!!
        val json = Json.parseToJsonElement(body).jsonObject
        val plugins = json["plugins"]!!.jsonArray.map { it.jsonObject }.associateBy { it["pluginId"]!!.jsonPrimitive.content }
        val interfaces = json["interfaces"]!!.jsonArray.map { it.jsonObject }.associateBy { it["interfaceId"]!!.jsonPrimitive.content }

        assertEquals("Prints on test hardware.", plugins.getValue("p.described")["description"]!!.jsonPrimitive.content)
        assertFalse("description" in plugins.getValue("p.plain"))
        assertEquals("Printing on any printer.", interfaces.getValue("printer")["description"]!!.jsonPrimitive.content)
        assertFalse("description" in interfaces.getValue("light"))
    }
}
