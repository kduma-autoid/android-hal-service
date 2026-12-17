package dev.duma.android.hal.plugins.sunmi.scanner

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import java.util.Timer
import kotlin.concurrent.fixedRateTimer
import kotlin.random.Random

/**
 * Stub implementation of Sunmi barcode scanner plugin. Returns hardcoded responses
 * simulating scan triggers. Will be replaced with real Sunmi SDK integration
 * in production. Accepts optional [Context] for hardware SDK access.
 */
@HalPluginSpec("sunmi.scanner", "[DEMO] Sunmi Scanner", "Demo stub that returns fixed scan results.", devices = ["sunmi"], experimental = true)
class SunmiScannerPlugin(private val appContext: Context? = null) : BaseHalPlugin() {

    override val pluginId = "sunmi.scanner"
    override val version = 1

    private var callback: HalPluginEventCallback? = null
    private var demoTimer: Timer? = null

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = listOf("sunmi.scanner")

    override fun getDescriptor() = SunmiScannerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    override fun initialize(pluginContext: PluginContext) {}

    private val registry by lazy {
        Registry(this, SunmiScannerPluginHal.routes, { CommandResult.unsupportedMethod(it) },
            { CommandResult.badRequest(it) }, development = BuildConfig.WITH_EXPERIMENTAL)
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    @HalCommand("trigger", "Trigger barcode scan.")
    @HalOutput("status", Kind.STRING, "Scanner state.")
    @HalExample("Start", "{}", """{"status":"scanning"}""")
    internal fun trigger(): CommandResult {
        startDemoTimer()
        return CommandResult.Success("""{"status":"scanning"}""")
    }

    @HalCommand("stop", "Stop scanning.", experimental = true)
    @HalOutput("status", Kind.STRING, "Scanner state.")
    @HalExample("Stop", "{}", """{"status":"idle"}""")
    internal fun stop(): CommandResult {
        stopDemoTimer()
        return CommandResult.Success("""{"status":"idle"}""")
    }

    internal object Code : ShapeProvider {
        override fun shape() = Shape(fields = listOf(
            Field("data", "Simulated scan.", Shape(Kind.STRING)),
            Field("format", "Barcode format.", Shape(Kind.STRING))
        ))
    }

    @HalEvent("barcode", "Simulated scan.", Code::class)
    @HalEventExample("Barcode", """{"data":"5901234123457","format":"EAN13"}""")
    private fun startDemoTimer() {
        stopDemoTimer()
        demoTimer = fixedRateTimer("demo-scanner", daemon = true, initialDelay = 30_000L, period = 30_000L) {
            val barcode = buildString {
                val prefixes = listOf("590", "978", "200", "400")
                append(prefixes.random())
                repeat(10) { append(Random.nextInt(10)) }
            }
            val formats = listOf("EAN13", "CODE128", "QR_CODE", "UPC_A", "DATA_MATRIX")
            callback?.onEvent("sunmi.scanner.barcode", """{"data":"$barcode","format":"${formats.random()}"}""")
        }
    }

    private fun stopDemoTimer() {
        demoTimer?.cancel()
        demoTimer = null
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }
}
