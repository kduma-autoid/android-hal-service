package dev.duma.android.hal.service.plugin

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `unauthorized` is HAL's own pre-dispatch token rejection, and clients re-run a command they were told was
 * rejected before it reached a plugin. A plugin that has already executed and then answers with that code must
 * therefore reach callers as `plugin_error`, on every path out of the registry, with the command run exactly once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryAuthBoundaryTest {

    private val lightContract = InterfaceContract(
        interfaceId = "light",
        methods = listOf(MethodDescriptor("light.on", "on", "light", exampleParameters = "{}", exampleOutput = "{}"))
    )

    private class FakeDefiner(private val contract: InterfaceContract) : HalPlugin {
        override val pluginId = "interface.${contract.interfaceId}"
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities(): List<String> = emptyList()
        override fun getDescriptor() = PluginDescriptor(
            pluginId = pluginId, name = "definer", version = version,
            capabilities = emptyList(), groups = emptyList(), definesInterfaces = listOf(contract)
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.unsupportedMethod(method)
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    /** Native plugin `dev.auth` and provider of `light` at once; counts executions, answers [reply]. */
    private class Counting(override val pluginId: String) : HalPlugin {
        var reply: CommandResult = CommandResult.Success("{}")
        var executions = 0
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = listOf(pluginId),
            methods = listOf(MethodDescriptor("$pluginId.go", "go", pluginId, exampleParameters = "{}", exampleOutput = "{}")),
            interfaces = listOf(InterfaceBinding("light")),
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String): CommandResult {
            executions++
            return reply
        }
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    private fun registryWith(plugin: Counting): PluginRegistry {
        val registry = PluginRegistry()
        registry.registerBuiltIn(FakeDefiner(lightContract))
        registry.registerBuiltIn(plugin)
        return registry
    }

    private fun assertPluginError(r: CommandResult, original: String) {
        r as CommandResult.Failure
        assertEquals("plugin_error", r.code)
        assertEquals(CommandResult.ErrorType.INTERNAL, r.type)
        assertTrue(r.message, r.message.contains("plugin returned 'unauthorized'") && r.message.contains(original))
    }

    @Test
    fun `a native plugin returning unauthorized reaches the caller as plugin_error after one execution`() = runTest {
        val plugin = Counting("dev.auth").apply { reply = CommandResult.unauthorized("nope") }
        val r = registryWith(plugin).executeOnPlugin("dev.auth.go", "{}")
        assertPluginError(r, "nope")
        assertEquals(1, plugin.executions)
    }

    @Test
    fun `an interface provider returning unauthorized reaches the caller as plugin_error after one execution`() = runTest {
        val plugin = Counting("dev.auth").apply { reply = CommandResult.unauthorized("nope") }
        val r = registryWith(plugin).executeInterface("light", null, "light.on", "{}")
        assertPluginError(r, "nope")
        assertEquals(1, plugin.executions)
    }

    @Test
    fun `the UNAUTHORIZED type under a custom code is remapped on both paths`() = runTest {
        val plugin = Counting("dev.auth").apply { reply = CommandResult.Failure("denied_by_plugin", "x", CommandResult.ErrorType.UNAUTHORIZED) }
        val registry = registryWith(plugin)
        assertPluginError(registry.executeOnPlugin("dev.auth.go", "{}"), "x")
        assertPluginError(registry.executeInterface("light", "dev.auth", "light.on", "{}"), "x")
    }

    @Test
    fun `forbidden timeout and success pass through untouched`() = runTest {
        val plugin = Counting("dev.auth")
        val registry = registryWith(plugin)
        for (reply in listOf(CommandResult.forbidden("f"), CommandResult.timeout("t"), CommandResult.badRequest("b"))) {
            plugin.reply = reply
            assertEquals(reply, registry.executeOnPlugin("dev.auth.go", "{}"))
            assertEquals(reply, registry.executeInterface("light", null, "light.on", "{}"))
        }
        plugin.reply = CommandResult.Success("""{"ok":1}""")
        val native = registry.executeOnPlugin("dev.auth.go", "{}") as CommandResult.Success
        assertEquals("""{"ok":1}""", native.body)
        val iface = registry.executeInterface("light", null, "light.on", "{}") as CommandResult.Success
        assertEquals("dev.auth", iface.provider)
    }

    @Test
    fun `registry's own lookups keep their codes`() = runTest {
        val registry = registryWith(Counting("dev.auth"))
        assertEquals("not_found", (registry.executeOnPlugin("nobody.go", "{}") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (registry.executeInterface("light", null, "light.off", "{}") as CommandResult.Failure).code)
    }
}
