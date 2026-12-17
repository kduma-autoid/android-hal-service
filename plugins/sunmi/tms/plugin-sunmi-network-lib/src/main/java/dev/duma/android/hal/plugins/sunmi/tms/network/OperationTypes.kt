package dev.duma.android.hal.plugins.sunmi.tms.network

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object EnableMobileNetworkInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIdx", "Slot idx.", Shape(Kind.INTEGER)),
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetDefaultDataSlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets default data SIM card slot index", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetDefaultDataSlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object SetMobileDataLockedInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("locked", "Locked.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetMobileDataStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets overall mobile data on/off status", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object GetMobileDataStatusBySlotInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object GetMobileDataStatusBySlotOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets mobile data status for specific slot", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object GetDataRoamingEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object GetDataRoamingEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets data roaming status for slot", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object SetDataRoamingEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER)),
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsActiveSlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object IsActiveSlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if SIM slot is active", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object EnableWIFIInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("isEnable", "Is enable.", Shape(Kind.BOOLEAN))
    ))
}

internal object ConnectWifiSsidInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING))
    ))
}

internal object RemoveWifiSsidInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING))
    ))
}

internal object AddNetworkInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING)),
        Field("preSharedKey", "Pre shared key.", Shape(Kind.STRING), required = false)
    ))
}

internal object AddNetworkOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Saves Wi-Fi SSID. Returns networkId.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object UpdateNetworkInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING)),
        Field("preSharedKey", "Pre shared key.", Shape(Kind.STRING), required = false),
        Field("networkId", "Network id.", Shape(Kind.INTEGER))
    ))
}

internal object UpdateNetworkOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Modifies saved Wi-Fi. Returns networkId.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RemoveNetworkInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("networkId", "Network id.", Shape(Kind.INTEGER))
    ))
}

internal object GetConfiguredNetworksOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets all saved Wi-Fi networks", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("ssid", "Ssid.", Shape(Kind.STRING)),
                Field("networkId", "Network id.", Shape(Kind.INTEGER))
            ))), required = false)
    ))
}

internal object AddWifiSsidByWifiConfigurationInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING)),
        Field("pwd", "Pwd.", Shape(Kind.STRING), required = false),
        Field("security_type", "Security type.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetWifiStaticIpInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Status.", Shape(Kind.BOOLEAN)),
        Field("ipAddr", "Ip addr.", Shape(Kind.STRING), required = false),
        Field("gateway", "Gateway.", Shape(Kind.STRING), required = false),
        Field("networkPrefixLength", "Network prefix length.", Shape(Kind.INTEGER), required = false),
        Field("dns1", "Dns1.", Shape(Kind.STRING), required = false),
        Field("dns2", "Dns2.", Shape(Kind.STRING), required = false),
        Field("reconnect", "Reconnect.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object InstallWlanCertificateInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING)),
        Field("certData", "Cert data.", Shape(Kind.STRING)),
        Field("password", "Password.", Shape(Kind.STRING), required = false)
    ))
}

internal object SetCustomNtpServerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("server", "Server.", Shape(Kind.STRING))
    ))
}

internal object GetCustomNtpServerOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets configured NTP server address", Shape(Kind.STRING), required = false)
    ))
}

internal object TurnOnWifiHotspotInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssid", "Ssid.", Shape(Kind.STRING)),
        Field("preShareKey", "Pre share key.", Shape(Kind.STRING)),
        Field("keyManagement", "Key management.", Shape(Kind.INTEGER))
    ))
}

internal object IsWifiHotspotEnableOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if Wi-Fi hotspot is enabled", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object EnableEthernetInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetTrafficOfEachAppInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("networkType", "Network type.", Shape(Kind.INTEGER)),
        Field("startTime", "Start time.", Shape(Kind.INTEGER)),
        Field("endTime", "End time.", Shape(Kind.INTEGER))
    ))
}

internal object GetTrafficOfEachAppOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets per-app network data usage (networkType: 0=mobile, 1=wifi)", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("packageName", "Android application package name.", Shape(Kind.STRING)),
                Field("uid", "Uid.", Shape(Kind.INTEGER)),
                Field("rxBytes", "Rx bytes.", Shape(Kind.INTEGER)),
                Field("txBytes", "Tx bytes.", Shape(Kind.INTEGER)),
                Field("rxPackets", "Rx packets.", Shape(Kind.INTEGER)),
                Field("txPackets", "Tx packets.", Shape(Kind.INTEGER)),
                Field("beginTimeStamp", "Begin time stamp.", Shape(Kind.INTEGER)),
                Field("endTimeStamp", "End time stamp.", Shape(Kind.INTEGER))
            ))), required = false)
    ))
}

internal object QueryTrafficUsageSummaryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("networkType", "Network type.", Shape(Kind.INTEGER)),
        Field("startTime", "Start time.", Shape(Kind.INTEGER)),
        Field("endTime", "End time.", Shape(Kind.INTEGER))
    ))
}

internal object QueryTrafficUsageSummaryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets total device data usage (networkType: 0=mobile, 1=wifi)", Shape(fields = listOf(
            Field("rxBytes", "Rx bytes.", Shape(Kind.INTEGER)),
            Field("txBytes", "Tx bytes.", Shape(Kind.INTEGER)),
            Field("rxPackets", "Rx packets.", Shape(Kind.INTEGER)),
            Field("txPackets", "Tx packets.", Shape(Kind.INTEGER)),
            Field("beginTimeStamp", "Begin time stamp.", Shape(Kind.INTEGER)),
            Field("endTimeStamp", "End time stamp.", Shape(Kind.INTEGER))
        )), required = false)
    ))
}

internal object GetCurrentApnV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the current APN (v3)", Shape(fields = listOf(
            Field("name", "Name.", Shape(Kind.STRING)),
            Field("apn", "Apn.", Shape(Kind.STRING)),
            Field("mcc", "Mcc.", Shape(Kind.STRING)),
            Field("mnc", "Mnc.", Shape(Kind.STRING)),
            Field("type", "Type.", Shape(Kind.STRING))
        )), required = false)
    ))
}

internal object QueryPreferApnBySlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object QueryPreferApnBySlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the preferred APN for a SIM slot (v3)", Shape(fields = listOf(
            Field("name", "Name.", Shape(Kind.STRING)),
            Field("apn", "Apn.", Shape(Kind.STRING))
        )), required = false)
    ))
}

internal object GetApnListV3Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filter", "Filter.", Shape(fields = listOf(
            Field("numeric", "Numeric.", Shape(Kind.STRING))
        )), required = false)
    ))
}

internal object GetApnListV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Lists APNs (v3), optionally filtered", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("_id", " id.", Shape(Kind.INTEGER)),
                Field("name", "Name.", Shape(Kind.STRING)),
                Field("apn", "Apn.", Shape(Kind.STRING))
            ))), required = false)
    ))
}

internal object AddApnV3Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("apns", "Apns.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("name", "Name.", Shape(Kind.STRING)),
                Field("apn", "Apn.", Shape(Kind.STRING)),
                Field("mcc", "Mcc.", Shape(Kind.STRING)),
                Field("mnc", "Mnc.", Shape(Kind.STRING)),
                Field("type", "Type.", Shape(Kind.STRING))
            ))))
    ))
}

internal object AddApnV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Adds one or more APNs (v3). Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object UpdateApnV3Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("apn", "Apn.", Shape(fields = listOf(
            Field("_id", " id.", Shape(Kind.INTEGER)),
            Field("name", "Name.", Shape(Kind.STRING)),
            Field("apn", "Apn.", Shape(Kind.STRING))
        )))
    ))
}

internal object UpdateApnV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Updates an APN (v3). Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeleteApnV3Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("apn", "Apn.", Shape(fields = listOf(
            Field("_id", " id.", Shape(Kind.INTEGER))
        )))
    ))
}

internal object DeleteApnV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Deletes an APN (v3). Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetApnV3Input : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("apnId", "Apn id.", Shape(Kind.INTEGER))
    ))
}

internal object SetApnV3Output : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Sets the active APN by id (v3). Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetPreferApnBySlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER)),
        Field("apnId", "Apn id.", Shape(Kind.INTEGER))
    ))
}

internal object SetPreferApnBySlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Sets the preferred APN for a SIM slot. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object AddSsidToWifiSsidWhiteListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssids", "Wi-Fi network names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object AddSsidToWifiSsidWhiteListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Adds SSIDs to the Wi-Fi SSID white list. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RemoveSsidFromWifiSsidWhiteListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ssids", "Wi-Fi network names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object RemoveSsidFromWifiSsidWhiteListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Removes SSIDs from the Wi-Fi SSID white list. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object GetWifiSsidWhiteListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the Wi-Fi SSID white list", Shape(Kind.ARRAY, items = Shape(Kind.STRING)), required = false)
    ))
}

internal object EnableWifiSsidWhiteListInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object EnableWifiSsidWhiteListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Enables or disables the Wi-Fi SSID white list. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object IsWifiSsidWhiteListEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks whether the Wi-Fi SSID white list is enabled", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RequestRouteToIpInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("ip", "Ip.", Shape(Kind.STRING)),
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object RequestRouteToIpOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Adds or removes a static route to an IP. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object GetRequestRouteIpsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Routes by destination IP address.", Shape(Kind.MAP, items = Shape(Kind.INTEGER)))
    ))
}

internal object SetDataAutoSwitchInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetDataAutoSwitchOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Enables or disables automatic data switching. Returns result code.", Shape(Kind.INTEGER), required = false)
    ))
}
