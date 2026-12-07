package dev.duma.android.hal.transport.core

import dev.duma.android.hal.contract.CommandResult

/** The JSON body of a failed command for transports that answer with plain text: `{"error":code,"message":message}`. */
fun CommandResult.Failure.toErrorJson(): String = errorJson(code, message)

/** `{"error":code,"message":message}`, with both strings escaped as JSON. */
fun errorJson(code: String, message: String): String = "{\"error\":${jsonString(code)},\"message\":${jsonString(message)}}"

/** [value] as a JSON string literal, quotes included. */
fun jsonString(value: String): String = buildString(value.length + 2) {
    append('"')
    for (c in value) {
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
    }
    append('"')
}
