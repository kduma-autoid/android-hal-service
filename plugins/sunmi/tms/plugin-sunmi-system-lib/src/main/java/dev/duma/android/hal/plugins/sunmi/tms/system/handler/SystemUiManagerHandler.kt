package dev.duma.android.hal.plugins.sunmi.tms.system.handler

import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.system.*

@HalHandler(SunmiTmsSystemPlugin::class)
internal class SystemUiManagerHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.showNavigationBarBackButton", "Shows or hides navigation back button", group = "System UI", input = SystemUiShowNavigationBarBackButtonInput::class)
    @HalExample("Example", "{\"show\":true}")
    suspend fun showNavigationBarBackButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.showNavigationBarBackButton(json.getBoolean("show")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.showNavigationBarHomeButton", "Shows or hides navigation home button", group = "System UI", input = SystemUiShowNavigationBarHomeButtonInput::class)
    @HalExample("Example", "{\"show\":true}")
    suspend fun showNavigationBarHomeButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.showNavigationBarHomeButton(json.getBoolean("show")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.showNavigationBarRecentsButton", "Shows or hides navigation recents button", group = "System UI", input = SystemUiShowNavigationBarRecentsButtonInput::class)
    @HalExample("Example", "{\"show\":true}")
    suspend fun showNavigationBarRecentsButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.showNavigationBarRecentsButton(json.getBoolean("show")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.showNavigationBar", "Shows or hides entire navigation bar", group = "System UI", input = SystemUiShowNavigationBarInput::class)
    @HalExample("Example", "{\"show\":true}")
    suspend fun showNavigationBar(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.showNavigationBar(json.getBoolean("show")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.showStatusBar", "Shows or hides status bar", group = "System UI", input = SystemUiShowStatusBarInput::class)
    @HalExample("Example", "{\"show\":true}")
    suspend fun showStatusBar(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.showStatusBar(json.getBoolean("show")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.enableNavigationBarBackButton", "Enables or disables navigation back button", group = "System UI", input = SystemUiEnableNavigationBarBackButtonInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableNavigationBarBackButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.enableNavigationBarBackButton(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.isNavigationBarBackButtonEnabled", "Checks if navigation back button is enabled", group = "System UI", output = SystemUiIsNavigationBarBackButtonEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isNavigationBarBackButtonEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemUIManager.isNavigationBarBackButtonEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.enableNavigationBarHomeButton", "Enables or disables navigation home button", group = "System UI", input = SystemUiEnableNavigationBarHomeButtonInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableNavigationBarHomeButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.enableNavigationBarHomeButton(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.isNavigationBarHomeButtonEnabled", "Checks if navigation home button is enabled", group = "System UI", output = SystemUiIsNavigationBarHomeButtonEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isNavigationBarHomeButtonEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemUIManager.isNavigationBarHomeButtonEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.enableNavigationBarRecentsButton", "Enables or disables navigation recents button", group = "System UI", input = SystemUiEnableNavigationBarRecentsButtonInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableNavigationBarRecentsButton(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.enableNavigationBarRecentsButton(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.isNavigationBarRecentsButtonEnabled", "Checks if navigation recents button is enabled", group = "System UI", output = SystemUiIsNavigationBarRecentsButtonEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isNavigationBarRecentsButtonEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemUIManager.isNavigationBarRecentsButtonEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.enableNotificationPanel", "Allows or forbids status bar pull-down", group = "System UI", input = SystemUiEnableNotificationPanelInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableNotificationPanel(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.enableNotificationPanel(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.clickableNavigationBar", "Sets navigation bar clickable state", group = "System UI", input = SystemUiClickableNavigationBarInput::class)
    @HalExample("Example", "{\"clickable\":true}")
    suspend fun clickableNavigationBar(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.clickableNavigationBar(json.getBoolean("clickable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.setAirplaneModeBarClickable", "Sets airplane mode button clickable state", group = "System UI", input = SystemUiSetAirplaneModeBarClickableInput::class)
    @HalExample("Example", "{\"clickable\":true}")
    suspend fun setAirplaneModeBarClickable(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemUIManager.setAirplaneModeBarClickable(json.getBoolean("clickable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.getSettingsPPPCommunicationVisible", "Gets whether the PPP communication settings entry is visible", group = "System UI", experimental = true, output = SystemUiGetSettingsPPPCommunicationVisibleOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun getSettingsPPPCommunicationVisible(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemUIManager.getSettingsPPPCommunicationVisible()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("system_ui.setSettingsPPPCommunicationVisible", "Sets whether the PPP communication settings entry is visible", group = "System UI", experimental = true, superRequired = true, input = SystemUiSetSettingsPPPCommunicationVisibleInput::class, output = SystemUiSetSettingsPPPCommunicationVisibleOutput::class)
    @HalExample("Example", "{\"visible\":true}", "{\"result\":0}")
    suspend fun setSettingsPPPCommunicationVisible(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.systemUIManager.setSettingsPPPCommunicationVisible(json.getBoolean("visible"))).toString())
        }
    }
}
