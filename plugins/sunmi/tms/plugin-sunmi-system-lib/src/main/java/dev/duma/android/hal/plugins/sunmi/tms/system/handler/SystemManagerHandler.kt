package dev.duma.android.hal.plugins.sunmi.tms.system.handler

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.system.*

@HalHandler(SunmiTmsSystemPlugin::class)
internal class SystemManagerHandler(
    private val api: TMSApi,
    private val emitEvent: (String, String) -> Unit
) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("updateSystem", "OTA update from file. Async — emits updateProgress and updateFail events.", group = "System", experimental = true, superRequired = true, input = UpdateSystemInput::class)
    @HalExample("Example", "{\"systemPath\":\"/sdcard/ota.zip\"}")
    suspend fun updateSystem(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.updateSystem(json.getString("systemPath"), object : com.sunmi.tmsmaster.aidl.systemmanager.listener.OnSystemUpdateListener.Stub() {
                override fun progress(progress: Int) {
                    emitUpdateProgress( JSONObject().put("progress", progress).toString())
                }
                override fun verifyPackageFail(info: String?) {
                    emitUpdateFail( JSONObject().put("info", info ?: "").toString())
                }
                override fun updateSystemFail(info: String?) {
                    emitUpdateFail( JSONObject().put("info", info ?: "").toString())
                }
            })
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setDefaultLauncher", "Sets default launcher app", group = "System", experimental = true, superRequired = true, input = SetDefaultLauncherInput::class)
    @HalExample("Example", "{\"packageName\":\"com.example.launcher\"}")
    suspend fun setDefaultLauncher(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.setDefaultLauncher(json.getString("packageName")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("doScreenshot", "Takes device screenshot. Returns base64-encoded PNG.", group = "System", experimental = true, output = DoScreenshotOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"iVBORw0KGgoAAAANSUhEUgAA...\"}")
    suspend fun doScreenshot(): CommandResult = run {
        val pfd = api.systemManager.doScreenshot()
        if (pfd == null) {
            CommandResult.Success()
        } else {
            val bitmap = BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor)
            pfd.close()
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
            bitmap.recycle()
            val base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            CommandResult.Success(JSONObject().put("result", base64).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableCommonAppLock", "Enables or disables general app lock feature", group = "System", superRequired = true, input = EnableCommonAppLockInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableCommonAppLock(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.enableCommonAppLock(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isCommonAppLockEnabled", "Checks if general app lock is enabled", group = "System", output = IsCommonAppLockEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isCommonAppLockEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemManager.isCommonAppLockEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setSystemLanguage", "Sets system language", group = "System", superRequired = true, input = SetSystemLanguageInput::class)
    @HalExample("Example", "{\"language\":\"en-US\"}")
    suspend fun setSystemLanguage(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.setSystemLanguage(json.getString("language")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("disableSecurityPCI24HoursReboot", "Enables or disables PCI 24-hour reboot", group = "System", experimental = true, superRequired = true, input = DisableSecurityPCI24HoursRebootInput::class)
    @HalExample("Example", "{\"disable\":true}")
    suspend fun disableSecurityPCI24HoursReboot(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.disableSecurityPCI24HoursReboot(json.getBoolean("disable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("set24HourRebootRegular", "Sets PCI reboot schedule (type: 1=original, 2=scheduled)", group = "System", experimental = true, superRequired = true, input = Set24HourRebootRegularInput::class)
    @HalExample("Example", "{\"type\":2,\"hour\":3,\"minute\":0,\"second\":0}")
    suspend fun set24HourRebootRegular(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.set24HourRebootRegular(
                json.getInt("type"), json.getInt("hour"), json.getInt("minute"), json.getInt("second")
            )
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setSecurityCenterPwd", "Sets Security Center password (6-16 chars)", group = "System", experimental = true, superRequired = true, input = SetSecurityCenterPwdInput::class)
    @HalExample("Example", "{\"pwd\":\"123456\"}")
    suspend fun setSecurityCenterPwd(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.setSecurityCenterPwd(json.getString("pwd")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableAdb", "Enables or disables ADB debugging", group = "System", superRequired = true, input = EnableAdbInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableAdb(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.systemManager.setAdbEnabled(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isAdbEnabled", "Checks if ADB is enabled", group = "System", output = IsAdbEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun isAdbEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.systemManager.isAdbEnabled).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("queryAppUsageState", "Queries app usage stats (intervalType: 0=daily,1=weekly,2=monthly,3=yearly,4=adaptive)", group = "System", experimental = true, input = QueryAppUsageStateInput::class, output = QueryAppUsageStateOutput::class)
    @HalExample("Example", "{\"intervalType\":0,\"beginTime\":1700000000000,\"endTime\":1700086400000}", "{\"result\":[{\"packageName\":\"com.example.app\",\"beginTimeStamp\":1700000000000,\"endTimeStamp\":1700086400000,\"lastTimeUsed\":1700050000000,\"totalTimeInForeground\":3600000,\"launchCount\":5,\"lastEvent\":1}]}")
    suspend fun queryAppUsageState(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val list = api.systemManager.queryAppUsageState(
                json.getInt("intervalType"), json.getLong("beginTime"), json.getLong("endTime")
            )
            val arr = JSONArray()
            list?.forEach { item ->
                arr.put(JSONObject().apply {
                    put("packageName", item.packageName)
                    put("beginTimeStamp", item.beginTimeStamp)
                    put("endTimeStamp", item.endTimeStamp)
                    put("lastTimeUsed", item.lastTimeUsed)
                    put("totalTimeInForeground", item.totalTimeInForeground)
                    put("launchCount", item.launchCount)
                    put("lastEvent", item.lastEvent)
                })
            }
            CommandResult.Success(JSONObject().put("result", arr).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getSystemPackageList", "Gets system app package names with icons", group = "System", output = GetSystemPackageListOutput::class)
    @HalExample("Example", "{}", "{\"result\":[\"com.android.settings\",\"com.android.phone\"]}")
    suspend fun getSystemPackageList(): CommandResult = run {
        val list = api.systemManager.systemPackageList
        CommandResult.Success(JSONObject().put("result", JSONArray(list)).toString())
    }

    @HalEvent("updateProgress", "OTA update progress", group = "System", payload = UpdateProgressPayload::class)
    @HalEventExample("Example", "{\"progress\":50}")
    private fun emitUpdateProgress(payload: String) = emitEvent("sunmi.tms.system.updateProgress", payload)

    @HalEvent("updateFail", "OTA update failed", group = "System", payload = UpdateFailPayload::class)
    @HalEventExample("Example", "{\"info\":\"Update verification failed\"}")
    private fun emitUpdateFail(payload: String) = emitEvent("sunmi.tms.system.updateFail", payload)
}
