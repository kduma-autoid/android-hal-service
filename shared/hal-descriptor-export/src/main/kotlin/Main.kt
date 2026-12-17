package dev.duma.android.hal.export

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import java.io.File

private val pretty = Json(contractJson) { prettyPrint = true; encodeDefaults = false }

fun combine(parts: List<Catalog>): Catalog {
    val models = sortedMapOf<String, Shape>()
    for (part in parts) for ((name, shape) in part.models) {
        require(models.put(name, shape)?.let { it == shape } != false) { "Conflicting model $name" }
    }
    val contracts = parts.flatMap { it.contracts }.sortedBy { it.id }
    return Catalog(SCHEMA_VERSION, contracts, models).also { it.validate() }
}

fun export(catalog: Catalog, target: File, variants: File) {
    catalog.validate()
    target.mkdirs()
    variants.mkdirs()
    val schemas = mutableMapOf<String, String>()
    fun schema(name: String, shape: Shape) {
        require(name.matches(Regex("[A-Za-z0-9_.-]+")) && name !in schemas) { "Invalid or duplicate path $name" }
        schemas[name] = pretty.encodeToString(shape.jsonSchema(catalog.models)) + "\n"
    }
    for (c in catalog.contracts) {
        for (m in c.methods) {
            schema("${m.name}.input.json", m.inputs)
            m.outputs?.let { schema("${m.name}.output.json", it) }
        }
        c.events.forEach { schema("${it.name}.event.json", it.payload) }
    }
    val dir = target.resolve("schemas").apply { mkdirs() }
    dir.listFiles().orEmpty().filter { it.isFile && it.extension == "json" && it.name !in schemas }.forEach { it.delete() }
    schemas.forEach { (name, json) -> dir.resolve(name).writeText(json) }
    val file = target.resolve("catalog.json")
    fun operations(c: Catalog) = c.contracts.flatMap { owner ->
        owner.methods.map { it.name to pretty.encodeToString(it) } + owner.events.map { it.name to pretty.encodeToString(it) }
    }.toMap()
    val old = if (file.exists()) operations(contractJson.decodeFromString<Catalog>(file.readText())) else emptyMap()
    val current = operations(catalog)
    for (name in (old.keys + current.keys).sorted()) {
        when {
            name !in old -> println("+ $name")
            name !in current -> println("- $name")
            current[name] != old[name] -> println("~ $name")
        }
    }
    file.writeText(pretty.encodeToString(catalog) + "\n")
    for (device in listOf("generic", "sunmi")) for (dev in listOf(true, false)) {
        val variant = catalog.forDevice(device, dev)
        variant.validate()
        val suffix = if (dev) "Development" else "Stable"
        variants.resolve("$device$suffix.json").writeText(pretty.encodeToString(variant) + "\n")
    }
}

fun main(args: Array<String>) {
    val parts = args.drop(2).map { contractJson.decodeFromString<Catalog>(File(it).readText()) }
    export(combine(parts + Catalog(SCHEMA_VERSION, listOf(dev.duma.android.hal.interfaces.light, dev.duma.android.hal.interfaces.barcodeScanner,
        dev.duma.android.hal.interfaces.scale, dev.duma.android.hal.interfaces.printer, dev.duma.android.hal.interfaces.magneticCardReader))), File(args[0]), File(args[1]))
}
