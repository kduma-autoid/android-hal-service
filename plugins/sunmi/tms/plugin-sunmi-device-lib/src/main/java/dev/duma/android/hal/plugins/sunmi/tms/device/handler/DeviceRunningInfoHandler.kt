package dev.duma.android.hal.plugins.sunmi.tms.device.handler

import com.sunmi.tms.api.TMSApi
import com.sunmi.tmsmaster.aidl.devicerunninginfo.listener.GPSLocationListener
import com.sunmi.tmsmaster.aidl.devicerunninginfo.listener.NetworkLocationListener
import dev.duma.android.hal.contract.CommandResult
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.device.*

@HalHandler(SunmiTmsDevicePlugin::class)
internal class DeviceRunningInfoHandler(
    private val api: TMSApi,
    private val emitEvent: (String, String) -> Unit
) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getGPSLocation", "Gets cached GPS location", group = "Runtime", output = RuntimeGetGPSLocationOutput::class)
    @HalExample("Example", "{}", "{\"result\":{\"longitude\":\"116.397128\",\"latitude\":\"39.916527\",\"altitude\":\"50.0\",\"speed\":\"0.0\",\"bearing\":\"0.0\"}}")
    suspend fun getGPSLocation(): CommandResult = run {
        val location = api.deviceRunningInfo.gpsLocation
        if (location == null) {
            CommandResult.Success()
        } else {
            val obj = JSONObject()
            for ((k, v) in location) { obj.put(k.toString(), v) }
            CommandResult.Success(obj.toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getGPSLocationWithTimeout", "Gets real-time GPS location. Async — emits gpsLocationChanged event.", group = "Runtime", input = RuntimeGetGPSLocationWithTimeoutInput::class)
    @HalExample("Example", "{\"timeout\":10000}")
    suspend fun getGPSLocationWithTimeout(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val timeout = json.getLong("timeout")
            api.deviceRunningInfo.getGPSLocationWithTimeout(object : GPSLocationListener.Stub() {
                override fun onGPSLocationChanged(location: MutableMap<Any?, Any?>?) {
                    if (location != null) {
                        val obj = JSONObject()
                        location.forEach { (k, v) -> obj.put(k.toString(), v) }
                        emitGpsLocationChanged( obj.toString())
                    }
                }
            }, timeout)
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getNetworkLocationWithTimeout", "Gets real-time network-based location. Async — emits networkLocationChanged event.", group = "Runtime", input = RuntimeGetNetworkLocationWithTimeoutInput::class)
    @HalExample("Example", "{\"timeout\":10000}")
    suspend fun getNetworkLocationWithTimeout(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val timeout = json.getLong("timeout")
            api.deviceRunningInfo.getNetworkLocationWithTimeout(object : NetworkLocationListener.Stub() {
                override fun onLocationChanged(location: MutableMap<Any?, Any?>?) {
                    if (location != null) {
                        val obj = JSONObject()
                        location.forEach { (k, v) -> obj.put(k.toString(), v) }
                        emitNetworkLocationChanged( obj.toString())
                    }
                }
            }, timeout)
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getBatteryCapacity", "Gets battery level percentage string", group = "Runtime", output = RuntimeGetBatteryCapacityOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"85%\"}")
    suspend fun getBatteryCapacity(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.batteryCapacity).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getRamTotalSize", "Gets total RAM in bytes", group = "Runtime", output = RuntimeGetRamTotalSizeOutput::class)
    @HalExample("Example", "{}", "{\"result\":4294967296}")
    suspend fun getRamTotalSize(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.ramTotalSize).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getRamUsedSize", "Gets used RAM in bytes", group = "Runtime", output = RuntimeGetRamUsedSizeOutput::class)
    @HalExample("Example", "{}", "{\"result\":2147483648}")
    suspend fun getRamUsedSize(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.ramUsedSize).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getRomTotalSize", "Gets total storage capacity in bytes", group = "Runtime", output = RuntimeGetRomTotalSizeOutput::class)
    @HalExample("Example", "{}", "{\"result\":32212254720}")
    suspend fun getRomTotalSize(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.romTotalSize).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getRomUsedSize", "Gets used storage capacity in bytes", group = "Runtime", output = RuntimeGetRomUsedSizeOutput::class)
    @HalExample("Example", "{}", "{\"result\":16106127360}")
    suspend fun getRomUsedSize(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.romUsedSize).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getCpuUsage", "Gets CPU usage percentage", group = "Runtime", output = RuntimeGetCpuUsageOutput::class)
    @HalExample("Example", "{}", "{\"result\":10.5}")
    suspend fun getCpuUsage(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.cpuUsage).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("runtime.getTurnOnMills", "Gets device boot time in milliseconds", group = "Runtime", output = RuntimeGetTurnOnMillsOutput::class)
    @HalExample("Example", "{}", "{\"result\":1234567890}")
    suspend fun getTurnOnMills(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceRunningInfo.turnOnMills).toString())

    @HalEvent("runtime.gpsLocationChanged", "Real-time GPS result from getGPSLocationWithTimeout", group = "Runtime", payload = RuntimeGpsLocationChangedPayload::class)
    @HalEventExample("Example", "{\"longitude\":\"116.397128\",\"latitude\":\"39.916527\",\"altitude\":\"50.0\",\"speed\":\"0.0\",\"bearing\":\"0.0\"}")
    private fun emitGpsLocationChanged(payload: String) = emitEvent("sunmi.tms.device.runtime.gpsLocationChanged", payload)

    @HalEvent("runtime.networkLocationChanged", "Real-time network-based location result from getNetworkLocationWithTimeout", group = "Runtime", payload = RuntimeNetworkLocationChangedPayload::class)
    @HalEventExample("Example", "{\"longitude\":\"116.397128\",\"latitude\":\"39.916527\",\"altitude\":\"50.0\",\"speed\":\"0.0\",\"bearing\":\"0.0\"}")
    private fun emitNetworkLocationChanged(payload: String) = emitEvent("sunmi.tms.device.runtime.networkLocationChanged", payload)
}
