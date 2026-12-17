package dev.duma.android.hal.plugins.sunmi.rfid

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.sunmi.rfid.RFIDManager
import com.sunmi.rfid.ReaderCall
import com.sunmi.rfid.constant.CMD
import com.sunmi.sdk.ServiceConnectStatus
import com.sunmi.rfid.constant.ParamCts
import com.sunmi.rfid.entity.DataParameter
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.plugins.sunmi.rfid.receiver.RfidBroadcastReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * HAL plugin wrapping the Sunmi RFID SDK (SunmiScannerSdk).
 * Controls the UHF RFID module on Sunmi L2k-UHF.
 *
 * Hybrid sync/async model:
 * - Inventory/streaming methods return {"status":"started"} and deliver results via events
 * - All other methods wait for the SDK callback and return the result directly
 */
@HalPluginSpec("sunmi.rfid", "Sunmi: UHF RFID", "UHF RFID reader of the Sunmi L2K-UHF, through the Sunmi RFID SDK.", devices = ["sunmi"])
class SunmiRfidPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.rfid"
    override val version = 1

    private var eventCallback: HalPluginEventCallback? = null
    private val mutex = Mutex()
    private val pendingOps = ConcurrentHashMap<Byte, CompletableDeferred<String>>()
    private var serviceConnectStatus: ServiceConnectStatus? = null

    private val broadcastReceiver by lazy {
        RfidBroadcastReceiver { event, body -> broadcastEvents.getValue(event)(body) }
    }

    private val readerCall = object : ReaderCall() {

        override fun onSuccess(cmd: Byte, params: DataParameter?) {
            val payload = buildSuccessPayload(cmd, params)
            val deferred = pendingOps.remove(cmd)
            if (deferred != null) {
                deferred.complete(payload)
            } else {
                emitOperationSuccess(payload)
            }
        }

        override fun onTag(cmd: Byte, state: Byte, tag: DataParameter?) {
            val isNew = state == ParamCts.FOUND_TAG
            val payload = buildTagPayload(cmd, isNew, tag)
            emitTagFound(payload)
        }

        override fun onFailed(cmd: Byte, errorCode: Byte, msg: String?) {
            val payload = JSONObject()
                .put("cmd", cmd.toInt() and 0xFF)
                .put("errorCode", errorCode.toInt() and 0xFF)
                .put("message", msg ?: "Unknown error")
                .toString()
            val deferred = pendingOps.remove(cmd)
            if (deferred != null) {
                deferred.complete(payload)
            } else {
                emitOperationError(payload)
            }
        }
    }

    // --- Lifecycle ---

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent("com.sunmi.scanner.IScanRFIDInterface")
            .setPackage("com.sunmi.scanner")
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun initialize(pluginContext: PluginContext) {
        this.context?.let { ctx ->
            RFIDManager.getInstance().setPrintLog(false)

            val connectStatus = object : ServiceConnectStatus {
                override fun onServiceConnected() {
                    RFIDManager.getInstance().getHelper()?.registerReaderCall(readerCall)
                }
                override fun onServiceDisconnected() {
                    try {
                        RFIDManager.getInstance().getHelper()?.unregisterReaderCall()
                    } catch (_: Exception) {
                        // Service already gone
                    }
                }
            }
            serviceConnectStatus = connectStatus
            RFIDManager.getInstance().addServiceConnectStatus(connectStatus)

            RFIDManager.getInstance().connect(ctx)
            ContextCompat.registerReceiver(ctx, broadcastReceiver, RfidBroadcastReceiver.buildIntentFilter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        eventCallback = callback
    }

    override fun getCapabilities() = listOf("sunmi.rfid")

    override fun getDescriptor() = SunmiRfidPluginHal.contract.toPluginDescriptor(getCapabilities(), RfidResponse.models)

    private val registry by lazy {
        val routes = SunmiRfidPluginHal.routes
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = false,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) })
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    private suspend fun guarded(block: suspend () -> CommandResult): CommandResult = mutex.withLock {
        try {
            block()
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("getScanModel", "Gets RFID module type.", output = GetScanModelOutput::class)
    @HalExample("Example", "{}", "{\"available\":true,\"modelId\":101,\"model\":\"UHF_R2000\"}")
    internal suspend fun handleGetScanModel(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val modelId = helper.getScanModel()
        val modelName = when (modelId) {
            RFIDManager.NONE -> "NONE"
            RFIDManager.UHF_R2000 -> "UHF_R2000"
            RFIDManager.INNER_M500 -> "INNER_M500"
            RFIDManager.UHF_S7100 -> "UHF_S7100"
            RFIDManager.INNER_SIM3500 -> "INNER_SIM3500"
            else -> "UNKNOWN"
        }
        CommandResult.Success(
            JSONObject()
                .put("available", modelId != RFIDManager.NONE)
                .put("modelId", modelId)
                .put("model", modelName)
                .toString()
        )
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("inventory", "6C inventory — buffer mode. Tags via tagFound events, summary via operationSuccess.", input = InventoryInput::class, output = InventoryOutput::class)
    @HalExample("Example", "{\"btRepeat\":255}", "{\"status\":\"started\"}")
    internal suspend fun handleInventory(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        helper.inventory(json.optInt("btRepeat", 0xFF).toByte())
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("realTimeInventory", "6C inventory — real-time. Emits tagFound per tag.", input = RealTimeInventoryInput::class, output = RealTimeInventoryOutput::class)
    @HalExample("Example", "{\"btRepeat\":255}", "{\"status\":\"started\"}")
    internal suspend fun handleRealTimeInventory(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        helper.realTimeInventory(json.optInt("btRepeat", 0xFF).toByte())
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("customizedSessionTargetInventory", "6C inventory — session/target (async, recommended).", input = CustomizedSessionTargetInventoryInput::class, output = CustomizedSessionTargetInventoryOutput::class)
    @HalExample("Example", "{\"btSession\":1,\"btTarget\":0,\"btSL\":0,\"btPhase\":0,\"btPowerSave\":0,\"btRepeat\":255}", "{\"status\":\"started\"}")
    internal suspend fun handleCustomizedSessionTargetInventory(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        helper.customizedSessionTargetInventory(
            json.getInt("btSession").toByte(),
            json.getInt("btTarget").toByte(),
            json.getInt("btSL").toByte(),
            json.getInt("btPhase").toByte(),
            json.getInt("btPowerSave").toByte(),
            json.getInt("btRepeat").toByte()
        )
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("fastSwitchAntInventory", "6C inventory — fast antenna switch.", input = FastSwitchAntInventoryInput::class, output = FastSwitchAntInventoryOutput::class)
    @HalExample("Example", "{\"btA\":0,\"btStayA\":1,\"btB\":1,\"btStayB\":1,\"btC\":255,\"btStayC\":1,\"btD\":255,\"btStayD\":1,\"btInterval\":10,\"btRepeat\":255}", "{\"status\":\"started\"}")
    internal suspend fun handleFastSwitchAntInventory(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        helper.fastSwitchAntInventory(
            json.getInt("btA").toByte(),
            json.getInt("btStayA").toByte(),
            json.getInt("btB").toByte(),
            json.getInt("btStayB").toByte(),
            json.getInt("btC").toByte(),
            json.getInt("btStayC").toByte(),
            json.getInt("btD").toByte(),
            json.getInt("btStayD").toByte(),
            json.getInt("btInterval").toByte(),
            json.getInt("btRepeat").toByte()
        )
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("realTimeInventoryWithTid", "6C inventory with TID reading.", input = RealTimeInventoryWithTidInput::class, output = RealTimeInventoryWithTidOutput::class)
    @HalExample("Example", "{\"scanTime\":0,\"btTidLen\":6,\"btTarget\":0,\"btScan\":0,\"btAryEpc\":\"\"}", "{\"status\":\"started\"}")
    internal suspend fun handleRealTimeInventoryWithTid(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        helper.realTimeInventoryWithTid(
            json.getInt("scanTime"),
            json.getInt("btTidLen").toByte(),
            json.getInt("btTarget").toByte(),
            json.getInt("btScan").toByte(),
            hexStringToBytes(json.optString("btAryEpc", ""))
        )
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("iso180006BInventory", "6B inventory. Emits tagFound per tag.", output = Iso180006BInventoryOutput::class)
    @HalExample("Example", "{}", "{\"status\":\"started\"}")
    internal suspend fun handleIso180006BInventory(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        helper.iso180006BInventory()
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("getInventoryBuffer", "Get buffered 6C tags. Tags via tagFound events.", output = GetInventoryBufferOutput::class)
    @HalExample("Example", "{}", "{\"status\":\"started\"}")
    internal suspend fun handleGetInventoryBuffer(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        helper.getInventoryBuffer()
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalCommand("getAndResetInventoryBuffer", "Get buffered 6C tags and clear buffer. Tags via tagFound events.", output = GetAndResetInventoryBufferOutput::class)
    @HalExample("Example", "{}", "{\"status\":\"started\"}")
    internal suspend fun handleGetAndResetInventoryBuffer(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        helper.getAndResetInventoryBuffer()
        started()
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("readTag", "Read 6C tag data. Call setAccessEpcMatch first.", input = ReadTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btMemBank\":2,\"btWordAdd\":0,\"btWordCnt\":6,\"btAryPassWord\":\"00000000\"}", "{\"data\":\"AABBCCDD\"}")
    internal suspend fun handleReadTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.READ_TAG) {
            helper.readTag(
                json.getInt("btMemBank").toByte(),
                json.getInt("btWordAdd").toByte(),
                json.getInt("btWordCnt").toByte(),
                hexStringToBytes(json.getString("btAryPassWord"))
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("writeTag", "Write 6C tag data. Call setAccessEpcMatch first.", input = WriteTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryPassWord\":\"00000000\",\"btMemBank\":1,\"btWordAdd\":2,\"btWordCnt\":6,\"btAryData\":\"AABBCCDD...\"}", "{}")
    internal suspend fun handleWriteTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.WRITE_TAG) {
            helper.writeTag(
                hexStringToBytes(json.getString("btAryPassWord")),
                json.getInt("btMemBank").toByte(),
                json.getInt("btWordAdd").toByte(),
                json.getInt("btWordCnt").toByte(),
                hexStringToBytes(json.getString("btAryData"))
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("lockTag", "Lock 6C tag memory bank. lockType: 0=open, 1=lock, 2=perm.open, 3=perm.locked.", input = LockTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryPassWord\":\"00000000\",\"btMemBank\":1,\"btLockType\":1}", "{}")
    internal suspend fun handleLockTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.LOCK_TAG) {
            helper.lockTag(
                hexStringToBytes(json.getString("btAryPassWord")),
                json.getInt("btMemBank").toByte(),
                json.getInt("btLockType").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("killTag", "Kill 6C tag permanently.", input = KillTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryPassWord\":\"00000000\"}", "{}")
    internal suspend fun handleKillTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.KILL_TAG) {
            helper.killTag(hexStringToBytes(json.getString("btAryPassWord")))
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setAccessEpcMatch", "Set EPC filter for tag operations.", input = SetAccessEpcMatchInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryEpc\":\"AABBCCDD...\"}", "{}")
    internal suspend fun handleSetAccessEpcMatch(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_ACCESS_EPC_MATCH) {
            val epcBytes = hexStringToBytes(json.getString("btAryEpc"))
            helper.setAccessEpcMatch(epcBytes.size.toByte(), epcBytes)
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("cancelAccessEpcMatch", "Clear EPC filter.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{}")
    internal suspend fun handleCancelAccessEpcMatch(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.SET_ACCESS_EPC_MATCH) {
            helper.cancelAccessEpcMatch()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getAccessEpcMatch", "Get current EPC filter.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"epcFilter\":\"AABBCCDD\"}")
    internal suspend fun handleGetAccessEpcMatch(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_ACCESS_EPC_MATCH) {
            helper.getAccessEpcMatch()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setImpinjFastTid", "Enable FastTID for Impinj Monza tags.", input = SetImpinjFastTidInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"blnOpen\":true,\"blnSave\":false}", "{}")
    internal suspend fun handleSetImpinjFastTid(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_IMPINJ_FAST_TID) {
            helper.setImpinjFastTid(
                json.getBoolean("blnOpen"),
                json.getBoolean("blnSave")
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getImpinjFastTid", "Get FastTID status.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"fastTidStatus\":0}")
    internal suspend fun handleGetImpinjFastTid(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_IMPINJ_FAST_TID) {
            helper.getImpinjFastTid()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("iso180006BReadTag", "Read 6B tag.", input = Iso180006BReadTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryUID\":\"AABBCCDD11223344\",\"btWordAdd\":0,\"btWordCnt\":4}", "{\"data\":\"AABBCCDD\"}")
    internal suspend fun handleIso180006BReadTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.ISO18000_6B_READ_TAG) {
            helper.iso180006BReadTag(
                hexStringToBytes(json.getString("btAryUID")),
                json.getInt("btWordAdd").toByte(),
                json.getInt("btWordCnt").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("iso180006BWriteTag", "Write 6B tag.", input = Iso180006BWriteTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryUID\":\"AABBCCDD11223344\",\"btWordAdd\":0,\"btWordCnt\":2,\"btAryBuffer\":\"AABB\"}", "{}")
    internal suspend fun handleIso180006BWriteTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.ISO18000_6B_WRITE_TAG) {
            helper.iso180006BWriteTag(
                hexStringToBytes(json.getString("btAryUID")),
                json.getInt("btWordAdd").toByte(),
                json.getInt("btWordCnt").toByte(),
                hexStringToBytes(json.getString("btAryBuffer"))
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("iso180006BLockTag", "Lock 6B tag byte.", input = Iso180006BLockTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryUID\":\"AABBCCDD11223344\",\"btWordAdd\":10}", "{}")
    internal suspend fun handleIso180006BLockTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.ISO18000_6B_LOCK_TAG) {
            helper.iso180006BLockTag(
                hexStringToBytes(json.getString("btAryUID")),
                json.getInt("btWordAdd").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("iso180006BQueryLockTag", "Query 6B tag lock status.", input = Iso180006BQueryLockTagInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryUID\":\"AABBCCDD11223344\",\"btWordAdd\":10}", "{\"lockStatus\":0}")
    internal suspend fun handleIso180006BQueryLockTag(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.ISO18000_6B_QUERY_LOCK_TAG) {
            helper.iso180006BQueryLockTag(
                hexStringToBytes(json.getString("btAryUID")),
                json.getInt("btWordAdd").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getInventoryBufferTagCount", "Get number of buffered 6C tags.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"count\":0}")
    internal suspend fun handleGetInventoryBufferTagCount(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_INVENTORY_BUFFER_TAG_COUNT) {
            helper.getInventoryBufferTagCount()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("resetInventoryBuffer", "Clear 6C tag buffer.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{}")
    internal suspend fun handleResetInventoryBuffer(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.RESET_INVENTORY_BUFFER) {
            helper.resetInventoryBuffer()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setWorkAntenna", "Set active antenna.", input = SetWorkAntennaInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAntId\":0}", "{}")
    internal suspend fun handleSetWorkAntenna(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_WORK_ANTENNA) {
            helper.setWorkAntenna(json.getInt("btAntId").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getWorkAntenna", "Get active antenna.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"workAntenna\":0}")
    internal suspend fun handleGetWorkAntenna(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_WORK_ANTENNA) {
            helper.getWorkAntenna()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setOutputAllPower", "Set output power for all antennas, in dBm.", input = SetOutputAllPowerInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btOutputPower\":26}", "{}")
    internal suspend fun handleSetOutputAllPower(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_OUTPUT_POWER) {
            helper.setOutputAllPower(json.getInt("btOutputPower").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setOutputPower", "Set per-antenna output power.", input = SetOutputPowerInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btPower1\":26,\"btPower2\":26,\"btPower3\":26,\"btPower4\":26}", "{}")
    internal suspend fun handleSetOutputPower(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_OUTPUT_POWER) {
            helper.setOutputPower(
                json.getInt("btPower1").toByte(),
                json.getInt("btPower2").toByte(),
                json.getInt("btPower3").toByte(),
                json.getInt("btPower4").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getOutputPower", "Get output power.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"outputPower\":\"26,26,26,26\"}")
    internal suspend fun handleGetOutputPower(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_OUTPUT_POWER) {
            helper.getOutputPower()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setTemporaryOutputPower", "Set non-persistent output power.", input = SetTemporaryOutputPowerInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btOutputPower\":26}", "{}")
    internal suspend fun handleSetTemporaryOutputPower(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_TEMPORARY_OUTPUT_POWER) {
            helper.setTemporaryOutputPower(json.getInt("btOutputPower").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setFrequencyRegion", "Set frequency region.", input = SetFrequencyRegionInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btRegion\":1,\"btStart\":0,\"btEnd\":0}", "{}")
    internal suspend fun handleSetFrequencyRegion(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_FREQUENCY_REGION) {
            helper.setFrequencyRegion(
                json.getInt("btRegion").toByte(),
                json.getInt("btStart").toByte(),
                json.getInt("btEnd").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setUserDefineFrequency", "Set user-defined frequency.", input = SetUserDefineFrequencyInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btQuantity\":1,\"btFreqInterval\":1,\"nStartFreq\":920125}", "{}")
    internal suspend fun handleSetUserDefineFrequency(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_FREQUENCY_REGION) {
            helper.setUserDefineFrequency(
                json.getInt("btQuantity").toByte(),
                json.getInt("btFreqInterval").toByte(),
                json.getInt("nStartFreq")
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getFrequencyRegion", "Get frequency region.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"frequencyRegion\":1,\"frequencyStart\":0,\"frequencyEnd\":0}")
    internal suspend fun handleGetFrequencyRegion(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_FREQUENCY_REGION) {
            helper.getFrequencyRegion()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setFixedFrequency", "Set fixed frequency mode.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{}")
    internal suspend fun handleSetFixedFrequency(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.SET_FREQUENCY_REGION) {
            helper.setFixedFrequency()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setBeeperMode", "Set beeper mode. 0=off, 1=on.", input = SetBeeperModeInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btMode\":0}", "{}")
    internal suspend fun handleSetBeeperMode(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_BEEPER_MODE) {
            helper.setBeeperMode(json.getInt("btMode").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getBeeperMode", "Get beeper mode.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"beepMode\":0}")
    internal suspend fun handleGetBeeperMode(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_BEEP_MODE) {
            helper.getBeeperMode()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setRfLinkProfile", "Set RF link profile.", input = SetRfLinkProfileInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btProfile\":0}", "{}")
    internal suspend fun handleSetRfLinkProfile(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_RF_LINK_PROFILE) {
            helper.setRfLinkProfile(json.getInt("btProfile").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getRfLinkProfile", "Get RF link profile.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"rfLinkProfile\":0}")
    internal suspend fun handleGetRfLinkProfile(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_RF_LINK_PROFILE) {
            helper.getRfLinkProfile()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getRfPortReturnLoss", "Get RF port return loss.", input = GetRfPortReturnLossInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btFreq\":1}", "{\"rfPortReturnLoss\":0}")
    internal suspend fun handleGetRfPortReturnLoss(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.GET_RF_PORT_RETURN_LOSS) {
            helper.getRfPortReturnLoss(json.getInt("btFreq").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setAntConnectionDetector", "Set antenna connection detector.", input = SetAntConnectionDetectorInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btPower\":0}", "{}")
    internal suspend fun handleSetAntConnectionDetector(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_ANT_CONNECTION_DETECTOR) {
            helper.setAntConnectionDetector(json.getInt("btPower").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getAntConnectionDetector", "Get antenna connection detector.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"antConnectionDetector\":0}")
    internal suspend fun handleGetAntConnectionDetector(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_ANT_CONNECTION_DETECTOR) {
            helper.getAntConnectionDetector()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setReaderIdentifier", "Set reader identifier.", input = SetReaderIdentifierInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAryIdentifier\":\"AABB...\"}", "{}")
    internal suspend fun handleSetReaderIdentifier(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_READER_IDENTIFIER) {
            helper.setReaderIdentifier(hexStringToBytes(json.getString("btAryIdentifier")))
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getReaderIdentifier", "Get reader identifier.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"readerIdentifier\":\"AABB0011\"}")
    internal suspend fun handleGetReaderIdentifier(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_IDENTIFIER) {
            helper.getReaderIdentifier()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getReaderSN", "Get reader serial number.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"sn\":\"SN12345678\"}")
    internal suspend fun handleGetReaderSN(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_SN) {
            helper.getReaderSN()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getReaderCustomSN", "Get reader custom serial number.", input = GetReaderCustomSNInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btMode\":0}", "{\"sn\":\"CSN12345678\"}")
    internal suspend fun handleGetReaderCustomSN(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.GET_READER_SN) {
            helper.getReaderCustomSN(json.getInt("btMode").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getReaderVersion", "Get reader hardware version.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"firmwareVersion\":\"1.0.0\"}")
    internal suspend fun handleGetReaderVersion(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_VERSION) {
            helper.getReaderVersion()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getFirmwareVersion", "Get firmware version.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"firmwareVersion\":\"2.0.0\"}")
    internal suspend fun handleGetFirmwareVersion(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_FIRMWARE_VERSION) {
            helper.getFirmwareVersion()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getReaderTemperature", "Get reader temperature.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"temperature\":25,\"plusMinus\":0}")
    internal suspend fun handleGetReaderTemperature(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_TEMPERATURE) {
            helper.getReaderTemperature()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getBatteryRemainingPercent", "Get battery remaining percentage.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"batteryRemainingPercent\":\"85\"}")
    internal suspend fun handleGetBatteryRemainingPercent(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_LOWELEC) {
            helper.getBatteryRemainingPercent()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getBatteryVoltage", "Get battery voltage.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"batteryVoltage\":\"3700\"}")
    internal suspend fun handleGetBatteryVoltage(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_VOL) {
            helper.getBatteryVoltage()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getBatteryChargeState", "Get battery charge state.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"batteryCharging\":\"false\"}")
    internal suspend fun handleGetBatteryChargeState(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_CHARGING) {
            helper.getBatteryChargeState()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getBatteryChargeNumTimes", "Get battery charge cycle count.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"batteryChargingNumTimes\":\"100\"}")
    internal suspend fun handleGetBatteryChargeNumTimes(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.GET_READER_CHARGING_NUM_TIMES) {
            helper.getBatteryChargeNumTimes()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("readGpioValue", "Read GPIO values.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"gpio1\":0,\"gpio2\":0}")
    internal suspend fun handleReadGpioValue(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.READ_GPIO_VALUE) {
            helper.readGpioValue()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("writeGpioValue", "Write GPIO value.", input = WriteGpioValueInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btPort\":1,\"btValue\":0}", "{}")
    internal suspend fun handleWriteGpioValue(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.WRITE_GPIO_VALUE) {
            helper.writeGpioValue(
                json.getInt("btPort").toByte(),
                json.getInt("btValue").toByte()
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("resetReader", "Reset reader.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{}")
    internal suspend fun handleResetReader(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.RESET) {
            helper.resetReader()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("reset", "Reset RFID module.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{}")
    internal suspend fun handleReset(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.RESET) {
            helper.reset()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setReaderAddress", "Set reader address.", input = SetReaderAddressInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btAddress\":0}", "{}")
    internal suspend fun handleSetReaderAddress(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_READER_ADDRESS) {
            helper.setReaderAddress(json.getInt("btAddress").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setTagMask", "Set tag mask filter.", input = SetTagMaskInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btMaskId\":0,\"btTarget\":0,\"btAction\":0,\"btMembank\":1,\"btStartAdd\":0,\"btMaskLen\":0,\"btAryMaskData\":\"AABB...\"}", "{}")
    internal suspend fun handleSetTagMask(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.OPERATE_TAG_MASK) {
            helper.setTagMask(
                json.getInt("btMaskId").toByte(),
                json.getInt("btTarget").toByte(),
                json.getInt("btAction").toByte(),
                json.getInt("btMembank").toByte(),
                json.getInt("btStartAdd").toByte(),
                json.getInt("btMaskLen").toByte(),
                hexStringToBytes(json.getString("btAryMaskData"))
            )
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("clearTagMask", "Clear tag mask.", input = ClearTagMaskInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"btMaskId\":0}", "{}")
    internal suspend fun handleClearTagMask(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.OPERATE_TAG_MASK) {
            helper.clearTagMask(json.getInt("btMaskId").toByte())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("getTagMask", "Get tag mask configuration.", output = RfidResponse::class)
    @HalExample("Example", "{}", "{\"id\":0,\"target\":0,\"action\":0,\"membank\":1,\"startAddress\":0,\"length\":0,\"value\":\"\"}")
    internal suspend fun handleGetTagMask(): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        awaitResult(CMD.OPERATE_TAG_MASK) {
            helper.getTagMask()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setImpinjSaveTagFocus", "Enable Impinj tag focus and save.", input = SetImpinjSaveTagFocusInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"blnOpen\":true}", "{}")
    internal suspend fun handleSetImpinjSaveTagFocus(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_AND_SAVE_IMPINJ_FAST_TID_TAG_FOCUS) {
            helper.setImpinjSaveTagFocus(json.getBoolean("blnOpen"))
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "The peripheral service is disconnected.")
    @HalError("timeout", "TIMEOUT", "No response from the RFID module within the timeout.")
    @HalCommand("setPowerDown", "Set power-down mode.", input = SetPowerDownInput::class, output = RfidResponse::class)
    @HalExample("Example", "{\"nIdleTime\":0,\"btUnit\":0}", "{}")
    internal suspend fun handleSetPowerDown(input: JsonObject): CommandResult = guarded {
        val helper = RFIDManager.getInstance().getHelper()
            ?: return@guarded CommandResult.unavailable("RFID helper not available")
        val json = JSONObject(input.toString())
        awaitResult(CMD.SET_READER_STATUS) {
            helper.setPowerDown(json.getInt("nIdleTime"), json.getInt("btUnit").toByte())
        }
    }

    @HalEvent("tagFound", "Tag detected during inventory.", payload = TagFoundPayload::class)
    @HalEventExample("Example", "{\"isNew\":true,\"epc\":\"E200001234567890\",\"pc\":\"3000\",\"rssi\":\"-45\",\"readCount\":1,\"time\":1234567890,\"antId\":0}")
    private fun emitTagFound(data: String) = emitEvent("sunmi.rfid.tagFound", data)

    @HalEvent("operationSuccess", "Async operation completed.", payload = RfidResponse::class)
    @HalEventExample("Example", "{\"dataCount\":10,\"count\":10,\"readRate\":50,\"commandDuration\":1000}")
    private fun emitOperationSuccess(data: String) = emitEvent("sunmi.rfid.operationSuccess", data)

    @HalEvent("operationError", "Async operation failed.", payload = OperationErrorPayload::class)
    @HalEventExample("Example", "{\"errorCode\":1,\"message\":\"Tag not found\"}")
    private fun emitOperationError(data: String) = emitEvent("sunmi.rfid.operationError", data)

    @HalEvent("deviceNotFound", "No RFID device found.", payload = DeviceNotFoundPayload::class)
    @HalEventExample("Example", "{\"message\":\"No RFID device found\"}")
    private fun emitDeviceNotFound(data: String) = emitEvent("sunmi.rfid.deviceNotFound", data)

    @HalEvent("deviceDisconnected", "RFID device connection lost.", payload = DeviceDisconnectedPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device disconnected\"}")
    private fun emitDeviceDisconnected(data: String) = emitEvent("sunmi.rfid.deviceDisconnected", data)

    @HalEvent("batteryLow", "RFID device battery low.", payload = BatteryLowPayload::class)
    @HalEventExample("Example", "{\"batteryPercent\":10}")
    private fun emitBatteryLow(data: String) = emitEvent("sunmi.rfid.batteryLow", data)

    @HalEvent("deviceOpened", "RFID device opened.", payload = DeviceOpenedPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device opened\"}")
    private fun emitDeviceOpened(data: String) = emitEvent("sunmi.rfid.deviceOpened", data)

    @HalEvent("deviceClosed", "RFID device closed.", payload = DeviceClosedPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device closed\"}")
    private fun emitDeviceClosed(data: String) = emitEvent("sunmi.rfid.deviceClosed", data)

    @HalEvent("deviceConnected", "RFID device connected.", payload = DeviceConnectedPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device connected\"}")
    private fun emitDeviceConnected(data: String) = emitEvent("sunmi.rfid.deviceConnected", data)

    @HalEvent("deviceDisconnectedBroadcast", "RFID device disconnected (broadcast).", payload = DeviceDisconnectedBroadcastPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device disconnected\"}")
    private fun emitDeviceDisconnectedBroadcast(data: String) = emitEvent("sunmi.rfid.deviceDisconnectedBroadcast", data)

    @HalEvent("readerBoot", "RFID reader booted.", payload = ReaderBootPayload::class)
    @HalEventExample("Example", "{\"message\":\"Reader booted\"}")
    private fun emitReaderBoot(data: String) = emitEvent("sunmi.rfid.readerBoot", data)

    @HalEvent("serialNumber", "Reader serial number received.", payload = SerialNumberPayload::class)
    @HalEventExample("Example", "{\"sn\":\"SN12345678\"}")
    private fun emitSerialNumber(data: String) = emitEvent("sunmi.rfid.serialNumber", data)

    @HalEvent("customSerialNumber", "Reader custom serial number received.", payload = CustomSerialNumberPayload::class)
    @HalEventExample("Example", "{\"customSn\":\"CSN12345678\"}")
    private fun emitCustomSerialNumber(data: String) = emitEvent("sunmi.rfid.customSerialNumber", data)

    @HalEvent("firmwareVersionBroadcast", "Firmware version received.", payload = FirmwareVersionBroadcastPayload::class)
    @HalEventExample("Example", "{\"firmwareVersion\":\"2.0.0\"}")
    private fun emitFirmwareVersionBroadcast(data: String) = emitEvent("sunmi.rfid.firmwareVersionBroadcast", data)

    @HalEvent("batteryVoltageBroadcast", "Battery voltage received.", payload = BatteryVoltageBroadcastPayload::class)
    @HalEventExample("Example", "{\"batteryVoltage\":3700}")
    private fun emitBatteryVoltageBroadcast(data: String) = emitEvent("sunmi.rfid.batteryVoltageBroadcast", data)

    @HalEvent("batteryPercentBroadcast", "Battery percentage received.", payload = BatteryPercentBroadcastPayload::class)
    @HalEventExample("Example", "{\"batteryPercent\":85}")
    private fun emitBatteryPercentBroadcast(data: String) = emitEvent("sunmi.rfid.batteryPercentBroadcast", data)

    @HalEvent("batteryCharging", "Battery charging status.", payload = BatteryChargingPayload::class)
    @HalEventExample("Example", "{\"charging\":true}")
    private fun emitBatteryCharging(data: String) = emitEvent("sunmi.rfid.batteryCharging", data)

    @HalEvent("batteryChargingNumTimes", "Battery charge cycle count.", payload = BatteryChargingNumTimesPayload::class)
    @HalEventExample("Example", "{\"numTimes\":100}")
    private fun emitBatteryChargingNumTimes(data: String) = emitEvent("sunmi.rfid.batteryChargingNumTimes", data)

    private val broadcastEvents by lazy {
        mapOf(
            "sunmi.rfid.deviceNotFound" to ::emitDeviceNotFound,
            "sunmi.rfid.deviceDisconnected" to ::emitDeviceDisconnected,
            "sunmi.rfid.batteryLow" to ::emitBatteryLow,
            "sunmi.rfid.deviceOpened" to ::emitDeviceOpened,
            "sunmi.rfid.deviceClosed" to ::emitDeviceClosed,
            "sunmi.rfid.deviceConnected" to ::emitDeviceConnected,
            "sunmi.rfid.deviceDisconnectedBroadcast" to ::emitDeviceDisconnectedBroadcast,
            "sunmi.rfid.readerBoot" to ::emitReaderBoot,
            "sunmi.rfid.serialNumber" to ::emitSerialNumber,
            "sunmi.rfid.customSerialNumber" to ::emitCustomSerialNumber,
            "sunmi.rfid.firmwareVersionBroadcast" to ::emitFirmwareVersionBroadcast,
            "sunmi.rfid.batteryVoltageBroadcast" to ::emitBatteryVoltageBroadcast,
            "sunmi.rfid.batteryPercentBroadcast" to ::emitBatteryPercentBroadcast,
            "sunmi.rfid.batteryCharging" to ::emitBatteryCharging,
            "sunmi.rfid.batteryChargingNumTimes" to ::emitBatteryChargingNumTimes,
        )
    }

    // --- Sync/Async helpers ---

    private suspend fun awaitResult(cmd: Byte, timeout: Long = 5000L, block: () -> Unit): CommandResult {
        val deferred = CompletableDeferred<String>()
        pendingOps[cmd] = deferred
        try {
            block()
            return CommandResult.Success(withTimeout(timeout) { deferred.await() })
        } catch (e: TimeoutCancellationException) {
            pendingOps.remove(cmd)
            return CommandResult.timeout("Operation timed out after ${timeout}ms")
        }
    }

    private fun emitEvent(event: String, payload: String) {
        eventCallback?.onEvent(event, payload)
    }

    private fun started(): CommandResult =
        CommandResult.Success(JSONObject().put("status", "started").toString())

    /**
     * Converts hex string (e.g. "AABBCCDD") to ByteArray.
     */
    private fun hexStringToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace(":", "")
        if (clean.isEmpty()) return ByteArray(0)
        return ByteArray(clean.length / 2) {
            clean.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * Serializes DataParameter from onSuccess callback to JSON.
     */
    private fun buildSuccessPayload(cmd: Byte, params: DataParameter?): String {
        val obj = JSONObject()
        if (params == null) return obj.toString()
        // Inventory stats
        params.getInt(ParamCts.DATA_COUNT, -1).takeIf { it >= 0 }?.let { obj.put("dataCount", it) }
        params.getInt(ParamCts.COUNT, -1).takeIf { it >= 0 }?.let { obj.put("count", it) }
        params.getInt(ParamCts.READ_RATE, -1).takeIf { it >= 0 }?.let { obj.put("readRate", it) }
        params.getInt(ParamCts.COMMAND_DURATION, -1).takeIf { it >= 0 }?.let { obj.put("commandDuration", it) }
        params.getLong(ParamCts.START_TIME, -1L).takeIf { it >= 0 }?.let { obj.put("startTime", it) }
        params.getLong(ParamCts.END_TIME, -1L).takeIf { it >= 0 }?.let { obj.put("endTime", it) }
        // Tag data
        params.getString(ParamCts.TAG_PC)?.let { obj.put("pc", it) }
        params.getString(ParamCts.TAG_EPC)?.let { obj.put("epc", it) }
        params.getString(ParamCts.TAG_CRC)?.let { obj.put("crc", it) }
        params.getString(ParamCts.TAG_TID)?.let { obj.put("tid", it) }
        params.getString(ParamCts.TAG_DATA)?.let { obj.put("data", it) }
        params.getInt(ParamCts.TAG_DATA_LEN, -1).takeIf { it >= 0 }?.let { obj.put("dataLen", it) }
        params.getString(ParamCts.TAG_ACCESS_EPC_MATCH)?.let { obj.put("epcFilter", it) }
        params.getInt(ParamCts.TAG_READ_COUNT, -1).takeIf { it >= 0 }?.let { obj.put("readCount", it) }
        params.getString(ParamCts.TAG_RSSI)?.let { obj.put("rssi", it) }
        // 6B specific
        params.getString(ParamCts.TAG_UID)?.let { obj.put("uid", it) }
        // Antenna
        params.getByte(ParamCts.ANT_ID, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("antId", it.toInt()) }
        // FastTID / lock / tag status
        params.getByte(ParamCts.TAG_MONZA_STATUS, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("fastTidStatus", it.toInt()) }
        params.getByte(ParamCts.TAG_STATUS, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("lockStatus", it.toInt()) }
        // Reader config results
        params.getByte(ParamCts.WORK_ANTENNA, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("workAntenna", it.toInt()) }
        params.getString(ParamCts.ARY_OUTPUT_POWER)?.let { obj.put("outputPower", it) }
        params.getByte(ParamCts.FREQUENCY_REGION, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("frequencyRegion", it.toInt()) }
        params.getByte(ParamCts.FREQUENCY_START, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("frequencyStart", it.toInt()) }
        params.getByte(ParamCts.FREQUENCY_END, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("frequencyEnd", it.toInt()) }
        params.getByte(ParamCts.USER_DEFINE_CHANNEL_QUANTITY, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("userDefineChannelQuantity", it.toInt()) }
        params.getInt(ParamCts.USER_DEFINE_START_FREQUENCY, -1).takeIf { it >= 0 }?.let { obj.put("userDefineStartFrequency", it) }
        params.getByte(ParamCts.USER_DEFINE_FREQUENCY_INTERVAL, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("userDefineFrequencyInterval", it.toInt()) }
        params.getByte(ParamCts.PLUS_MINUS, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("plusMinus", it.toInt()) }
        params.getByte(ParamCts.TEMPERATURE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("temperature", it.toInt()) }
        params.getByte(ParamCts.GP_IO_1_VALUE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("gpio1", it.toInt()) }
        params.getByte(ParamCts.GP_IO_2_VALUE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("gpio2", it.toInt()) }
        params.getByte(ParamCts.ANT_CONNECTION_DETECTOR, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("antConnectionDetector", it.toInt()) }
        params.getString(ParamCts.READER_IDENTIFIER)?.let { obj.put("readerIdentifier", it) }
        params.getByte(ParamCts.RF_LINK_PROFILE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("rfLinkProfile", it.toInt()) }
        params.getByte(ParamCts.RF_PORT_RETURN_LOSS, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("rfPortReturnLoss", it.toInt()) }
        params.getByte(ParamCts.BEEP_MODE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("beepMode", it.toInt()) }
        params.getByte(ParamCts.SCAN_TYPE, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("scanType", it.toInt()) }
        params.getString(ParamCts.SN)?.let { obj.put("sn", it) }
        params.getString(ParamCts.FIRMWARE_VERSION)?.let { obj.put("firmwareVersion", it) }
        params.getString(ParamCts.FIRMWARE_MAIN_VERSION)?.let { obj.put("firmwareMainVersion", it) }
        params.getString(ParamCts.FIRMWARE_MIN_VERSION)?.let { obj.put("firmwareMinVersion", it) }
        params.getString(ParamCts.BATTERY_VOLTAGE)?.let { obj.put("batteryVoltage", it) }
        params.getString(ParamCts.BATTERY_REMAINING_PERCENT)?.let { obj.put("batteryRemainingPercent", it) }
        params.getString(ParamCts.BATTERY_CHARGING)?.let { obj.put("batteryCharging", it) }
        params.getString(ParamCts.BATTERY_CHARGING_NUM_TIMES)?.let { obj.put("batteryChargingNumTimes", it) }
        // Tag mask
        params.getByte(ParamCts.MASK_ID, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("id", it.toInt()) }
        params.getInt(ParamCts.MASK_COUNT, -1).takeIf { it >= 0 }?.let { obj.put("count", it) }
        params.getByte(ParamCts.MASK_TARGET, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("target", it.toInt()) }
        params.getByte(ParamCts.MASK_ACTION, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("action", it.toInt()) }
        params.getByte(ParamCts.MASK_MEMBANK, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("membank", it.toInt()) }
        params.getByte(ParamCts.MASK_START_ADD, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("startAddress", it.toInt()) }
        params.getByte(ParamCts.MASK_LEN, (-1).toByte()).takeIf { it >= 0 }?.let { obj.put("length", it.toInt()) }
        params.getString(ParamCts.MASK_VALUE)?.let { obj.put("value", it) }
        return obj.toString()
    }

    /**
     * Serializes DataParameter from onTag callback to JSON.
     */
    private fun buildTagPayload(cmd: Byte, isNew: Boolean, tag: DataParameter?): String {
        val obj = JSONObject()
        obj.put("isNew", isNew)
        if (tag == null) return obj.toString()
        // 6C tag fields
        tag.getString(ParamCts.TAG_PC)?.let { obj.put("pc", it) }
        tag.getString(ParamCts.TAG_EPC)?.let { obj.put("epc", it) }
        tag.getString(ParamCts.TAG_CRC)?.let { obj.put("crc", it) }
        tag.getString(ParamCts.TAG_TID)?.let { obj.put("tid", it) }
        tag.getString(ParamCts.TAG_RSSI)?.let { obj.put("rssi", it) }
        tag.getString(ParamCts.TAG_FREQ)?.let { obj.put("freq", it) }
        tag.getInt(ParamCts.TAG_READ_COUNT, 0).let { obj.put("readCount", it) }
        tag.getLong(ParamCts.TAG_TIME, 0L).let { obj.put("time", it) }
        // 6B tag fields
        tag.getString(ParamCts.TAG_UID)?.let { obj.put("uid", it) }
        // Antenna
        tag.getByte(ParamCts.ANT_ID, 0).let { obj.put("antId", it.toInt() and 0xFF) }
        // Switch pattern antenna counts
        tag.getInt(ParamCts.TAG_ANT_1, -1).takeIf { it >= 0 }?.let { obj.put("ant1Count", it) }
        tag.getInt(ParamCts.TAG_ANT_2, -1).takeIf { it >= 0 }?.let { obj.put("ant2Count", it) }
        tag.getInt(ParamCts.TAG_ANT_3, -1).takeIf { it >= 0 }?.let { obj.put("ant3Count", it) }
        tag.getInt(ParamCts.TAG_ANT_4, -1).takeIf { it >= 0 }?.let { obj.put("ant4Count", it) }
        return obj.toString()
    }

    // --- Descriptor ---

    companion object {
        const val EVENT_TAG_FOUND = "sunmi.rfid.tagFound"
        const val EVENT_OPERATION_SUCCESS = "sunmi.rfid.operationSuccess"
        const val EVENT_OPERATION_ERROR = "sunmi.rfid.operationError"
    }
}
