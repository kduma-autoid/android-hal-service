package dev.duma.android.hal.descriptor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

const val SCHEMA_VERSION = 1

/** Canonical JSON for exports. An absent Kotlin value is distinct from a JSON null. */
val contractJson = Json { encodeDefaults = true; explicitNulls = false }

@Serializable
enum class Kind { STRING, INTEGER, NUMBER, BOOLEAN, OBJECT, ARRAY, MAP, ANY }

/** A closed object by default. A map has arbitrary keys with a common value schema [items]. */
@Serializable
data class Shape(
    val type: Kind = Kind.OBJECT,
    val fields: List<Field> = emptyList(),
    val items: Shape? = null,
    val model: String? = null,
    val oneOf: List<Shape> = emptyList(),
    val nullable: Boolean = false,
    val open: Boolean = false,
    val allowedValues: List<JsonElement> = emptyList(),
    val minimum: Double? = null,
    val maximum: Double? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
    val pattern: String? = null,
    val format: String? = null,
    val unit: String? = null
)

@Serializable
data class Field(
    val name: String,
    val description: String,
    val shape: Shape,
    val required: Boolean = true,
    val defaultValue: JsonElement? = null,
    val feature: String? = null,
    /** With a threshold, only numbers strictly above it require the feature. */
    val featureAbove: Double? = null
)

@Serializable
data class CommandExample(val title: String, val input: JsonObject, val output: JsonElement? = null)

@Serializable
data class EventExample(val title: String, val payload: JsonElement)

@Serializable
data class DomainError(val code: String, val type: String, val description: String)

@Serializable
data class Command(
    val name: String,
    val description: String,
    val requiredPermission: String,
    val examples: List<CommandExample>,
    val inputs: Shape = Shape(),
    /** Null means no response body. An empty object schema means a required empty JSON object. */
    val outputs: Shape? = null,
    val errors: List<DomainError> = emptyList(),
    val group: String? = null,
    val experimental: Boolean = false,
    val superRequired: Boolean = false,
    val feature: String? = null,
    val deprecated: String? = null
)

@Serializable
data class Event(
    val name: String,
    val description: String,
    val requiredPermission: String,
    val payload: Shape,
    val examples: List<EventExample>,
    val group: String? = null,
    val experimental: Boolean = false,
    val deprecated: String? = null
)

@Serializable
data class Binding(val interfaceId: String, val priority: Int, val features: Set<String> = emptySet())

@Serializable
data class Contract(
    val id: String,
    val name: String,
    val description: String,
    val version: Int,
    val methods: List<Command>,
    val events: List<Event> = emptyList(),
    val isInterface: Boolean = false,
    val bindings: List<Binding> = emptyList(),
    val features: Map<String, String> = emptyMap(),
    val capabilities: Set<String> = emptySet(),
    val experimental: Boolean = false,
    val family: String? = null,
    val devices: Set<String> = setOf("generic", "sunmi")
)

@Serializable
data class Catalog(
    val schemaVersion: Int,
    val contracts: List<Contract>,
    val models: Map<String, Shape> = emptyMap()
) {
    init { require(schemaVersion == SCHEMA_VERSION) { "Unsupported HAL schema version $schemaVersion" } }

    fun forDevice(device: String, development: Boolean): Catalog {
        val visible = contracts.filter { device in it.devices && (development || !it.experimental) }
        val interfaces = visible.filter { it.isInterface }.map { it.id }.toSet()
        return copy(contracts = visible.map { contract ->
            contract.copy(
                methods = contract.methods.filter { development || !it.experimental },
                events = contract.events.filter { development || !it.experimental },
                bindings = contract.bindings.filter { it.interfaceId in interfaces }
            )
        })
    }
}
