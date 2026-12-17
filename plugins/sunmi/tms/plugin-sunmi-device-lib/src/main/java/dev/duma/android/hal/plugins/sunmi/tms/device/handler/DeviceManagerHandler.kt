package dev.duma.android.hal.plugins.sunmi.tms.device.handler

import android.os.Bundle
import com.sunmi.tms.api.TMSApi
import com.sunmi.tmsmaster.aidl.result.IResultCallback
import dev.duma.android.hal.plugins.sunmi.tms.support.RgbLedSupport
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.device.*

@HalHandler(SunmiTmsDevicePlugin::class)
internal class DeviceManagerHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setSystemTime", "Sets device system time", group = "Device Manager", superRequired = true, input = DeviceManagerSetSystemTimeInput::class)
    @HalExample("Example", "{\"second\":0,\"minute\":0,\"hour\":12,\"day\":1,\"month\":1,\"year\":2026}")
    suspend fun setSystemTime(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setSystemTime(
                json.getInt("second"), json.getInt("minute"), json.getInt("hour"),
                json.getInt("day"), json.getInt("month"), json.getInt("year")
            )
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.powerReboot", "Restarts the device", group = "Device Manager", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun powerReboot(): CommandResult {
        api.deviceManager.powerReboot()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.shutdown", "Shuts down the device", group = "Device Manager", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun shutdown(): CommandResult {
        api.deviceManager.shutdown()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setTimeZone", "Sets device time zone", group = "Device Manager", superRequired = true, input = DeviceManagerSetTimeZoneInput::class)
    @HalExample("Example", "{\"timeZone\":\"Asia/Shanghai\"}")
    suspend fun setTimeZone(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setTimeZone(json.getString("timeZone")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.factoryReset", "Restores factory settings", group = "Device Manager", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun factoryReset(): CommandResult {
        api.deviceManager.factoryReset()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.toSleep", "Puts device to sleep mode", group = "Device Manager")
    @HalExample("Example", "{}")
    suspend fun toSleep(): CommandResult {
        api.deviceManager.toSleep()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.toWakeUp", "Wakes up the device", group = "Device Manager")
    @HalExample("Example", "{}")
    suspend fun toWakeUp(): CommandResult {
        api.deviceManager.toWakeUp()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setBootAnimation", "Sets boot animation from ZIP file", group = "Device Manager", experimental = true, superRequired = true, input = DeviceManagerSetBootAnimationInput::class)
    @HalExample("Example", "{\"filePath\":\"/sdcard/bootanimation.zip\"}")
    suspend fun setBootAnimation(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setBootAnimation(json.getString("filePath")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableBluetooth", "Enables or disables Bluetooth", group = "Device Manager", input = DeviceManagerEnableBluetoothInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableBluetooth(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableBluetooth(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.switchBTModuleEnable", "Shows or hides Bluetooth module in settings", group = "Device Manager", input = DeviceManagerSwitchBTModuleEnableInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun switchBTModuleEnable(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.switchBTModuleEnable(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.isBTModuleEnabled", "Checks if Bluetooth module is enabled in settings", group = "Device Manager", output = DeviceManagerIsBTModuleEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isBTModuleEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.isBTModuleEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setCustomKeyFunction", "Sets custom key function mapping", group = "Device Manager", superRequired = true, input = DeviceManagerSetCustomKeyFunctionInput::class)
    @HalExample("Example", "{\"key\":\"volume_1\",\"type\":\"none\",\"value\":\"volume_up\"}")
    suspend fun setCustomKeyFunction(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setCustomKeyFunction(
                json.getString("key"), json.getString("type"), json.getString("value")
            )
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setPowerButtonEnabled", "Enables or disables power button short-press", group = "Device Manager", superRequired = true, input = DeviceManagerSetPowerButtonEnabledInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    suspend fun setPowerButtonEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setPowerButtonEnabled(json.getBoolean("enabled")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.isPowerButtonEnabled", "Checks power button short-press state", group = "Device Manager", output = DeviceManagerIsPowerButtonEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isPowerButtonEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.isPowerButtonEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setWallpaper", "Sets device wallpaper from image file", group = "Device Manager", superRequired = true, input = DeviceManagerSetWallpaperInput::class)
    @HalExample("Example", "{\"filePath\":\"/sdcard/wallpaper.png\"}")
    suspend fun setWallpaper(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setWallpaper(json.getString("filePath")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setScreenBrightness", "Sets screen brightness (0-255)", group = "Device Manager", input = DeviceManagerSetScreenBrightnessInput::class)
    @HalExample("Example", "{\"value\":128}")
    suspend fun setScreenBrightness(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setScreenBrightness(json.getInt("value")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getScreenBrightness", "Gets current screen brightness value", group = "Device Manager", output = DeviceManagerGetScreenBrightnessOutput::class)
    @HalExample("Example", "{}", "{\"result\":128}")
    suspend fun getScreenBrightness(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.screenBrightness).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setScreenTimeout", "Sets screen timeout in milliseconds", group = "Device Manager", input = DeviceManagerSetScreenTimeoutInput::class)
    @HalExample("Example", "{\"timeout\":30000}")
    suspend fun setScreenTimeout(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setScreenTimeout(json.getInt("timeout")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setBrightnessMode", "Sets auto-brightness mode (0=manual, 1=auto)", group = "Device Manager", input = DeviceManagerSetBrightnessModeInput::class)
    @HalExample("Example", "{\"mode\":0}")
    suspend fun setBrightnessMode(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setBrightnessMode(json.getInt("mode")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getMinimumScreenBrightnessSetting", "Gets minimum settable screen brightness", group = "Device Manager", output = DeviceManagerGetMinimumScreenBrightnessSettingOutput::class)
    @HalExample("Example", "{}", "{\"result\":10}")
    suspend fun getMinimumScreenBrightnessSetting(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.minimumScreenBrightnessSetting).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getMaximumScreenBrightnessSetting", "Gets maximum settable screen brightness", group = "Device Manager", output = DeviceManagerGetMaximumScreenBrightnessSettingOutput::class)
    @HalExample("Example", "{}", "{\"result\":255}")
    suspend fun getMaximumScreenBrightnessSetting(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.maximumScreenBrightnessSetting).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setDeviceOwner", "Sets device owner app", group = "Device Manager", experimental = true, superRequired = true, input = DeviceManagerSetDeviceOwnerInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"classFullPathName\":\"com.example.app.AdminReceiver\"}")
    suspend fun setDeviceOwner(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setDeviceOwner(
                json.getString("packageName"), json.getString("classFullPathName")
            )
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.clearDeviceOwner", "Clears device owner", group = "Device Manager", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun clearDeviceOwner(): CommandResult {
        api.deviceManager.clearDeviceOwner()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableAutoTime", "Enables or disables auto time sync", group = "Device Manager", input = DeviceManagerEnableAutoTimeInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableAutoTime(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableAutoTime(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableAutoTimeZone", "Enables or disables auto timezone", group = "Device Manager", input = DeviceManagerEnableAutoTimeZoneInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableAutoTimeZone(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableAutoTimeZone(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableLocation", "Enables or disables location services", group = "Device Manager", input = DeviceManagerEnableLocationInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableLocation(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableLocation(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.set24Hour", "Sets 24-hour time format", group = "Device Manager", input = DeviceManagerSet24HourInput::class)
    @HalExample("Example", "{\"is24Hour\":true}")
    suspend fun set24Hour(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.set24Hour(json.getBoolean("is24Hour")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setAirplaneMode", "Enables or disables airplane mode", group = "Device Manager", input = DeviceManagerSetAirplaneModeInput::class)
    @HalExample("Example", "{\"open\":true}")
    suspend fun setAirplaneMode(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setAirplaneMode(json.getBoolean("open")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setPhysicKeyEnabled", "Sets physical key availability (type: 0=Fn, 1=*)", group = "Device Manager", experimental = true, input = DeviceManagerSetPhysicKeyEnabledInput::class)
    @HalExample("Example", "{\"type\":0,\"enable\":true}")
    suspend fun setPhysicKeyEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.setPhysicKeyEnabled(json.getInt("type"), json.getBoolean("enable"))
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getPhysicKeyEnabled", "Gets physical key availability (type: 0=Fn, 1=*)", group = "Device Manager", experimental = true, input = DeviceManagerGetPhysicKeyEnabledInput::class, output = DeviceManagerGetPhysicKeyEnabledOutput::class)
    @HalExample("Example", "{\"type\":0}", "{\"result\":true}")
    suspend fun getPhysicKeyEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceManager.getPhysicKeyEnabled(json.getInt("type"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableGPS", "Enables or disables GPS", group = "Device Manager", input = DeviceManagerEnableGPSInput::class)
    @HalExample("Example", "{\"isEnable\":true}")
    suspend fun enableGPS(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableGPS(json.getBoolean("isEnable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableWIFI", "Enables or disables Wi-Fi", group = "Device Manager", input = DeviceManagerEnableWIFIInput::class)
    @HalExample("Example", "{\"isEnable\":true}")
    suspend fun enableWIFI(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableWIFI(json.getBoolean("isEnable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.enableNFC", "Enables or disables NFC", group = "Device Manager", input = DeviceManagerEnableNFCInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableNFC(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.deviceManager.enableNFC(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getDeviceDockStatus", "Gets the device dock/cradle status", group = "Device Manager", experimental = true, output = DeviceManagerGetDeviceDockStatusOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun getDeviceDockStatus(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.getDeviceDockStatus()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getDefaultUsbMode", "Gets the default USB mode", group = "Device Manager", experimental = true, output = DeviceManagerGetDefaultUsbModeOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun getDefaultUsbMode(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.getDefaultUsbMode()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setDefaultUsbMode", "Sets the default USB mode", group = "Device Manager", experimental = true, superRequired = true, input = DeviceManagerSetDefaultUsbModeInput::class, output = DeviceManagerSetDefaultUsbModeOutput::class)
    @HalExample("Example", "{\"mode\":0}", "{\"result\":0}")
    suspend fun setDefaultUsbMode(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceManager.setDefaultUsbMode(json.getLong("mode"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.supportsBuiltinLed", "Reports built-in RGB LED support (CPad). status: supported | unsupported | invalid_rom | no_service | <code>", group = "Device Manager", output = DeviceManagerSupportsBuiltinLedOutput::class)
    @HalExample("Example", "{}", "{\"result\":true,\"status\":\"supported\"}")
    suspend fun supportsBuiltinLed(): CommandResult = run {
        val code = RgbLedSupport.status(api.deviceManager)
        CommandResult.Success(
            JSONObject().put("result", code == 0).put("status", mapRgbLedStatus(code)).toString()
        )
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.getNfcReaderCardemulationStatus", "Gets the NFC reader card-emulation status", group = "Device Manager", experimental = true, output = DeviceManagerGetNfcReaderCardemulationStatusOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun getNfcReaderCardemulationStatus(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.deviceManager.getNfcReaderCardemulationStatus()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.setNfcReaderCardemulationStatus", "Sets the NFC reader card-emulation status", group = "Device Manager", experimental = true, superRequired = true, input = DeviceManagerSetNfcReaderCardemulationStatusInput::class, output = DeviceManagerSetNfcReaderCardemulationStatusOutput::class)
    @HalExample("Example", "{\"status\":1}", "{\"result\":0}")
    suspend fun setNfcReaderCardemulationStatus(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.deviceManager.setNfcReaderCardemulationStatus(json.getInt("status"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.deleteTTSVoicePackageCache", "Deletes cached TTS voice packages by name", group = "Device Manager", experimental = true, input = DeviceManagerDeleteTTSVoicePackageCacheInput::class, output = DeviceManagerDeleteTTSVoicePackageCacheOutput::class)
    @HalExample("Example", "{\"names\":[\"en-US\",\"zh-CN\"]}", "{\"result\":0}")
    suspend fun deleteTTSVoicePackageCache(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("names")
            val names = (0 until arr.length()).map { arr.getString(it) }
            CommandResult.Success(JSONObject().put("result", api.deviceManager.deleteTTSVoicePackageCache(names)).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("device_manager.installTTSVoicePackage", "Installs a TTS voice package. Async — resolves with the result Bundle.", group = "Device Manager", experimental = true, superRequired = true, input = DeviceManagerInstallTTSVoicePackageInput::class, output = DeviceManagerInstallTTSVoicePackageOutput::class)
    @HalExample("Example", "{\"type\":0,\"path\":\"/sdcard/tts.zip\"}", "{\"result\":0}")
    suspend fun installTTSVoicePackage(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val type = json.getInt("type")
            val path = json.getString("path")
            suspendCancellableCoroutine { cont ->
                api.deviceManager.installTTSVoicePackage(type, path, object : IResultCallback.Stub() {
                    override fun onCall(result: Bundle?) {
                        cont.resume(CommandResult.Success(bundleToJson(result).toString()))
                    }
                })
            }
        }
    }

    /** Maps the isSupportRgbLed() status code to a stable enum string (unknown codes → the code). */
    private fun mapRgbLedStatus(code: Int): String = when (code) {
        0 -> "supported"
        -1 -> "unsupported"
        -40 -> "invalid_rom"
        -41 -> "no_service"
        else -> code.toString()
    }

    private fun bundleToJson(bundle: Bundle?): JSONObject {
        val obj = JSONObject()
        if (bundle == null) return obj
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            obj.put(key, bundle.get(key))
        }
        return obj
    }
}
