package dev.duma.android.hal.client.example

import dev.duma.android.hal.routing.MethodSelector
import kotlinx.serialization.json.Json

/**
 * What the JSON console sends: a method with an optional provider pin (`demo.echo@demo.beta`). The SDK takes the
 * whole string as the method name, so [raw] is passed through; [method] and [provider] exist for display.
 */
data class CommandSpec(val method: String, val provider: String?) {
    val raw: String get() = if (provider == null) method else "$method@$provider"

    companion object {
        /** Throws [IllegalArgumentException] (with a user-readable message) for a blank method or an empty provider. */
        fun parse(text: String): CommandSpec {
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Method is empty" }
            val selector = MethodSelector.parse(trimmed)
            require(selector.name.isNotBlank()) { "Method is empty" }
            require(!trimmed.endsWith("@")) { "Provider after '@' is empty" }
            return CommandSpec(selector.name.trim(), selector.providerId?.trim())
        }

        /** `method@provider`, the provider-selection form of the SDK (plan section 11). */
        fun pinned(method: String, providerId: String): String = "$method@$providerId"

        /**
         * Validates the console's params field. Blank means "no params" (null); anything else must be valid JSON.
         * Throws [IllegalArgumentException] otherwise.
         */
        fun parseParams(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            try {
                Json.parseToJsonElement(trimmed)
            } catch (e: Exception) {
                throw IllegalArgumentException("Params are not valid JSON: ${e.message?.lineSequence()?.firstOrNull()}", e)
            }
            return trimmed
        }
    }
}
