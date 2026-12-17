package dev.duma.android.hal.descriptor

import kotlinx.serialization.json.*

class InvalidValue(val path: String, val reason: String) : IllegalArgumentException("$path: $reason")

/** Null features means validate the general contract before selecting a provider. */
class Validator(private val models: Map<String, Shape> = emptyMap()) {
    fun validate(shape: Shape, value: JsonElement, features: Set<String>? = null): JsonElement =
        checkValue(shape, value, features, "$", 0)

    private fun checkValue(s: Shape, v: JsonElement, features: Set<String>?, path: String, depth: Int): JsonElement {
        fun reject(reason: String): Nothing = throw InvalidValue(path, reason)
        fun nested(child: Shape, value: JsonElement, suffix: String) =
            checkValue(child, value, features, path + suffix, depth + 1)
        if (depth > 64) reject("nesting limit exceeded")
        if (v == JsonNull) return if (s.nullable) v else reject("null is not allowed")
        if (s.allowedValues.isNotEmpty() && v !in s.allowedValues) reject("not an allowed value")
        s.model?.let { return nested(models.getValue(it), v, "") }
        if (s.oneOf.isNotEmpty()) {
            return s.oneOf.mapNotNull {
                try { nested(it, v, "") } catch (_: InvalidValue) { null }
            }.singleOrNull() ?: reject("expected exactly one matching variant")
        }
        when (s.type) {
            Kind.OBJECT -> {
                if (v !is JsonObject) reject("expected object")
                if (!s.open) for (key in v.keys) {
                    if (s.fields.none { it.name == key }) throw InvalidValue("$path.$key", "unknown field")
                }
                val result = v.toMutableMap()
                for (field in s.fields) {
                    val item = v[field.name] ?: field.defaultValue
                    if (item == null) {
                        if (field.required) throw InvalidValue("$path.${field.name}", "required field")
                        continue
                    }
                    val checked = nested(field.shape, item, ".${field.name}")
                    if (features != null && field.feature != null && field.feature !in features &&
                        (field.featureAbove == null || (checked as? JsonPrimitive)?.doubleOrNull?.let { it > field.featureAbove } == true)) {
                        throw InvalidValue("$path.${field.name}", "requires feature ${field.feature}")
                    }
                    result[field.name] = checked
                }
                return JsonObject(result)
            }
            Kind.MAP -> {
                if (v !is JsonObject) reject("expected map")
                return JsonObject(v.mapValues { (k, item) -> nested(requireNotNull(s.items), item, ".$k") })
            }
            Kind.ARRAY -> {
                if (v !is JsonArray) reject("expected array")
                if (s.minItems != null && v.size < s.minItems || s.maxItems != null && v.size > s.maxItems)
                    reject("invalid array length")
                return JsonArray(v.mapIndexed { i, item -> nested(requireNotNull(s.items), item, "[$i]") })
            }
            Kind.STRING -> {
                if (v !is JsonPrimitive || !v.isString) reject("expected string")
                val length = v.content.codePointCount(0, v.content.length)
                if (s.minLength != null && length < s.minLength || s.maxLength != null && length > s.maxLength)
                    reject("invalid string length")
                if (s.pattern != null && !Regex(s.pattern).containsMatchIn(v.content)) reject("unexpected format")
            }
            Kind.NUMBER, Kind.INTEGER -> {
                val n = (v as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBigDecimalOrNull()
                    ?: reject("expected number")
                if (s.type == Kind.INTEGER && n.stripTrailingZeros().scale() > 0) reject("expected integer")
                if (s.minimum != null && n < s.minimum.toBigDecimal() || s.maximum != null && n > s.maximum.toBigDecimal())
                    reject("out of range")
            }
            Kind.BOOLEAN -> if (v !is JsonPrimitive || v.isString || v.booleanOrNull == null) reject("expected boolean")
            Kind.ANY -> Unit
        }
        return v
    }

    fun checkShape(s: Shape) {
        require(s.model == null || s.model in models) { "Unknown model ${s.model}" }
        require(s.fields.map { it.name }.distinct().size == s.fields.size) { "Duplicate field" }
        require(s.fields.isEmpty() || s.type == Kind.OBJECT)
        require((s.items != null) == (s.type in setOf(Kind.MAP, Kind.ARRAY)))
        require(s.minimum == null || s.maximum == null || s.minimum <= s.maximum)
        for ((min, max) in listOf(s.minLength to s.maxLength, s.minItems to s.maxItems)) {
            require((min ?: 0) >= 0 && (min ?: 0) <= (max ?: Int.MAX_VALUE))
        }
        s.pattern?.let(::Regex)
        s.fields.forEach {
            require(it.name.isNotBlank() && it.description.isNotBlank())
            require(it.featureAbove == null || it.feature != null)
            checkShape(it.shape)
            it.defaultValue?.let { value -> validate(it.shape, value) }
        }
        s.items?.let(::checkShape)
        s.oneOf.forEach(::checkShape)
    }
}

fun Catalog.validate() {
    val validator = Validator(models)
    models.values.forEach(validator::checkShape)
    fun unique(keys: List<String>) = require(keys.all { it.isNotBlank() } && keys.distinct().size == keys.size) {
        "Empty or duplicate declaration: $keys"
    }
    unique(contracts.map { it.id })
    for (c in contracts) {
        require(c.name.isNotBlank() && c.description.isNotBlank() && c.version > 0)
        unique(c.methods.map { it.name } + c.events.map { it.name })
        for (binding in c.bindings) {
            val api = contracts.single { it.id == binding.interfaceId && it.isInterface }
            require(api.features.keys.containsAll(binding.features))
        }
        for (m in c.methods) {
            require(m.name.startsWith(c.id + ".") && m.description.isNotBlank() && m.requiredPermission.isNotBlank())
            require(m.examples.isNotEmpty()) { "Missing examples for ${m.name}" }
            unique(m.examples.map { it.title })
            unique(m.errors.map { it.code })
            require(m.errors.all { it.description.isNotBlank() && it.type.isNotBlank() })
            validator.checkShape(m.inputs)
            m.outputs?.let(validator::checkShape)
            for (example in m.examples) {
                validator.validate(m.inputs, example.input)
                if (m.outputs == null) require(example.output == null) else
                    validator.validate(m.outputs, requireNotNull(example.output) { "Missing output for ${m.name}" })
            }
        }
        for (e in c.events) {
            require(e.name.startsWith(c.id + ".") && e.description.isNotBlank() && e.requiredPermission.isNotBlank())
            require(e.examples.isNotEmpty())
            unique(e.examples.map { it.title })
            validator.checkShape(e.payload)
            e.examples.forEach { validator.validate(e.payload, it.payload) }
        }
    }
}
