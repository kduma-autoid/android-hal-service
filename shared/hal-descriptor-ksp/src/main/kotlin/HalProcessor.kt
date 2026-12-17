package dev.duma.android.hal.processor

import com.google.devtools.ksp.processing.*
import com.google.devtools.ksp.symbol.*
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

private const val API = "dev.duma.android.hal.descriptor"
private fun KSAnnotated.all(name: String) = annotations.filter {
    it.shortName.asString() == name && it.annotationType.resolve().declaration.qualifiedName?.asString() == "$API.$name"
}.toList()
private fun KSAnnotation.arg(name: String) = arguments.firstOrNull { it.name?.asString() == name }?.value
private fun KSAnnotation.str(name: String) = arg(name)?.toString().orEmpty()
private fun KSAnnotation.list(name: String) = (arg(name) as? List<*>)?.map { it.toString() }.orEmpty()
private fun KSAnnotation.provider(name: String) =
    (arg(name) as? KSType)?.declaration?.qualifiedName?.asString()?.takeUnless { it == "$API.NoShape" || it == "$API.NoExamples" }
private fun String.literal() = JsonPrimitive(this).toString().replace("$", "\\$")
private inline fun <reified T> expr(value: T) =
    "contractJson.decodeFromString<${T::class.simpleName}>(${contractJson.encodeToString(value).literal()})"

class HalProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor = Processor(environment)
}

private class Processor(private val env: SymbolProcessorEnvironment) : SymbolProcessor {
    private val emitted = mutableSetOf<String>()

    override fun process(resolver: Resolver): List<KSAnnotated> {
        val types = listOf("HalPluginSpec", "HalHandler").flatMap { annotation ->
            resolver.getSymbolsWithAnnotation("$API.$annotation").filterIsInstance<KSClassDeclaration>().toList()
        }.distinct()
        for (type in types) {
            if (!emitted.add(type.qualifiedName!!.asString())) continue
            try { generate(type) } catch (e: IllegalArgumentException) {
                env.logger.error("Invalid HAL declaration: ${e.message}", type)
            }
        }
        return emptyList()
    }

    private fun field(a: KSAnnotation): Field {
        val kind = Kind.valueOf(a.str("type").substringAfterLast('.'))
        val shape = Shape(kind, nullable = a.arg("nullable") == true,
            unit = a.str("unit").ifEmpty { null }, format = a.str("format").ifEmpty { null },
            allowedValues = a.list("allowedValues").map { if (kind == Kind.STRING) JsonPrimitive(it) else Json.parseToJsonElement(it) },
            minimum = a.str("minimum").ifEmpty { null }?.toDouble(),
            maximum = a.str("maximum").ifEmpty { null }?.toDouble())
        return Field(a.str("name"), a.str("description"), shape, a.arg("required") != false,
            a.str("defaultValue").takeIf { it.isNotEmpty() }?.let(Json::parseToJsonElement),
            a.str("feature").ifEmpty { null }, a.str("featureAbove").ifEmpty { null }?.toDouble())
    }

    private fun generate(owner: KSClassDeclaration) {
        val plugin = (owner.all("HalHandler").singleOrNull()?.arg("plugin") as? KSType)?.declaration ?: owner
        val spec = requireNotNull(plugin.all("HalPluginSpec").singleOrNull()) { "Missing @HalPluginSpec" }
        val id = spec.str("id")
        val pkg = owner.packageName.asString()
        val name = owner.simpleName.asString()
        val functions = owner.getAllFunctions().toList()
        val commands = functions.filter { it.all("HalCommand").isNotEmpty() }
        val events = functions.filter { it.all("HalEvent").isNotEmpty() }
        val names = mutableSetOf<String>()
        val routes = mutableListOf<String>()
        val eventSources = mutableListOf<String>()
        val aliases = sortedMapOf<String, String>()
        val resultTypes = mutableSetOf<String>()
        fun full(a: KSAnnotation): String {
            val relative = a.str("name")
            require(relative.matches(Regex("[a-zA-Z0-9_.-]+"))) { "Invalid operation name" }
            val key = if (relative.startsWith("$id.")) relative else "$id.$relative"
            require(names.add(key)) { "Duplicate operation $key" }
            return key
        }
        for (fn in commands) {
            val a = fn.all("HalCommand").single()
            val key = full(a)
            require(Modifier.PRIVATE !in fn.modifiers && Modifier.PROTECTED !in fn.modifiers) { "$key must be accessible" }
            for (alias in fn.all("HalImplements")) {
                val method = alias.str("method")
                require(aliases.put(method, key) == null) { "Duplicate implementation $method" }
                require(plugin.all("HalProvider").any { method.startsWith(it.str("interfaceId") + ".") }) {
                    "No provider binding for $method"
                }
            }
            val parameters = fn.parameters.map { it.type.resolve().declaration.qualifiedName?.asString() }
            val unified = parameters.lastOrNull() == "kotlin.Boolean" && fn.all("HalImplements").isNotEmpty()
            val inputParams = if (unified) parameters.dropLast(1) else parameters
            require(inputParams.isEmpty() || inputParams == listOf("kotlinx.serialization.json.JsonObject")) {
                "$key accepts a JsonObject and an optional Boolean on interface implementations"
            }
            resultTypes += requireNotNull(fn.returnType?.resolve()?.declaration?.qualifiedName?.asString())
            val input = fn.all("HalInput").map(::field)
            val output = fn.all("HalOutput").map(::field)
            val examples = fn.all("HalExample").map {
                CommandExample(it.str("title"), Json.parseToJsonElement(it.str("input")).jsonObject,
                    it.str("output").takeIf(String::isNotEmpty)?.let(Json::parseToJsonElement))
            }
            val errors = fn.all("HalError").map { DomainError(it.str("code"), it.str("type"), it.str("description")) }
            val descriptor = Command(key, a.str("description"), a.str("permission").ifEmpty { id },
                examples, Shape(fields = input), output.takeIf { it.isNotEmpty() }?.let { Shape(fields = it) },
                errors, a.str("group").ifEmpty { null }, a.arg("experimental") == true,
                a.arg("superRequired") == true, a.str("feature").ifEmpty { null })
            val overrides = buildList {
                a.provider("input")?.let { require(input.isEmpty()); add("inputs = $it.shape()") }
                a.provider("output")?.let { require(output.isEmpty()); add("outputs = $it.shape()") }
                a.provider("examples")?.let { require(examples.isEmpty()); add("examples = $it.examples()") }
            }
            val command = if (overrides.isEmpty()) {
                Catalog(SCHEMA_VERSION, listOf(Contract(id, spec.str("name"), spec.str("description"), 1, listOf(descriptor)))).validate()
                expr(descriptor)
            } else expr(descriptor) + ".copy(" + overrides.joinToString() + ")"
            val group = fn.all("HalExecution").singleOrNull()?.str("group")?.literal() ?: "null"
            fun handler(alias: Boolean): String {
                val args = buildList {
                    if (inputParams.isNotEmpty()) add("params")
                    if (unified) add(alias.toString())
                }
                return "{ receiver, params -> receiver.`${fn.simpleName.asString()}`(${args.joinToString()}) }"
            }
            val adapter = if (unified) ", interfaceHandler = ${handler(true)}" else ""
            routes += "Registration($command, $group$adapter) ${handler(false)}"
        }
        for (fn in events) {
            val a = fn.all("HalEvent").single()
            val payload = requireNotNull(a.provider("payload"))
            val examples = fn.all("HalEventExample").map { EventExample(it.str("title"), Json.parseToJsonElement(it.str("payload"))) }
            val event = Event(full(a), a.str("description"), a.str("permission").ifEmpty { id }, Shape(), examples,
                a.str("group").ifEmpty { null }, a.arg("experimental") == true)
            eventSources += expr(event) + ".copy(payload = $payload.shape())"
        }
        require(resultTypes.size <= 1) { "Handlers must share a return type" }
        val result = resultTypes.singleOrNull() ?: "Unit"
        val base = Contract(id, spec.str("name"), spec.str("description"), spec.str("version").toInt(), emptyList(),
            isInterface = spec.arg("isInterface") == true,
            bindings = plugin.all("HalProvider").map { Binding(it.str("interfaceId"), it.str("priority").toInt(), it.list("features").toSet()) },
            features = plugin.all("HalFeature").associate { it.str("key") to it.str("description") },
            experimental = spec.arg("experimental") == true, family = spec.str("family").ifEmpty { null },
            devices = spec.list("devices").toSet())
        val files = listOfNotNull(owner.containingFile, plugin.containingFile).distinct()
        env.codeGenerator.createNewFile(Dependencies(true, *files.toTypedArray()), pkg, "${name}Hal").bufferedWriter().use { out ->
            out.appendLine("package $pkg")
            out.appendLine("import $API.*")
            out.appendLine("internal object ${name}Hal {")
            out.appendLine("  val routes: List<Registration<$name, $result>> = listOf(")
            routes.forEach { out.appendLine("    $it,") }
            out.appendLine("  )")
            val bindings = aliases.entries.joinToString { (alias, native) -> alias.literal() + " to " + native.literal() }
            out.appendLine("  val aliases = mapOf<String, String>($bindings)")
            out.appendLine("  val contract = ${expr(base)}.copy(methods = routes.map { it.command },")
            out.appendLine("    events = listOf(${eventSources.joinToString()}))")
            out.appendLine("}")
        }
    }
}
