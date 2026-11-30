package dev.duma.android.hal.service.ui.diagnostics

import dev.duma.android.hal.service.ui.settings.AboutInfo
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.PluginKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class DeviceInfo(val androidRelease: String, val sdk: Int, val model: String)

/**
 * The diagnostics report (improvement #1). The fields are an explicit allowlist: no device key, no
 * tokens (only counts), no certificates, no client identities. Adding a field here is a privacy decision.
 */
object DiagnosticsReport {
    private val json = Json { prettyPrint = true }

    /** Plugins the user may need to look at: not connected or not supported. */
    fun pluginsWithIssues(s: HalSnapshot) =
        s.plugins.count { it.kind == PluginKind.NotConnected || it.kind == PluginKind.NotSupported }

    fun realPlugins(s: HalSnapshot) = s.plugins.filter { it.kind != PluginKind.InterfaceDefiner }

    fun build(s: HalSnapshot, about: AboutInfo, device: DeviceInfo): String = json.encodeToString(
        kotlinx.serialization.json.JsonObject.serializer(),
        buildJsonObject {
            put("app", buildJsonObject {
                put("version", about.version)
                put("device", about.flavorDevice)
                put("development", about.development)
            })
            put("device", buildJsonObject {
                put("android", device.androidRelease)
                put("sdk", device.sdk)
                put("model", device.model)
            })
            put("service", buildJsonObject {
                put("state", s.service.name)
                put("address", "${s.host}:${s.port}")
                put("reachableFromNetwork", s.boundToAllInterfaces)
            })
            put("permissions", buildJsonObject {
                put("notificationsRequired", s.device.notificationsRequired)
                put("notifications", s.device.notificationsGranted)
                put("overlay", s.device.overlayGranted)
                put("keyboardFilter", s.device.keyboardFilterEnabled)
            })
            put("plugins", buildJsonArray {
                realPlugins(s).forEach {
                    add(buildJsonObject {
                        put("id", it.id)
                        put("name", it.name)
                        put("state", it.kind.name)
                        put("keyboardFilter", it.usesKeyboardFilter)
                    })
                }
            })
            put("interfaces", buildJsonArray {
                s.interfaces.forEach {
                    add(buildJsonObject {
                        put("id", it.id)
                        put("providers", it.total)
                        put("ready", it.ready)
                    })
                }
            })
            put("transports", buildJsonObject {
                put("on", s.transportsOn)
                put("total", s.transportsTotal)
            })
            put("tokens", buildJsonObject {
                put("count", s.tokenCount)
                put("fullAccess", s.fullAccessTokenCount)
            })
        },
    )
}
