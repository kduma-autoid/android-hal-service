package dev.duma.android.hal.plugins.common.usbscanner

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Strict readers for method parameters; each throws [IllegalArgumentException], which a plugin answers with bad request. */
object JsonParams {
    fun checkKeys(params: JsonObject, allowed: Set<String>) {
        require(params.keys.all { it in allowed }) {
            "Unknown parameters: ${(params.keys - allowed).joinToString()}"
        }
    }

    /** A JSON number that is an integer; a string with digits is refused. */
    fun integer(params: JsonObject, key: String): Int {
        val value = params[key] as? JsonPrimitive
        require(value != null && !value.isString && value.intOrNull != null) { "$key must be an integer" }
        return value.intOrNull!!
    }

    fun string(params: JsonObject, key: String): String {
        val value = params[key] as? JsonPrimitive
        require(value != null && value.isString) { "$key must be a string" }
        return value.content
    }

    /** A JSON boolean; `"true"` or `1` is refused. */
    fun boolean(params: JsonObject, key: String): Boolean {
        val value = params[key] as? JsonPrimitive
        require(value != null && !value.isString && value.booleanOrNull != null) { "$key must be a boolean" }
        return value.booleanOrNull!!
    }

    /** Bytes as `0A 1B …`, upper case. */
    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

    /** [value] as hex byte pairs, whitespace ignored; [key] names it in the error. Callers bound its length first. */
    fun hexBytes(value: String, key: String): ByteArray {
        val hex = value.filterNot { it.isWhitespace() }
        require(hex.length % 2 == 0 && hex.all { it in "0123456789abcdefABCDEF" }) { "$key must contain hexadecimal byte pairs" }
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
