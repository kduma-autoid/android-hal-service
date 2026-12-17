package dev.duma.android.hal.plugins.generic.demo

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object Notice : ShapeProvider {
    override fun shape() = Shape(fields = listOf(Field("message", "Text sent by the provider.", Shape(Kind.STRING))))
}

/**
 * Base for the always-available `demo` interface providers. Implements the contract methods
 * (`demo.echo`/`demo.ping`/`demo.emit`) and emits the `demo.notice` event, differing only in how
 * [transform] mutates echoed text, in priority (which one is the default), and in advertised feature.
 */
@HalPluginSpec("demo", "Demo", "Demo interface for trying out provider selection.", isInterface = true)
@HalFeature("uppercase", "Provider uppercases echoed text.")
@HalFeature("reverse", "Provider reverses echoed text.")
abstract class BaseDemoPlugin(
    private val id: String,
    private val displayName: String,
    private val priorityValue: Int,
    private val feature: String
) : HalPlugin {

    override val pluginId = id
    override val version = 1

    private var callback: HalPluginEventCallback? = null

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    internal val description = Contract(id, displayName, "Demo provider of the demo interface ($feature).",
        version, emptyList(), bindings = listOf(Binding("demo", priorityValue, setOf(feature))))

    override fun getDescriptor() = description.toPluginDescriptor(getCapabilities())

    override fun initialize(pluginContext: PluginContext) {}

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    protected abstract fun transform(text: String): String

    private val registry by lazy {
        Registry(this, BaseDemoPluginHal.routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) })
    }

    override suspend fun execute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    @HalCommand("echo", "Echo text transformed by the selected provider.")
    @HalInput("text", Kind.STRING, "Text to transform.", required = false, defaultValue = "\"\"")
    @HalOutput("result", Kind.STRING, "Transformed text.")
    @HalExample("Uppercase", """{"text":"Hello"}""", """{"result":"HELLO"}""")
    @HalExample("Reverse", """{"text":"Hello"}""", """{"result":"olleH"}""")
    internal fun echo(input: JsonObject): CommandResult = CommandResult.Success(
        buildJsonObject { put("result", transform(input.getValue("text").jsonPrimitive.content)) }.toString()
    )

    @HalCommand("ping", "Check provider availability.")
    @HalOutput("pong", Kind.BOOLEAN, "The provider responded.")
    @HalExample("Ping", "{}", """{"pong":true}""")
    internal fun ping(): CommandResult = CommandResult.Success("""{"pong":true}""")

    @HalCommand("emit", "Ask the provider to emit a demo.notice event.")
    @HalInput("message", Kind.STRING, "Text to emit.", required = false, defaultValue = "\"\"")
    @HalOutput("emitted", Kind.BOOLEAN, "The notice was emitted.")
    @HalExample("Send", """{"message":"ping"}""", """{"emitted":true}""")
    @HalEvent("notice", "Notice emitted by the selected provider.", Notice::class)
    @HalEventExample("Notice", """{"message":"ping"}""")
    internal fun emit(input: JsonObject): CommandResult {
        callback?.onEvent("demo.notice", input.toString())
        return CommandResult.Success("""{"emitted":true}""")
    }
}

/** Default `demo` provider — uppercases echoed text. */
class DemoAlphaPlugin : BaseDemoPlugin(
    id = "demo.alpha",
    displayName = "[Demo] Alpha (uppercase)",
    priorityValue = 100,
    feature = "uppercase"
) {
    override fun transform(text: String): String = text.uppercase()
}

/** Secondary `demo` provider — reverses echoed text. */
class DemoBetaPlugin : BaseDemoPlugin(
    id = "demo.beta",
    displayName = "[Demo] Beta (reverse)",
    priorityValue = 50,
    feature = "reverse"
) {
    override fun transform(text: String): String = text.reversed()
}
