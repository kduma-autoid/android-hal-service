package dev.duma.android.hal.plugins.sunmi.tms.software.handler

import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.software.*

@HalHandler(SunmiTmsSoftwarePlugin::class)
internal class PackageInfoHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("packages.getSystemAllPackageInfo", "Gets all installed app info as JSON array. Blocking.", output = PackagesGetSystemAllPackageInfoOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"[{\\\"packageName\\\":\\\"com.example.app\\\",\\\"versionName\\\":\\\"1.0\\\"}]\"}")
    suspend fun getSystemAllPackageInfo(): CommandResult = run {
        withContext(Dispatchers.IO) {
            CommandResult.Success(JSONObject().put("result", api.packageCTPA.systemAllPackageInfo).toString())
        }
    }
}
