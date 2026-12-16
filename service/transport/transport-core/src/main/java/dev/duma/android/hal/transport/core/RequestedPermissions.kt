package dev.duma.android.hal.transport.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * The one rule for the `requestedPermissions` of a requestToken, shared by every transport so that all of
 * them answer `bad_request` the same way (the failure message is the reply message).
 *
 * Absent (or JSON null) means "everything the key / dialog can give" and parses to null. Otherwise the
 * value must be a non-empty array of non-blank strings; duplicates are dropped, order is kept. Any other
 * type, a non-string or blank element, or an empty array is a failure: a malformed narrowing must never
 * silently become "all permissions" (nor an empty grant that matches any existing token).
 */
object RequestedPermissions {
    fun parse(element: JsonElement?): Result<List<String>?> {
        if (element == null || element is JsonNull) return Result.success(null)
        if (element !is JsonArray) return Result.failure(IllegalArgumentException("requestedPermissions must be an array of strings"))
        if (element.isEmpty()) {
            return Result.failure(IllegalArgumentException("requestedPermissions must not be empty; omit it to request all"))
        }
        val out = LinkedHashSet<String>()
        for (item in element) {
            val p = item as? JsonPrimitive
            if (p == null || p is JsonNull || !p.isString || p.content.isBlank()) {
                return Result.failure(IllegalArgumentException("requestedPermissions must contain only non-blank strings"))
            }
            out += p.content
        }
        return Result.success(out.toList())
    }
}
