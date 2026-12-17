package dev.duma.android.hal.plugins.sunmi.tms.software.handler

import com.sunmi.tms.api.TMSApi
import com.sunmi.tmsmaster.aidl.networkmanager.IUnifiedCallback
import com.sunmi.tmsmaster.aidl.softwaremanager.OnInstallAppListener
import com.sunmi.tmsmaster.aidl.softwaremanager.OnUninstallAppListener
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.software.*

@HalHandler(SunmiTmsSoftwarePlugin::class)
internal class SoftwareManagerHandler(
    private val api: TMSApi,
    private val emitEvent: (String, String) -> Unit
) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("installApp", "Silently installs APK. Async — emits install events.", superRequired = true, input = InstallAppInput::class)
    @HalExample("Example", "{\"appFilePath\":\"/sdcard/app.apk\"}")
    suspend fun installApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val filePath = json.getString("appFilePath")
            api.softwareManager.installApp(filePath, object : OnInstallAppListener.Stub() {
                override fun onInstallFinished() {}
                override fun onInstallError(errorCode: Int) {
                    emitInstallError(
                        JSONObject().put("errorCode", errorCode).toString())
                }
                override fun onInstallSuccess(packageName: String?) {
                    emitInstallSuccess(
                        JSONObject().put("packageName", packageName ?: "").toString())
                }
                override fun onInstallFail(packageName: String?, errorId: Int) {
                    emitInstallFail(
                        JSONObject().put("packageName", packageName ?: "").put("errorId", errorId).toString())
                }
            })
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("installAppV2", "Silently installs APK with autoStart option. Async.", superRequired = true, input = InstallAppV2Input::class)
    @HalExample("Example", "{\"appFilePath\":\"/sdcard/app.apk\",\"autoStart\":true}")
    suspend fun installAppV2(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val filePath = json.getString("appFilePath")
            val autoStart = json.optBoolean("autoStart", false)
            api.softwareManager.installAppV2(filePath, autoStart, object : OnInstallAppListener.Stub() {
                override fun onInstallFinished() {}
                override fun onInstallError(errorCode: Int) {
                    emitInstallError(
                        JSONObject().put("errorCode", errorCode).toString())
                }
                override fun onInstallSuccess(packageName: String?) {
                    emitInstallSuccess(
                        JSONObject().put("packageName", packageName ?: "").toString())
                }
                override fun onInstallFail(packageName: String?, errorId: Int) {
                    emitInstallFail(
                        JSONObject().put("packageName", packageName ?: "").put("errorId", errorId).toString())
                }
            })
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("uninstallApp", "Silently uninstalls app. Async — emits uninstall events.", superRequired = true, input = UninstallAppInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun uninstallApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val packageName = json.getString("packageName")
            api.softwareManager.uninstallApp(packageName, object : OnUninstallAppListener.Stub() {
                override fun onUnInstallFinished() {}
                override fun onUnInstallError(errorCode: Int) {
                    emitUninstallError(
                        JSONObject().put("errorCode", errorCode).toString())
                }
                override fun onUnInstallSuccess(pkg: String?) {
                    emitUninstallSuccess(
                        JSONObject().put("packageName", pkg ?: "").toString())
                }
                override fun onUnInstallFail(pkg: String?, errorId: Int) {
                    emitUninstallFail(
                        JSONObject().put("packageName", pkg ?: "").put("errorId", errorId).toString())
                }
            })
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("killApp", "Force-stops an app", superRequired = true, input = KillAppInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun killApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.killApp(json.getString("packageName")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("restartApp", "Restarts an app", input = RestartAppInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun restartApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.restartApp(json.getString("packageName")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setBatteryOptimizationWhitelist", "Sets battery optimization whitelist (comma-separated package names)", input = SetBatteryOptimizationWhitelistInput::class)
    @HalExample("Example", "{\"whitelist\":\"com.example.a,com.example.b\"}")
    suspend fun setBatteryOptimizationWhitelist(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.setBatteryOptimizationWhitelist(json.getString("whitelist")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setAppEnabled", "Enables or disables an app", superRequired = true, input = SetAppEnabledInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"enabled\":true}")
    suspend fun setAppEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.setAppEnabled(json.getString("packageName"), json.getBoolean("enabled")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("grantAppPermissions", "Grants dynamic permissions to an app", superRequired = true, input = GrantAppPermissionsInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"permissions\":\"android.permission.CAMERA\"}")
    suspend fun grantAppPermissions(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.grantAppPermissions(json.getString("packageName"), json.getString("permissions")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("revokeAppPermission", "Revokes dynamic permissions from an app", superRequired = true, input = RevokeAppPermissionInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"permissions\":\"android.permission.CAMERA\"}")
    suspend fun revokeAppPermission(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.revokeAppPermission(json.getString("packageName"), json.getString("permissions")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getRequestPermissions", "Gets permissions requested by an app", input = GetRequestPermissionsInput::class, output = GetRequestPermissionsOutput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}", "{\"result\":\"android.permission.CAMERA,android.permission.INTERNET\"}")
    suspend fun getRequestPermissions(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.softwareManager.getRequestPermissions(json.getString("packageName"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("allowAlertWindowPermission", "Grants floating window permission", superRequired = true, input = AllowAlertWindowPermissionInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun allowAlertWindowPermission(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.allowAlertWindowPermission(json.getString("packageName")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("prohibitUninstall", "Sets uninstall prohibition for an app", superRequired = true, input = ProhibitUninstallInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"allowUninstall\":false}")
    suspend fun prohibitUninstall(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.prohibitUninstall(json.getString("packageName"), json.getBoolean("allowUninstall")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getProhibitUninstallList", "Gets semicolon-separated list of uninstall-prohibited apps", output = GetProhibitUninstallListOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"com.example.a;com.example.b\"}")
    suspend fun getProhibitUninstallList(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.softwareManager.prohibitUninstallList).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableAutoStartApp", "Enables or disables auto-start feature", input = EnableAutoStartAppInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableAutoStartApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.enableAutoStartApp(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isAutoStartAppEnabled", "Checks if auto-start feature is enabled", output = IsAutoStartAppEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isAutoStartAppEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.softwareManager.isAutoStartAppEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setAutoStartApp", "Sets auto-start app (only one allowed)", input = SetAutoStartAppInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun setAutoStartApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.setAutoStartApp(json.getString("packageName")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getAutoStartApp", "Gets auto-start app package name", output = GetAutoStartAppOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"com.example.app\"}")
    suspend fun getAutoStartApp(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.softwareManager.autoStartApp).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("clearAutoStartApp", "Clears auto-start app")
    @HalExample("Example", "{}")
    suspend fun clearAutoStartApp(): CommandResult {
        api.softwareManager.clearAutoStartApp()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("clearApplicationUserData", "Clears app user data and cache. Async.", superRequired = true, input = ClearApplicationUserDataInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun clearApplicationUserData(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val result = api.softwareManager.clearApplicationUserData(json.getString("packageName"))
            CommandResult.Success(JSONObject().put("result", result).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("deleteApplicationCacheFiles", "Deletes app cache only. Async.", superRequired = true, input = DeleteApplicationCacheFilesInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}")
    suspend fun deleteApplicationCacheFiles(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            suspendCancellableCoroutine { cont ->
                api.softwareManager.deleteApplicationCacheFiles(json.getString("packageName"), object : IUnifiedCallback.Stub() {
                    override fun onCall(result: String?) {
                        cont.resume(CommandResult.Success(result?.let { JSONObject().put("result", it).toString() }))
                    }
                })
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isForeground", "Checks if an app is in foreground", input = IsForegroundInput::class, output = IsForegroundOutput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}", "{\"result\":true}")
    suspend fun isForeground(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.softwareManager.isForeground(json.getString("packageName"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addAppToCommonAppLockList", "Adds app lock (type: -1=mixed plaintext, 0=4-digit MD5, 1=8-digit MD5)", input = AddAppToCommonAppLockListInput::class)
    @HalExample("Example", "{\"packageNames\":[\"com.example.app\"],\"type\":-1,\"password\":\"1234\"}")
    suspend fun addAppToCommonAppLockList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("packageNames")
            val list = (0 until arr.length()).map { arr.getString(it) }
            api.softwareManager.addAppToCommonAppLockList(list, json.getInt("type"), json.getString("password"))
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeAppFromCommonAppLockList", "Removes app lock", input = RemoveAppFromCommonAppLockListInput::class)
    @HalExample("Example", "{\"packageNames\":[\"com.example.app\"]}")
    suspend fun removeAppFromCommonAppLockList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("packageNames")
            val list = (0 until arr.length()).map { arr.getString(it) }
            api.softwareManager.removeAppFromCommonAppLockList(list)
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getCommonAppLockList", "Gets list of locked app package names", output = GetCommonAppLockListOutput::class)
    @HalExample("Example", "{}", "{\"result\":[\"com.example.app\"]}")
    suspend fun getCommonAppLockList(): CommandResult = run {
        val list = api.softwareManager.commonAppLockList
        CommandResult.Success(JSONObject().put("result", JSONArray(list)).toString())
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isCommonAppLock", "Checks if an app has a lock", input = IsCommonAppLockInput::class, output = IsCommonAppLockOutput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\"}", "{\"result\":true}")
    suspend fun isCommonAppLock(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.softwareManager.isCommonAppLock(json.getString("packageName"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setNotificationsEnabledForPackage", "Sets app notification permission", input = SetNotificationsEnabledForPackageInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.app\",\"enabled\":true}")
    suspend fun setNotificationsEnabledForPackage(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.softwareManager.setNotificationsEnabledForPackage(json.getString("packageName"), json.getBoolean("enabled"))
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeAllRecentTasks", "Removes all tasks from the recent apps list", superRequired = true, output = RemoveAllRecentTasksOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun removeAllRecentTasks(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.softwareManager.removeAllRecentTasks()).toString())

    @HalEvent("installSuccess", "App installation succeeded", payload = InstallSuccessPayload::class)
    @HalEventExample("Example", "{\"packageName\":\"com.example.app\"}")
    private fun emitInstallSuccess(payload: String) = emitEvent("sunmi.tms.software.installSuccess", payload)

    @HalEvent("installFail", "App installation failed", payload = InstallFailPayload::class)
    @HalEventExample("Example", "{\"packageName\":\"com.example.app\",\"errorId\":-2}")
    private fun emitInstallFail(payload: String) = emitEvent("sunmi.tms.software.installFail", payload)

    @HalEvent("uninstallSuccess", "App uninstallation succeeded", payload = UninstallSuccessPayload::class)
    @HalEventExample("Example", "{\"packageName\":\"com.example.app\"}")
    private fun emitUninstallSuccess(payload: String) = emitEvent("sunmi.tms.software.uninstallSuccess", payload)

    @HalEvent("uninstallFail", "App uninstallation failed", payload = UninstallFailPayload::class)
    @HalEventExample("Example", "{\"packageName\":\"com.example.app\",\"errorId\":-1}")
    private fun emitUninstallFail(payload: String) = emitEvent("sunmi.tms.software.uninstallFail", payload)

    @HalEvent("installError", "The install request returned an error before completion.", payload = InstallErrorPayload::class)
    @HalEventExample("Example", "{\"errorCode\":1}")
    private fun emitInstallError(payload: String) = emitEvent("sunmi.tms.software.installError", payload)

    @HalEvent("uninstallError", "The uninstall request returned an error before completion.", payload = UninstallErrorPayload::class)
    @HalEventExample("Example", "{\"errorCode\":1}")
    private fun emitUninstallError(payload: String) = emitEvent("sunmi.tms.software.uninstallError", payload)
}
