package dev.duma.android.hal.client.routing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// Tolerant accessors: a wrong type or a missing key is "absent", never an exception. HAL and the embedded
// runtime evolve independently, so the parsers must survive fields they do not know or that changed shape.

internal val lenientJson = Json { ignoreUnknownKeys = true }

internal fun parseObject(text: String?): JsonObject? {
    if (text.isNullOrBlank()) return null
    return try {
        lenientJson.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }
}

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.strings(key: String): List<String> =
    arr(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

internal fun JsonObject.objects(key: String): List<JsonObject> = arr(key)?.mapNotNull { it as? JsonObject } ?: emptyList()

/** `name` of every object in the array [key], or the plain strings when the array holds names. */
internal fun JsonObject.names(key: String): List<String> =
    arr(key)?.mapNotNull { e ->
        when (e) {
            is JsonObject -> e.str("name")
            is JsonPrimitive -> e.takeIf { it.isString }?.content
            else -> null
        }
    } ?: emptyList()

internal fun JsonElement.asObject(): JsonObject? = this as? JsonObject
