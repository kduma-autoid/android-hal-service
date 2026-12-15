package dev.duma.android.hal.client.bridge

import kotlinx.serialization.json.JsonPrimitive

/**
 * Hand-rolled JSON assembly for payloads that embed an already-serialised JSON value (a command result,
 * an event's `data`). Going through a `JsonElement` would parse and re-print potentially large bodies; this
 * splices the text in as is, so nothing is double-encoded and no size limit is introduced here.
 */
internal class JsonObjectText {
    private val sb = StringBuilder("{")
    private var first = true

    private fun key(name: String) {
        if (!first) sb.append(',')
        first = false
        sb.append(quote(name)).append(':')
    }

    fun string(name: String, value: String?): JsonObjectText = apply {
        if (value != null) {
            key(name)
            sb.append(quote(value))
        }
    }

    fun bool(name: String, value: Boolean): JsonObjectText = apply {
        key(name)
        sb.append(value)
    }

    fun long(name: String, value: Long?): JsonObjectText = apply {
        if (value != null) {
            key(name)
            sb.append(value)
        }
    }

    /** [json] must already be valid JSON text; blank means `null`. */
    fun raw(name: String, json: String?): JsonObjectText = apply {
        key(name)
        sb.append(if (json.isNullOrBlank()) "null" else json)
    }

    fun stringArray(name: String, values: List<String>): JsonObjectText = apply {
        key(name)
        sb.append(values.joinToString(",", "[", "]") { quote(it) })
    }

    fun build(): String = sb.append('}').toString()

    companion object {
        fun quote(s: String): String = JsonPrimitive(s).toString()
    }
}
