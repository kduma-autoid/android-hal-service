package dev.duma.android.hal.transport.intent

import dev.duma.android.hal.transport.core.RequestedPermissions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The requestToken body of the Intent transport: validation of the extras and escape-safe JSON building. */
internal object IntentTokenRequest {
    /** Built with a JSON builder: extras are caller-controlled and must not be able to break the document. */
    fun json(clientId: String, serviceKey: String?, requestedPermissions: List<String>?): String =
        buildJsonObject {
            put("clientId", clientId)
            serviceKey?.let { put("serviceKey", it) }
            requestedPermissions?.let { perms -> put("requestedPermissions", JsonArray(perms.map(::JsonPrimitive))) }
        }.toString()

    /**
     * Validates the raw `requestedPermissions` extra with the shared rule ([RequestedPermissions]): the extra
     * (String[] or a list) is mapped to a JSON value of the same shape, so a wrong type, a non-string element
     * and an empty array fail exactly as they do on the other transports.
     */
    fun parsePermissions(raw: Any?): Result<List<String>?> {
        val element: JsonElement? = when (raw) {
            null -> null
            is Array<*> -> JsonArray(raw.map(::toJson))
            is List<*> -> JsonArray(raw.map(::toJson))
            else -> toJson(raw)
        }
        return RequestedPermissions.parse(element)
    }

    private fun toJson(item: Any?): JsonElement = when (item) {
        null -> JsonNull
        is String -> JsonPrimitive(item)
        is Number -> JsonPrimitive(item)
        is Boolean -> JsonPrimitive(item)
        else -> JsonObject(emptyMap()) // any other type: not a string
    }
}
