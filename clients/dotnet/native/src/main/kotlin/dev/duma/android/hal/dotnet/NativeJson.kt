@file:JvmSynthetic

package dev.duma.android.hal.dotnet

import dev.duma.android.hal.client.HalClientBuilder
import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal class NativeOptions(
    val clientId: String,
    val requestedPermissions: List<String> = emptyList(),
    val serviceKey: String? = null,
    val autoRequestToken: Boolean = false,
    val commandTimeoutMs: Long? = null,
    val tokenRequestTimeoutMs: Long? = null,
    val maxReconnectDelayMs: Long? = null,
    val token: String? = null,
    val mode: HalMode = HalMode.AUTO,
    val localRoutes: Map<String, String> = emptyMap(),
    val localRoutePrefixes: Map<String, String> = emptyMap(),
    val servicePackage: String? = null,
    val serviceAction: String? = null,
) {
    fun configure(builder: HalClientBuilder) = builder.apply {
        clientId(clientId)
        requestedPermissions(requestedPermissions)
        autoRequestToken(autoRequestToken)
        mode(mode)
        serviceKey?.let(::serviceKey)
        token?.let(::token)
        commandTimeoutMs?.let(::commandTimeout)
        tokenRequestTimeoutMs?.let(::tokenRequestTimeout)
        maxReconnectDelayMs?.let(::maxReconnectDelay)
        servicePackage?.let(::servicePackage)
        serviceAction?.let(::serviceAction)
        localRoutes.forEach { (method, plugin) -> localRoute(method, plugin) }
        localRoutePrefixes.forEach { (prefix, plugin) -> localRoutePrefix(prefix, plugin) }
    }
}

internal fun parseOptions(json: String): NativeOptions = try {
    Json.decodeFromString<NativeOptions>(json)
} catch (_: IllegalArgumentException) {
    // JSON decoder diagnostics may include the service key or token.
    throw IllegalArgumentException("Invalid HAL client options")
}

internal fun TokenInfo.json() = buildJsonObject {
    put("token", token)
    put("permissions", buildJsonArray { permissions.forEach { add(JsonPrimitive(it)) } })
    put("expiresAt", expiresAt)
}.toString()

// Keep valid values nested. A plugin returning plain text must not crash the main thread.
private fun payload(value: String?) = when {
    value.isNullOrBlank() -> JsonNull
    else -> try {
        Json.parseToJsonElement(value)
    } catch (_: IllegalArgumentException) {
        JsonPrimitive(value)
    }
}

internal fun HalResult.json() = buildJsonObject {
    put("body", payload(body))
    put("provider", provider)
    put("sourceId", sourceId)
    put("executedLocally", executedLocally)
}.toString()

internal fun HalEvent.json() = buildJsonObject {
    put("name", name)
    put("data", payload(data))
    put("source", source)
    put("sourceId", sourceId)
    put("buildVersionCode", buildVersionCode)
}.toString()
