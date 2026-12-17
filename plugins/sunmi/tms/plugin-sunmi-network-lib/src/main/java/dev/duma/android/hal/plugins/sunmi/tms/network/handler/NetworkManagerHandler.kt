package dev.duma.android.hal.plugins.sunmi.tms.network.handler

import android.os.Bundle
import android.util.Base64
import com.sunmi.tms.api.TMSApi
import com.sunmi.tmsmaster.aidl.networkmanager.IUnifiedCallback
import com.sunmi.tmsmaster.aidl.networkmanager.SunmiApnSetting
import com.sunmi.tmsmaster.aidl.networkmanager.WifiConfigurationInfo
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.JsonObject
import dev.duma.android.hal.plugins.sunmi.tms.network.*

@HalHandler(SunmiTmsNetworkPlugin::class)
internal class NetworkManagerHandler(private val api: TMSApi) {

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableMobileNetwork", "Enables or disables mobile data for SIM slot", input = EnableMobileNetworkInput::class)
    @HalExample("Example", "{\"slotIdx\":0,\"enable\":true}")
    suspend fun enableMobileNetwork(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.enableMobileNetwork(json.getInt("slotIdx"), json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getDefaultDataSlotIndex", "Gets default data SIM card slot index", output = GetDefaultDataSlotIndexOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun getDefaultDataSlotIndex(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.networkManager.defaultDataSlotIndex).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setDefaultDataSlotIndex", "Sets default data SIM card slot", superRequired = true, input = SetDefaultDataSlotIndexInput::class)
    @HalExample("Example", "{\"slotIndex\":0}")
    suspend fun setDefaultDataSlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.setDefaultDataSlotIndex(json.getInt("slotIndex")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setMobileDataLocked", "Locks or unlocks mobile data button in settings", superRequired = true, input = SetMobileDataLockedInput::class)
    @HalExample("Example", "{\"locked\":true}")
    suspend fun setMobileDataLocked(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.setMobileDataLocked(json.getBoolean("locked")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getMobileDataStatus", "Gets overall mobile data on/off status", output = GetMobileDataStatusOutput::class)
    @HalExample("Example", "{}", "{\"result\":true}")
    suspend fun getMobileDataStatus(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.networkManager.mobileDataStatus).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getMobileDataStatusBySlot", "Gets mobile data status for specific slot", input = GetMobileDataStatusBySlotInput::class, output = GetMobileDataStatusBySlotOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":true}")
    suspend fun getMobileDataStatusBySlot(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.getMobileDataStatusBySlot(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getDataRoamingEnabled", "Gets data roaming status for slot", input = GetDataRoamingEnabledInput::class, output = GetDataRoamingEnabledOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":false}")
    suspend fun getDataRoamingEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.getDataRoamingEnabled(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setDataRoamingEnabled", "Sets data roaming for slot", input = SetDataRoamingEnabledInput::class)
    @HalExample("Example", "{\"slotIndex\":0,\"enable\":true}")
    suspend fun setDataRoamingEnabled(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.setDataRoamingEnabled(json.getInt("slotIndex"), json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isActiveSlotIndex", "Checks if SIM slot is active", input = IsActiveSlotIndexInput::class, output = IsActiveSlotIndexOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":true}")
    suspend fun isActiveSlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.isActiveSlotIndex(json.getInt("slotIndex"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableWIFI", "Enables or disables Wi-Fi", input = EnableWIFIInput::class)
    @HalExample("Example", "{\"isEnable\":true}")
    suspend fun enableWIFI(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.enableWifi(json.getBoolean("isEnable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("connectWifiSsid", "Connects to saved Wi-Fi network. Async.", input = ConnectWifiSsidInput::class)
    @HalExample("Example", "{\"ssid\":\"MyWifi\"}")
    suspend fun connectWifiSsid(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            suspendCancellableCoroutine { cont ->
                api.networkManager.connectWifiSsid(json.getString("ssid"), object : IUnifiedCallback.Stub() {
                    override fun onCall(result: String?) { cont.resume(CommandResult.Success(result?.let { JSONObject().put("result", it).toString() })) }
                })
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeWifiSsid", "Removes saved Wi-Fi network. Async.", input = RemoveWifiSsidInput::class)
    @HalExample("Example", "{\"ssid\":\"MyWifi\"}")
    suspend fun removeWifiSsid(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            suspendCancellableCoroutine { cont ->
                api.networkManager.removeWifiSsid(json.getString("ssid"), object : IUnifiedCallback.Stub() {
                    override fun onCall(result: String?) { cont.resume(CommandResult.Success(result?.let { JSONObject().put("result", it).toString() })) }
                })
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("forgetSavedWifi", "Forgets all saved Wi-Fi networks")
    @HalExample("Example", "{}")
    suspend fun forgetSavedWifi(): CommandResult {
        api.networkManager.forgetSavedWifi()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addNetwork", "Saves Wi-Fi SSID. Returns networkId.", input = AddNetworkInput::class, output = AddNetworkOutput::class)
    @HalExample("Example", "{\"ssid\":\"MyWifi\",\"preSharedKey\":\"password123\"}", "{\"result\":1}")
    suspend fun addNetwork(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val bundle = Bundle().apply {
                putString("ssid", json.getString("ssid"))
                putString("preSharedKey", json.optString("preSharedKey", ""))
            }
            CommandResult.Success(JSONObject().put("result", api.networkManager.addNetwork(bundle)).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("updateNetwork", "Modifies saved Wi-Fi. Returns networkId.", input = UpdateNetworkInput::class, output = UpdateNetworkOutput::class)
    @HalExample("Example", "{\"ssid\":\"MyWifi\",\"preSharedKey\":\"newpass\",\"networkId\":1}", "{\"result\":1}")
    suspend fun updateNetwork(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val bundle = Bundle().apply {
                putString("ssid", json.getString("ssid"))
                putString("preSharedKey", json.optString("preSharedKey", ""))
                putInt("networkId", json.getInt("networkId"))
            }
            CommandResult.Success(JSONObject().put("result", api.networkManager.updateNetwork(bundle)).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeNetwork", "Deletes saved Wi-Fi by networkId", input = RemoveNetworkInput::class)
    @HalExample("Example", "{\"networkId\":1}")
    suspend fun removeNetwork(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.removeNetwork(json.getInt("networkId")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getConfiguredNetworks", "Gets all saved Wi-Fi networks", output = GetConfiguredNetworksOutput::class)
    @HalExample("Example", "{}", "{\"result\":[{\"ssid\":\"MyWifi\",\"networkId\":1}]}")
    suspend fun getConfiguredNetworks(): CommandResult = run {
        val bundles = api.networkManager.configuredNetworks
        val arr = JSONArray()
        bundles?.forEach { b ->
            arr.put(JSONObject().apply {
                put("ssid", b.getString("ssid"))
                put("networkId", b.getInt("networkId"))
            })
        }
        CommandResult.Success(JSONObject().put("result", arr).toString())
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addWifiSsidByWifiConfiguration", "Adds Wi-Fi via full WifiConfigurationInfo. Async.", input = AddWifiSsidByWifiConfigurationInput::class)
    @HalExample("Example", "{\"ssid\":\"MyWifi\",\"pwd\":\"password123\",\"security_type\":3}")
    suspend fun addWifiSsidByWifiConfiguration(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val config = WifiConfigurationInfo()
            config.ssid = json.getString("ssid")
            config.pwd = json.optString("pwd", "")
            config.security_type = json.optInt("security_type", 0)
            suspendCancellableCoroutine { cont ->
                api.networkManager.addWifiSsidByWifiConfiguration(config, object : IUnifiedCallback.Stub() {
                    override fun onCall(result: String?) { cont.resume(CommandResult.Success(result?.let { JSONObject().put("result", it).toString() })) }
                })
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setWifiStaticIp", "Sets Wi-Fi static IP or DHCP. Async.", input = SetWifiStaticIpInput::class)
    @HalExample("Example", "{\"status\":true,\"ipAddr\":\"192.168.1.2\",\"gateway\":\"192.168.1.1\",\"networkPrefixLength\":24,\"dns1\":\"8.8.8.8\",\"dns2\":\"8.8.4.4\",\"reconnect\":false}")
    suspend fun setWifiStaticIp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            suspendCancellableCoroutine { cont ->
                api.networkManager.setWifiStaticIpV2(
                    json.getBoolean("status"),
                    json.optString("ipAddr", ""),
                    json.optString("gateway", ""),
                    json.optInt("networkPrefixLength", 24),
                    json.optString("dns1", ""),
                    json.optString("dns2", ""),
                    json.optBoolean("reconnect", false),
                    object : IUnifiedCallback.Stub() {
                        override fun onCall(result: String?) { cont.resume(CommandResult.Success(result?.let { JSONObject().put("result", it).toString() })) }
                    }
                )
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("resetNetworkSettings", "Resets all network configurations (Wi-Fi, BT, Mobile)", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun resetNetworkSettings(): CommandResult {
        api.networkManager.resetNetworkSettings()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("installWlanCertificate", "Installs WLAN certificate from base64 data", superRequired = true, input = InstallWlanCertificateInput::class)
    @HalExample("Example", "{\"name\":\"cert\",\"certData\":\"<base64>\",\"password\":\"\"}")
    suspend fun installWlanCertificate(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val bytes = Base64.decode(json.getString("certData"), Base64.DEFAULT)
            api.networkManager.installWlanCertificate(json.getString("name"), bytes, json.optString("password", ""))
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setCustomNtpServer", "Sets custom NTP server", input = SetCustomNtpServerInput::class)
    @HalExample("Example", "{\"server\":\"pool.ntp.org\"}")
    suspend fun setCustomNtpServer(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.setCustomNtpServer(json.getString("server")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getCustomNtpServer", "Gets configured NTP server address", output = GetCustomNtpServerOutput::class)
    @HalExample("Example", "{}", "{\"result\":\"pool.ntp.org\"}")
    suspend fun getCustomNtpServer(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.networkManager.customNtpServer).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("turnOnWifiHotspot", "Enables Wi-Fi hotspot", input = TurnOnWifiHotspotInput::class)
    @HalExample("Example", "{\"ssid\":\"HotspotName\",\"preShareKey\":\"pass12345\",\"keyManagement\":1}")
    suspend fun turnOnWifiHotspot(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.turnOnWifiHotspot(json.getString("ssid"), json.getString("preShareKey"), json.getInt("keyManagement"))
            CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("turnOffWifiHotspot", "Disables Wi-Fi hotspot")
    @HalExample("Example", "{}")
    suspend fun turnOffWifiHotspot(): CommandResult {
        api.networkManager.turnOffWifiHotspot()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isWifiHotspotEnable", "Checks if Wi-Fi hotspot is enabled", output = IsWifiHotspotEnableOutput::class)
    @HalExample("Example", "{}", "{\"result\":false}")
    suspend fun isWifiHotspotEnable(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.networkManager.isWifiHotspotEnable).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("showWifiHotspotSettings", "Opens hotspot settings menu")
    @HalExample("Example", "{}")
    suspend fun showWifiHotspotSettings(): CommandResult {
        api.networkManager.showWifiHotspotSettings()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("disableWifiHotspotAndHideSettings", "Disables hotspot and hides its settings", superRequired = true)
    @HalExample("Example", "{}")
    suspend fun disableWifiHotspotAndHideSettings(): CommandResult {
        api.networkManager.disableWifiHotspotAndHideSettings()
        return CommandResult.Success()
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableEthernet", "Enables or disables Ethernet", input = EnableEthernetInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableEthernet(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            api.networkManager.enableEthernet(json.getBoolean("enable")); CommandResult.Success()
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getTrafficOfEachApp", "Gets per-app network data usage (networkType: 0=mobile, 1=wifi)", input = GetTrafficOfEachAppInput::class, output = GetTrafficOfEachAppOutput::class)
    @HalExample("Example", "{\"networkType\":0,\"startTime\":1700000000000,\"endTime\":1700086400000}", "{\"result\":[{\"packageName\":\"com.example.app\",\"uid\":10001,\"rxBytes\":1024,\"txBytes\":512,\"rxPackets\":10,\"txPackets\":5,\"beginTimeStamp\":1700000000000,\"endTimeStamp\":1700086400000}]}")
    suspend fun getTrafficOfEachApp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val list = api.networkManager.getTrafficOfEachApp(json.getInt("networkType"), json.getLong("startTime"), json.getLong("endTime"))
            val arr = JSONArray()
            list?.forEach { item ->
                val db = item.dataBucket
                arr.put(JSONObject().apply {
                    put("packageName", item.packageName)
                    put("uid", item.uid)
                    if (db != null) {
                        put("rxBytes", db.rxBytes)
                        put("txBytes", db.txBytes)
                        put("rxPackets", db.rxPackets)
                        put("txPackets", db.txPackets)
                        put("beginTimeStamp", db.beginTimeStamp)
                        put("endTimeStamp", db.endTimeStamp)
                    }
                })
            }
            CommandResult.Success(JSONObject().put("result", arr).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("queryTrafficUsageSummary", "Gets total device data usage (networkType: 0=mobile, 1=wifi)", input = QueryTrafficUsageSummaryInput::class, output = QueryTrafficUsageSummaryOutput::class)
    @HalExample("Example", "{\"networkType\":0,\"startTime\":1700000000000,\"endTime\":1700086400000}", "{\"result\":{\"rxBytes\":10240,\"txBytes\":5120,\"rxPackets\":100,\"txPackets\":50,\"beginTimeStamp\":1700000000000,\"endTimeStamp\":1700086400000}}")
    suspend fun queryTrafficUsageSummary(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val bucket = api.networkManager.queryTrafficUsageSummary(json.getInt("networkType"), json.getLong("startTime"), json.getLong("endTime"))
            if (bucket == null) {
                CommandResult.Success()
            } else {
                CommandResult.Success(JSONObject().put("result", JSONObject().apply {
                    put("rxBytes", bucket.rxBytes)
                    put("txBytes", bucket.txBytes)
                    put("rxPackets", bucket.rxPackets)
                    put("txPackets", bucket.txPackets)
                    put("beginTimeStamp", bucket.beginTimeStamp)
                    put("endTimeStamp", bucket.endTimeStamp)
                }).toString())
            }
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getCurrentApnV3", "Gets the current APN (v3)", output = GetCurrentApnV3Output::class)
    @HalExample("Example", "{}", "{\"result\":{\"name\":\"Internet\",\"apn\":\"internet\",\"mcc\":\"260\",\"mnc\":\"01\",\"type\":\"default\"}}")
    suspend fun getCurrentApnV3(): CommandResult = run {
        val apn = api.networkManager.getCurrentApnV3()
        CommandResult.Success((if (apn == null) JSONObject() else JSONObject().put("result", apnToJson(apn))).toString())
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("queryPreferApnBySlotIndex", "Gets the preferred APN for a SIM slot (v3)", input = QueryPreferApnBySlotIndexInput::class, output = QueryPreferApnBySlotIndexOutput::class)
    @HalExample("Example", "{\"slotIndex\":0}", "{\"result\":{\"name\":\"Internet\",\"apn\":\"internet\"}}")
    suspend fun queryPreferApnBySlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val apn = api.networkManager.queryPreferApnBySlotIndex(json.getInt("slotIndex"))
            CommandResult.Success((if (apn == null) JSONObject() else JSONObject().put("result", apnToJson(apn))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getApnListV3", "Lists APNs (v3), optionally filtered", input = GetApnListV3Input::class, output = GetApnListV3Output::class)
    @HalExample("Example", "{\"filter\":{\"numeric\":\"26001\"}}", "{\"result\":[{\"_id\":1,\"name\":\"Internet\",\"apn\":\"internet\"}]}")
    suspend fun getApnListV3(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val filter = if (json.has("filter")) apnFromJson(json.getJSONObject("filter")) else SunmiApnSetting()
            val list = api.networkManager.getApnListV3(filter)
            val arr = JSONArray()
            list?.forEach { arr.put(apnToJson(it)) }
            CommandResult.Success(JSONObject().put("result", arr).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addApnV3", "Adds one or more APNs (v3). Returns result code.", superRequired = true, input = AddApnV3Input::class, output = AddApnV3Output::class)
    @HalExample("Example", "{\"apns\":[{\"name\":\"Internet\",\"apn\":\"internet\",\"mcc\":\"260\",\"mnc\":\"01\",\"type\":\"default\"}]}", "{\"result\":0}")
    suspend fun addApnV3(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            val arr = json.getJSONArray("apns")
            val apns = (0 until arr.length()).map { apnFromJson(arr.getJSONObject(it)) }
            CommandResult.Success(JSONObject().put("result", api.networkManager.addApnV3(apns)).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("updateApnV3", "Updates an APN (v3). Returns result code.", superRequired = true, input = UpdateApnV3Input::class, output = UpdateApnV3Output::class)
    @HalExample("Example", "{\"apn\":{\"_id\":1,\"name\":\"Internet\",\"apn\":\"internet\"}}", "{\"result\":0}")
    suspend fun updateApnV3(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.updateApnV3(apnFromJson(json.getJSONObject("apn")))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("deleteApnV3", "Deletes an APN (v3). Returns result code.", superRequired = true, input = DeleteApnV3Input::class, output = DeleteApnV3Output::class)
    @HalExample("Example", "{\"apn\":{\"_id\":1}}", "{\"result\":0}")
    suspend fun deleteApnV3(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.deleteApnV3(apnFromJson(json.getJSONObject("apn")))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setApnV3", "Sets the active APN by id (v3). Returns result code.", superRequired = true, input = SetApnV3Input::class, output = SetApnV3Output::class)
    @HalExample("Example", "{\"apnId\":1}", "{\"result\":0}")
    suspend fun setApnV3(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.setApnV3(json.getInt("apnId"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setPreferApnBySlotIndex", "Sets the preferred APN for a SIM slot. Returns result code.", superRequired = true, input = SetPreferApnBySlotIndexInput::class, output = SetPreferApnBySlotIndexOutput::class)
    @HalExample("Example", "{\"slotIndex\":0,\"apnId\":1}", "{\"result\":0}")
    suspend fun setPreferApnBySlotIndex(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.setPreferApnBySlotIndex(json.getInt("slotIndex"), json.getInt("apnId"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("addSsidToWifiSsidWhiteList", "Adds SSIDs to the Wi-Fi SSID white list. Returns result code.", superRequired = true, input = AddSsidToWifiSsidWhiteListInput::class, output = AddSsidToWifiSsidWhiteListOutput::class)
    @HalExample("Example", "{\"ssids\":[\"MyWifi\",\"OfficeWifi\"]}", "{\"result\":0}")
    suspend fun addSsidToWifiSsidWhiteList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.addSsidToWifiSsidWhiteList(stringList(json, "ssids"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("removeSsidFromWifiSsidWhiteList", "Removes SSIDs from the Wi-Fi SSID white list. Returns result code.", superRequired = true, input = RemoveSsidFromWifiSsidWhiteListInput::class, output = RemoveSsidFromWifiSsidWhiteListOutput::class)
    @HalExample("Example", "{\"ssids\":[\"MyWifi\"]}", "{\"result\":0}")
    suspend fun removeSsidFromWifiSsidWhiteList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.removeSsidFromWifiSsidWhiteList(stringList(json, "ssids"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getWifiSsidWhiteList", "Gets the Wi-Fi SSID white list", output = GetWifiSsidWhiteListOutput::class)
    @HalExample("Example", "{}", "{\"result\":[\"MyWifi\",\"OfficeWifi\"]}")
    suspend fun getWifiSsidWhiteList(): CommandResult =
        CommandResult.Success(JSONObject().put("result", JSONArray(api.networkManager.getWifiSsidWhiteList() ?: emptyList<String>())).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("enableWifiSsidWhiteList", "Enables or disables the Wi-Fi SSID white list. Returns result code.", superRequired = true, input = EnableWifiSsidWhiteListInput::class, output = EnableWifiSsidWhiteListOutput::class)
    @HalExample("Example", "{\"enable\":true}", "{\"result\":0}")
    suspend fun enableWifiSsidWhiteList(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.enableWifiSsidWhiteList(json.getBoolean("enable"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("isWifiSsidWhiteListEnabled", "Checks whether the Wi-Fi SSID white list is enabled", output = IsWifiSsidWhiteListEnabledOutput::class)
    @HalExample("Example", "{}", "{\"result\":0}")
    suspend fun isWifiSsidWhiteListEnabled(): CommandResult =
        CommandResult.Success(JSONObject().put("result", api.networkManager.isWifiSsidWhiteListEnabled()).toString())

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("requestRouteToIp", "Adds or removes a static route to an IP. Returns result code.", input = RequestRouteToIpInput::class, output = RequestRouteToIpOutput::class)
    @HalExample("Example", "{\"ip\":\"10.0.0.1\",\"type\":0,\"enable\":true}", "{\"result\":0}")
    suspend fun requestRouteToIp(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.requestRouteToIp(json.getString("ip"), json.getInt("type"), json.getBoolean("enable"))).toString())
        }
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("getRequestRouteIps", "Gets the currently requested static route IPs", output = GetRequestRouteIpsOutput::class)
    @HalExample("Example", "{}", "{\"result\":{\"10.0.0.1\":0}}")
    suspend fun getRequestRouteIps(): CommandResult = run {
        val map = api.networkManager.getRequestRouteIps()
        val obj = JSONObject()
        map?.forEach { (k, v) -> obj.put(k.toString(), v) }
        CommandResult.Success(JSONObject().put("result", obj).toString())
    }

    @HalError("unavailable", "UNAVAILABLE", "TMS is not connected.")
    @HalCommand("setDataAutoSwitch", "Enables or disables automatic data switching. Returns result code.", input = SetDataAutoSwitchInput::class, output = SetDataAutoSwitchOutput::class)
    @HalExample("Example", "{\"enable\":true}", "{\"result\":0}")
    suspend fun setDataAutoSwitch(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        return run {
            CommandResult.Success(JSONObject().put("result", api.networkManager.setDataAutoSwitch(json.getBoolean("enable"))).toString())
        }
    }

    private fun stringList(json: JSONObject, key: String): List<String> {
        val arr = json.getJSONArray(key)
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /** Serializes the commonly-used subset of a [SunmiApnSetting] to JSON (null fields omitted). */
    private fun apnToJson(apn: SunmiApnSetting): JSONObject = JSONObject().apply {
        putOpt("_id", apn._id)
        putOpt("name", apn.name)
        putOpt("apn", apn.apn)
        putOpt("numeric", apn.numeric)
        putOpt("mcc", apn.mcc)
        putOpt("mnc", apn.mnc)
        putOpt("user", apn.user)
        putOpt("password", apn.password)
        putOpt("server", apn.server)
        putOpt("proxy", apn.proxy)
        putOpt("port", apn.port)
        putOpt("mmsc", apn.mmsc)
        putOpt("mmsproxy", apn.mmsproxy)
        putOpt("mmsport", apn.mmsport)
        putOpt("authtype", apn.authtype)
        putOpt("type", apn.type)
        putOpt("protocol", apn.protocol)
        putOpt("roaming_protocol", apn.roaming_protocol)
        putOpt("carrier_enabled", apn.carrier_enabled)
        putOpt("bearer", apn.bearer)
        putOpt("mvno_type", apn.mvno_type)
        putOpt("mvno_match_data", apn.mvno_match_data)
        putOpt("current", apn.current)
    }

    /** Builds a [SunmiApnSetting] from JSON, setting only the fields present. */
    private fun apnFromJson(json: JSONObject): SunmiApnSetting = SunmiApnSetting().apply {
        if (json.has("_id")) _id = json.getInt("_id")
        if (json.has("name")) name = json.getString("name")
        if (json.has("apn")) apn = json.getString("apn")
        if (json.has("numeric")) numeric = json.getString("numeric")
        if (json.has("mcc")) mcc = json.getString("mcc")
        if (json.has("mnc")) mnc = json.getString("mnc")
        if (json.has("user")) user = json.getString("user")
        if (json.has("password")) password = json.getString("password")
        if (json.has("server")) server = json.getString("server")
        if (json.has("proxy")) proxy = json.getString("proxy")
        if (json.has("port")) port = json.getString("port")
        if (json.has("mmsc")) mmsc = json.getString("mmsc")
        if (json.has("mmsproxy")) mmsproxy = json.getString("mmsproxy")
        if (json.has("mmsport")) mmsport = json.getString("mmsport")
        if (json.has("authtype")) authtype = json.getInt("authtype")
        if (json.has("type")) type = json.getString("type")
        if (json.has("protocol")) protocol = json.getString("protocol")
        if (json.has("roaming_protocol")) roaming_protocol = json.getString("roaming_protocol")
        if (json.has("carrier_enabled")) carrier_enabled = json.getBoolean("carrier_enabled")
        if (json.has("bearer")) bearer = json.getInt("bearer")
        if (json.has("mvno_type")) mvno_type = json.getString("mvno_type")
        if (json.has("mvno_match_data")) mvno_match_data = json.getString("mvno_match_data")
        if (json.has("current")) current = json.getInt("current")
    }
}
