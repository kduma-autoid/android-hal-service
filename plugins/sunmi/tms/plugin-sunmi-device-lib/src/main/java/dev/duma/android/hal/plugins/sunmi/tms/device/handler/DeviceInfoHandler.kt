package dev.duma.android.hal.plugins.sunmi.tms.device.handler

import com.sunmi.tms.api.TMSApi
import com.sunmi.tmsmaster.aidl.deviceinfo.BatteryInfo
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.device.*

@HalHandler(SunmiTmsDevicePlugin::class)
internal class DeviceInfoHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getSerialNo", "Gets device serial number", group = "Device Info", output = DeviceInfoGetSerialNoOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"XXXXXXXXXXXX\"}")
    suspend fun getSerialNo(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.serialNo).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getModel", "Gets device model", group = "Device Info", output = DeviceInfoGetModelOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"T2s\"}")
    suspend fun getModel(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.model).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getManufacture", "Gets device manufacturer name", group = "Device Info", output = DeviceInfoGetManufactureOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"SUNMI\"}")
    suspend fun getManufacture(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.manufacture).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getBrand", "Gets device brand", group = "Device Info", output = DeviceInfoGetBrandOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"SUNMI\"}")
    suspend fun getBrand(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.brand).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getAndroidOSVersion", "Gets Android OS version", group = "Device Info", output = DeviceInfoGetAndroidOSVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"11\"}")
    suspend fun getAndroidOSVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.androidOSVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getAndroidKernelVersion", "Gets Android kernel version", group = "Device Info", output = DeviceInfoGetAndroidKernelVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"4.14.98\"}")
    suspend fun getAndroidKernelVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.androidKernelVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getROMVersion", "Gets ROM version", group = "Device Info", output = DeviceInfoGetROMVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"1.0.0\"}")
    suspend fun getROMVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.romVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getFirmwareVersion", "Gets firmware version", group = "Device Info", output = DeviceInfoGetFirmwareVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"1.0.0\"}")
    suspend fun getFirmwareVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.firmwareVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getHardwareVersion", "Gets hardware version", group = "Device Info", output = DeviceInfoGetHardwareVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"1.0.0\"}")
    suspend fun getHardwareVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.hardwareVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getSDKVersion", "Gets Android SDK version", group = "Device Info", output = DeviceInfoGetSDKVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"30\"}")
    suspend fun getSDKVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.sdkVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getSunmiOsVersion", "Gets Sunmi OS version", group = "Device Info", output = DeviceInfoGetSunmiOsVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"3.0.0\"}")
    suspend fun getSunmiOsVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.sunmiOsVersion).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getSystemBuildDisplayId", "Gets system build DisplayId", group = "Device Info", output = DeviceInfoGetSystemBuildDisplayIdOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"T2s_TW_V1.0.0_20230101\"}")
    suspend fun getSystemBuildDisplayId(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.systemBuildDisplayId).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getMemoryOccupation", "Gets used system memory in bytes", group = "Device Info", output = DeviceInfoGetMemoryOccupationOutput::class)
    @HalExample("Example", "{}", "{\"result\":1073741824}")
    suspend fun getMemoryOccupation(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.memoryOccupation).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getMac", "Gets Wi-Fi MAC address (Wi-Fi must be on)", group = "Device Info", output = DeviceInfoGetMacOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"AA:BB:CC:DD:EE:FF\"}")
    suspend fun getMac(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.mac).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getDeviceBluetoothMacAddress", "Gets Bluetooth MAC address (BT must be connected)", group = "Device Info", output = DeviceInfoGetDeviceBluetoothMacAddressOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"AA:BB:CC:DD:EE:FF\"}")
    suspend fun getDeviceBluetoothMacAddress(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.deviceBluetoothMacAddress).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getIpAddresses", "Gets device IP addresses", group = "Device Info", output = DeviceInfoGetIpAddressesOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"192.168.1.100\"}")
    suspend fun getIpAddresses(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.ipAddresses).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getIMEI", "Gets IMEI (slot 1)", group = "Device Info", output = DeviceInfoGetIMEIOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"123456789012345\"}")
    suspend fun getIMEI(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.imei).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getIMSI", "Gets IMSI (preferred SIM)", group = "Device Info", output = DeviceInfoGetIMSIOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"123456789012345\"}")
    suspend fun getIMSI(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.imsi).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.isFinancialDevice", "Checks if device is financial-certified", group = "Device Info", output = DeviceInfoIsFinancialDeviceOutput::class)
    @HalExample("Example", "{}", "{\"result\":false}")
    suspend fun isFinancialDevice(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.isFinancialDevice).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.isInnerScannerSupported", "Checks if built-in scanner is supported", group = "Device Info", output = DeviceInfoIsInnerScannerSupportedOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isInnerScannerSupported(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.isInnerScannerSupported).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.isInnerPrinterSupported", "Checks if built-in printer is supported", group = "Device Info", output = DeviceInfoIsInnerPrinterSupportedOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isInnerPrinterSupported(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.isInnerPrinterSupported).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getGmsFlag", "Checks if device has GMS (Google Mobile Services)", group = "Device Info", output = DeviceInfoGetGmsFlagOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun getGmsFlag(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.gmsFlag).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getIMEIBySlotIndex", "Gets IMEI for specific SIM slot", group = "Device Info", input = DeviceInfoGetIMEIBySlotIndexInput::class, output = DeviceInfoGetIMEIBySlotIndexOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":\"123456789012345\"}")
    suspend fun getIMEIBySlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getIMEIBySlotIndex(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getIMSIBySlotIndex", "Gets IMSI for specific SIM slot", group = "Device Info", input = DeviceInfoGetIMSIBySlotIndexInput::class, output = DeviceInfoGetIMSIBySlotIndexOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":\"123456789012345\"}")
    suspend fun getIMSIBySlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getIMSIBySlotIndex(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getFullICCID", "Gets full ICCID for SIM slot", group = "Device Info", input = DeviceInfoGetFullICCIDInput::class, output = DeviceInfoGetFullICCIDOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":\"89860000000000000000\"}")
    suspend fun getFullICCID(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getFullICCID(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getSystemProperty", "Gets system property by key", group = "Device Info", input = DeviceInfoGetSystemPropertyInput::class, output = DeviceInfoGetSystemPropertyOutput::class)
    @HalExample("Example", "{\"key\":\"ro.product.model\"}", "{\"result\":\"T2s\"}")
    suspend fun getSystemProperty(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getSystemProperty(json.getString("key"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.verifyCrp", "Verifies CRP package. Blocking operation.", group = "Device Info", experimental = true, input = DeviceInfoVerifyCrpInput::class, output = DeviceInfoVerifyCrpOutput::class)
    @HalExample("Example", "{\"filePath\":\"/sdcard/file.crp\"}", "{\"result\":true}")
    suspend fun verifyCrp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            withContext(Dispatchers.IO) {
                CommandResult.Success(JSONObject().put("result", api.deviceInfo.verifyCrp(json.getString("filePath"))).toString())
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.installCrp", "Installs CRP package. Blocking operation.", group = "Device Info", experimental = true, superRequired = true, input = DeviceInfoInstallCrpInput::class, output = DeviceInfoInstallCrpOutput::class)
    @HalExample("Example", "{\"filePath\":\"/sdcard/file.crp\"}", "{\"result\":true}")
    suspend fun installCrp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            withContext(Dispatchers.IO) {
                CommandResult.Success(JSONObject().put("result", api.deviceInfo.installCrp(json.getString("filePath"))).toString())
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getCrpType", "Gets CRP type (0=custom, 1=general)", group = "Device Info", experimental = true, input = DeviceInfoGetCrpTypeInput::class, output = DeviceInfoGetCrpTypeOutput::class)
    @HalExample("Example", "{\"filePath\":\"/sdcard/file.crp\"}", "{\"result\":0}")
    suspend fun getCrpType(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getCrpType(json.getString("filePath"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getCrpVersion", "Gets installed CRP version", group = "Device Info", experimental = true, input = DeviceInfoGetCrpVersionInput::class, output = DeviceInfoGetCrpVersionOutput::class)
    @HalExample("Example", "{\"crpType\":0}", "{\"result\":\"1.0.0\"}")
    suspend fun getCrpVersion(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceInfo.getCrpVersion(json.getInt("crpType"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getPciHardwareVersion", "Gets the PCI hardware version", group = "Device Info", output = DeviceInfoGetPciHardwareVersionOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"1.0.0\"}")
    suspend fun getPciHardwareVersion(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceInfo.getPciHardwareVersion()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_info.getBatteryInfo", "Gets detailed battery information (level, status, capacity, health, cycle count, etc.)", group = "Device Info", output = DeviceInfoGetBatteryInfoOutput::class)
    @HalExample("Example", "{}", "{\"result\":{\"batteryLevel\":85,\"batteryStatus\":2,\"batteryHealth\":2,\"batteryCycleCount\":120,\"isSupportBattery\":1}}")
    suspend fun getBatteryInfo(): CommandResult =
        CommandResult.Success(JSONObject().put("result", batteryInfoToJson(api.deviceInfo.getBatteryInfo())).toString())

    private fun batteryInfoToJson(info: BatteryInfo?): JSONObject {
        val obj = JSONObject()
        if (info == null) return obj
        return obj
            .put("batteryLevel", info.batteryLevel)
            .put("batteryStatus", info.batteryStatus)
            .put("batteryVoltage", info.batteryVoltage)
            .put("batteryCurrent", info.batteryCurrent)
            .put("batteryTemperature", info.batteryTemperature)
            .put("batteryFullCharge", info.batteryFullCharge)
            .put("batteryModelName", info.batteryModelName)
            .put("batterySn", info.batterySn)
            .put("batteryPartNumber", info.batteryPartNumber)
            .put("batteryProductionTime", info.batteryProductionTime)
            .put("batteryFirstUseTime", info.batteryFirstUseTime)
            .put("batteryMaxCapacity", info.batteryMaxCapacity)
            .put("batteryCurrentCapacityFCC", info.batteryCurrentCapacityFCC)
            .put("batteryCurrentCapacity", info.batteryCurrentCapacity)
            .put("batteryHealth", info.batteryHealth)
            .put("batteryCycleCount", info.batteryCycleCount)
            .put("batteryManufacturer", info.batteryManufacturer)
            .put("isSupportBattery", info.isSupportBattery)
            .put("batteryChargeVoltage", info.batteryChargeVoltage)
    }
}
