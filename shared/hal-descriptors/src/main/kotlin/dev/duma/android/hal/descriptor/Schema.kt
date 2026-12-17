package dev.duma.android.hal.descriptor

import kotlinx.serialization.json.*

/** Render the same constraint tree as the runtime validator, specialized to a provider if known. */
fun Shape.jsonSchema(models: Map<String, Shape> = emptyMap(), features: Set<String>? = null): JsonObject {
    val references = mutableSetOf<String>()
    fun render(s: Shape): JsonObject = buildJsonObject {
        when {
            s.nullable -> {
                put("anyOf", JsonArray(listOf(render(s.copy(nullable = false)), buildJsonObject { put("type", "null") })))
                return@buildJsonObject
            }
            s.model != null -> {
                references += s.model
                put("\$ref", "#/\$defs/" + s.model.replace("~", "~0").replace("/", "~1"))
            }
            s.oneOf.isNotEmpty() -> put("oneOf", JsonArray(s.oneOf.map(::render)))
            s.type == Kind.ANY -> put("not", buildJsonObject { put("type", "null") })
            s.type == Kind.MAP -> {
                put("type", "object")
                put("additionalProperties", render(requireNotNull(s.items)))
            }
            s.type == Kind.OBJECT -> {
                put("type", "object")
                put("additionalProperties", s.open)
                putJsonObject("properties") {
                    for (f in s.fields) {
                        val limited = features != null && f.feature != null && f.feature !in features
                        if (limited && f.featureAbove == null) {
                            put(f.name, false)
                            continue
                        }
                        putJsonObject(f.name) {
                            val field = if (limited) f.shape.copy(maximum = minOf(f.shape.maximum ?: Double.MAX_VALUE,
                                requireNotNull(f.featureAbove))) else f.shape
                            render(field).forEach { (key, value) -> put(key, value) }
                            put("description", f.description)
                            f.defaultValue?.let { put("default", it) }
                            f.feature?.let { put("x-hal-feature", it) }
                            f.featureAbove?.let { put("x-hal-feature-above", it) }
                        }
                    }
                }
                put("required", JsonArray(s.fields.filter { it.required && it.defaultValue == null }.map { JsonPrimitive(it.name) }))
            }
            else -> put("type", s.type.name.lowercase())
        }
        if (s.type == Kind.ARRAY) put("items", render(requireNotNull(s.items)))
        if (s.allowedValues.isNotEmpty()) put("enum", JsonArray(s.allowedValues))
        s.minimum?.let { put("minimum", it) }
        s.maximum?.let { put("maximum", it) }
        s.minItems?.let { put("minItems", it) }
        s.maxItems?.let { put("maxItems", it) }
        s.minLength?.let { put("minLength", it) }
        s.maxLength?.let { put("maxLength", it) }
        s.pattern?.let { put("pattern", it) }
        s.format?.let { put("format", it) }
        s.unit?.let { put("x-hal-unit", it) }
    }
    return buildJsonObject {
        put("\$schema", "https://json-schema.org/draft/2020-12/schema")
        render(this@jsonSchema).forEach { (key, value) -> put(key, value) }
        val definitions = sortedMapOf<String, JsonObject>()
        while (true) {
            val key = references.firstOrNull { it !in definitions } ?: break
            definitions[key] = render(models.getValue(key))
        }
        if (definitions.isNotEmpty()) put("\$defs", JsonObject(definitions))
    }
}
