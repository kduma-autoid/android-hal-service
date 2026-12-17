package dev.duma.android.hal.plugins.sunmi.printerx.printer

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import androidx.core.content.ContextCompat
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.printerx.printer.handler.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.receiver.PrinterBroadcastReceiver
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.BasePrinterXPlugin
import org.json.JSONObject

@HalPluginSpec("sunmi.printerx.printer", "Sunmi: Printer", "Prints on Sunmi printers through the Sunmi printer service: ESC/POS, TSPL, images and paper cutting.", devices = ["sunmi"])
@HalProvider("printer", 100, ["escpos", "tspl", "image", "cut"])
class SunmiPrinterXPrinterPlugin(context: Context? = null) : BasePrinterXPlugin(context) {

    override val pluginId = "sunmi.printerx.printer"
    override val version = 1

    private val queryHandler by lazy { QueryApiHandler() }
    private val commandHandler by lazy { CommandApiHandler() }
    private val lineHandler by lazy { LineApiHandler() }
    private val canvasHandler by lazy { CanvasApiHandler() }
    private val fileHandler by lazy { FileApiHandler() }
    private val broadcastReceiver by lazy { PrinterBroadcastReceiver(::reportStatus) }

    override fun initialize(pluginContext: PluginContext) {
        super.initialize(pluginContext)
        this.context?.let { ctx ->
            ContextCompat.registerReceiver(ctx, broadcastReceiver, PrinterBroadcastReceiver.buildIntentFilter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun getCapabilities() = listOf("sunmi.printerx.printer")


    private val registry by lazy {
        val routes = nativeRoutes().implement(
            dev.duma.android.hal.interfaces.printer,
            CanvasApiHandlerHal.aliases +
            CommandApiHandlerHal.aliases +
            FileApiHandlerHal.aliases +
            LineApiHandlerHal.aliases +
            QueryApiHandlerHal.aliases,
            spec.bindings.single().features
        )
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = BuildConfig.WITH_EXPERIMENTAL,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) },
            defaultPolicy = ExecutionPolicy { guardedExecute(it) },
            policies = mapOf("async" to ExecutionPolicy.direct()), features = spec.bindings.single().features)
    }

    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    companion object {
        private fun <H> Registration<H, CommandResult>.bind(
            receiver: SunmiPrinterXPrinterPlugin.() -> H
        ) = Registration<SunmiPrinterXPrinterPlugin, CommandResult>(command, group) { plugin, params ->
            invoke(plugin.receiver(), params)
        }

        private fun nativeRoutes() =
            CanvasApiHandlerHal.routes.map { it.bind { canvasHandler } } +
            CommandApiHandlerHal.routes.map { it.bind { commandHandler } } +
            FileApiHandlerHal.routes.map { it.bind { fileHandler } } +
            LineApiHandlerHal.routes.map { it.bind { lineHandler } } +
            QueryApiHandlerHal.routes.map { it.bind { queryHandler } }

        internal val spec = SunmiPrinterXPrinterPluginHal.contract.copy(methods = nativeRoutes().map { it.command })
    }

    private fun reportStatus(name: String, payload: String) {
        statusEvents.getValue(name)(payload)
    }

    private val statusEvents by lazy {
        mapOf(
            "sunmi.printerx.printer.status.ready" to ::emitReady,
            "sunmi.printerx.printer.status.outOfPaper" to ::emitOutOfPaper,
            "sunmi.printerx.printer.status.paperJam" to ::emitPaperJam,
            "sunmi.printerx.printer.status.overheating" to ::emitOverheating,
            "sunmi.printerx.printer.status.motorOverheating" to ::emitMotorOverheating,
            "sunmi.printerx.printer.status.coverOpen" to ::emitCoverOpen,
            "sunmi.printerx.printer.status.coverIncomplete" to ::emitCoverIncomplete,
            "sunmi.printerx.printer.status.cutterError" to ::emitCutterError,
            "sunmi.printerx.printer.status.cutterRepaired" to ::emitCutterRepaired,
            "sunmi.printerx.printer.status.blackLabelNotDetected" to ::emitBlackLabelNotDetected,
            "sunmi.printerx.printer.status.labelNotDetected" to ::emitLabelNotDetected,
            "sunmi.printerx.printer.status.unknownError" to ::emitUnknownError,
            "sunmi.printerx.printer.status.paperNotRemoved" to ::emitPaperNotRemoved,
            "sunmi.printerx.printer.status.paperLow" to ::emitPaperLow,
            "sunmi.printerx.printer.status.printerNotDetected" to ::emitPrinterNotDetected,
        )
    }

    @HalEvent("status.ready", "Printer ready.", group = "Status", payload = StatusReadyPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.NORMAL_ACTION\"}")
    private fun emitReady(body: String) = emitEvent("sunmi.printerx.printer.status.ready", body)

    @HalEvent("status.outOfPaper", "Printer out of paper.", group = "Status", payload = StatusOutOfPaperPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.OUT_OF_PAPER_ACTION\"}")
    private fun emitOutOfPaper(body: String) = emitEvent("sunmi.printerx.printer.status.outOfPaper", body)

    @HalEvent("status.paperJam", "Printer paper jam.", group = "Status", payload = StatusPaperJamPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.PAPER_ERROR_ACITON\"}")
    private fun emitPaperJam(body: String) = emitEvent("sunmi.printerx.printer.status.paperJam", body)

    @HalEvent("status.overheating", "Printhead overheated.", group = "Status", payload = StatusOverheatingPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.OVER_HEATING_ACITON\"}")
    private fun emitOverheating(body: String) = emitEvent("sunmi.printerx.printer.status.overheating", body)

    @HalEvent("status.motorOverheating", "Motor overheated.", group = "Status", payload = StatusMotorOverheatingPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.MOTOR_HEATING_ACITON\"}")
    private fun emitMotorOverheating(body: String) = emitEvent("sunmi.printerx.printer.status.motorOverheating", body)

    @HalEvent("status.coverOpen", "Paper bin cover open.", group = "Status", payload = StatusCoverOpenPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.COVER_OPEN_ACTION\"}")
    private fun emitCoverOpen(body: String) = emitEvent("sunmi.printerx.printer.status.coverOpen", body)

    @HalEvent("status.coverIncomplete", "Paper bin cover not fully closed.", group = "Status", payload = StatusCoverIncompletePayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.COVER_ERROR_ACTION\"}")
    private fun emitCoverIncomplete(body: String) = emitEvent("sunmi.printerx.printer.status.coverIncomplete", body)

    @HalEvent("status.cutterError", "Cutter error.", group = "Status", payload = StatusCutterErrorPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.KNIFE_ERROR_ACTION_1\"}")
    private fun emitCutterError(body: String) = emitEvent("sunmi.printerx.printer.status.cutterError", body)

    @HalEvent("status.cutterRepaired", "Cutter repaired.", group = "Status", payload = StatusCutterRepairedPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.KNIFE_ERROR_ACTION_2\"}")
    private fun emitCutterRepaired(body: String) = emitEvent("sunmi.printerx.printer.status.cutterRepaired", body)

    @HalEvent("status.blackLabelNotDetected", "Black mark paper not detected.", group = "Status", payload = StatusBlackLabelNotDetectedPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.BLACKLABEL_NON_EXISTENT_ACITON\"}")
    private fun emitBlackLabelNotDetected(body: String) = emitEvent("sunmi.printerx.printer.status.blackLabelNotDetected", body)

    @HalEvent("status.labelNotDetected", "Label paper not detected.", group = "Status", payload = StatusLabelNotDetectedPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.LABEL_NON_EXISTENT_ACITON\"}")
    private fun emitLabelNotDetected(body: String) = emitEvent("sunmi.printerx.printer.status.labelNotDetected", body)

    @HalEvent("status.unknownError", "Unknown printer error.", group = "Status", payload = StatusUnknownErrorPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.ERROR_ACTION\"}")
    private fun emitUnknownError(body: String) = emitEvent("sunmi.printerx.printer.status.unknownError", body)

    @HalEvent("status.paperNotRemoved", "Printed paper not removed.", group = "Status", payload = StatusPaperNotRemovedPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.PICK_PAPER_ACTION\"}")
    private fun emitPaperNotRemoved(body: String) = emitEvent("sunmi.printerx.printer.status.paperNotRemoved", body)

    @HalEvent("status.paperLow", "Paper running low.", group = "Status", payload = StatusPaperLowPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.LESS_OF_PAPER_ACTION\"}")
    private fun emitPaperLow(body: String) = emitEvent("sunmi.printerx.printer.status.paperLow", body)

    @HalEvent("status.printerNotDetected", "Printer not detected.", group = "Status", payload = StatusPrinterNotDetectedPayload::class)
    @HalEventExample("Example", "{\"broadcast\":\"woyou.aidlservice.jiuv5.PRINTER_NON_EXISTENT_ACITON\"}")
    private fun emitPrinterNotDetected(body: String) = emitEvent("sunmi.printerx.printer.status.printerNotDetected", body)

    override suspend fun handleExecute(method: String, params: String, json: JSONObject): CommandResult =
        registry.dispatch(method, Json.parseToJsonElement(json.toString()).jsonObject)
}
