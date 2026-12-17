package dev.duma.android.hal.plugins.sunmi.tms.kiosk.handler

import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import org.json.JSONArray
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.kiosk.*

@HalHandler(SunmiTmsKioskPlugin::class)
internal class KioskManagerHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableKioskFunction", "Enables or disables entire kiosk feature", group = "Kiosk", superRequired = true, input = EnableKioskFunctionInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableKioskFunction(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.enableKioskFunction(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isKioskFunctionEnabled", "Checks if kiosk feature is enabled", group = "Kiosk", output = IsKioskFunctionEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isKioskFunctionEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.kioskManager.isKioskFunctionEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getKioskModeStatus", "Gets whether device is currently in kiosk mode", group = "Kiosk", output = GetKioskModeStatusOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun getKioskModeStatus(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.kioskManager.kioskModeStatus).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addAppToKioskList", "Adds apps to kiosk whitelist", group = "Kiosk", superRequired = true, input = AddAppToKioskListInput::class)
    @HalExample("Example", "{\"packageNames\":[\"com.example.app\"]}")
    suspend fun addAppToKioskList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("packageNames")
            val list = (0 until arr.length()).map { arr.getString(it) }
            api.kioskManager.addAppToKioskList(list)
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeAppFromKioskList", "Removes apps from kiosk whitelist", group = "Kiosk", superRequired = true, input = RemoveAppFromKioskListInput::class)
    @HalExample("Example", "{\"packageNames\":[\"com.example.app\"]}")
    suspend fun removeAppFromKioskList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("packageNames")
            val list = (0 until arr.length()).map { arr.getString(it) }
            api.kioskManager.removeAppFromKioskList(list)
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getKioskAppList", "Gets list of all kiosk apps. Note: call with 300ms delay after addAppToKioskList.", group = "Kiosk", output = GetKioskAppListOutput::class)
    @HalExample("Example", "{}", "{\"result\":[\"com.example.app\"]}")
    suspend fun getKioskAppList(): CommandResult = run {
        val list = api.kioskManager.kioskAppList
        CommandResult.Success(JSONObject().put("result", JSONArray(list)).toString())
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isKioskApp", "Checks if app is in kiosk whitelist", group = "Kiosk", input = IsKioskAppInput::class, output = IsKioskAppOutput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}", "{\"result\":true}")
    suspend fun isKioskApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.kioskManager.isKioskApp(json.getString("packageName"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setKioskPwdByType", "Sets kiosk exit password (type: 0=4-digit cloud, 1=8-digit cloud, 2=local)", group = "Kiosk", experimental = true, superRequired = true, input = SetKioskPwdByTypeInput::class)
    @HalExample("Example", "{\"type\":2,\"psw\":\"1234\"}")
    suspend fun setKioskPwdByType(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.setKioskPwdByType(json.getInt("type"), json.getString("psw")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setNavigationBarStatusForKiosk", "Sets nav bar behavior in kiosk mode (1=persistent Back only, 2=swipe to show)", group = "Kiosk", superRequired = true, input = SetNavigationBarStatusForKioskInput::class)
    @HalExample("Example", "{\"status\":1}")
    suspend fun setNavigationBarStatusForKiosk(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.setNavigationBarStatusForKiosk(json.getInt("status")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getNavigationBarStatusForKiosk", "Gets nav bar status in kiosk mode", group = "Kiosk", output = GetNavigationBarStatusForKioskOutput::class)
    @HalExample("Example", "{}", "{\"result\":1}")
    suspend fun getNavigationBarStatusForKiosk(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.kioskManager.navigationBarStatusForKiosk).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("hideStatusBarForKiosk", "Sets status bar behavior in kiosk (true=auto-hide, false=always visible)", group = "Kiosk", superRequired = true, input = HideStatusBarForKioskInput::class)
    @HalExample("Example", "{\"hide\":true}")
    suspend fun hideStatusBarForKiosk(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.hideStatusBarForKiosk(json.getBoolean("hide")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isStatusBarHiddenForKiosk", "Gets whether status bar auto-hides in kiosk mode", group = "Kiosk", output = IsStatusBarHiddenForKioskOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isStatusBarHiddenForKiosk(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.kioskManager.isStatusBarHiddenForKiosk).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("switchKioskPwdByType", "Switches active exit password type (-1=Sunmi default, 0=4-digit, 1=8-digit, 2=local). Must call setKioskPwdByType first.", group = "Kiosk", experimental = true, superRequired = true, input = SwitchKioskPwdByTypeInput::class)
    @HalExample("Example", "{\"type\":2}")
    suspend fun switchKioskPwdByType(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.switchKioskPwdByType(json.getInt("type")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getSwitchKioskPwdByType", "Gets currently active exit password type (-1=default, 0=4-digit, 1=8-digit, 2=local)", group = "Kiosk", experimental = true, output = GetSwitchKioskPwdByTypeOutput::class)
    @HalExample("Example", "{}", "{\"result\":2}")
    suspend fun getSwitchKioskPwdByType(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.kioskManager.switchKioskPwdByType).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("exitKioskMode", "Exits kiosk mode using password", group = "Kiosk", experimental = true, superRequired = true, input = ExitKioskModeInput::class)
    @HalExample("Example", "{\"password\":\"1234\"}")
    suspend fun exitKioskMode(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.kioskManager.exitKioskMode(json.getString("password")); CommandResult.Success()
        }
    }
}
