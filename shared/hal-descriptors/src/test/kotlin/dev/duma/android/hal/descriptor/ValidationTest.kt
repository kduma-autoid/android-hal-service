package dev.duma.android.hal.descriptor

import kotlinx.serialization.json.*
import kotlin.test.*

class ValidationTest {
    private val timeout = Field("timeoutMs", "Auto release", Shape(Kind.INTEGER, minimum = 0.0),
        required = false, defaultValue = JsonPrimitive(0), feature = "timeout", featureAbove = 0.0)
    private val request = Shape(fields = listOf(timeout))

    @Test fun defaultsAndProviderFeatures() {
        val validator = Validator()
        val zero = buildJsonObject { put("timeoutMs", 0) }
        val timed = buildJsonObject { put("timeoutMs", 200) }
        assertEquals(zero, validator.validate(request, buildJsonObject {}, emptySet()))
        assertEquals(timed, validator.validate(request, timed, setOf("timeout")))
        for (data in listOf("""{"timeoutMs":-1}""", """{"timeoutMs":"1"}""", """{"timeoutMs":1.2}""",
            """{"timeoutMs":null}""", """{"unknown":1}""", timed.toString())) {
            assertFailsWith<InvalidValue> { validator.validate(request, Json.parseToJsonElement(data), emptySet()) }
        }
        val property = request.jsonSchema(features = emptySet())["properties"]!!.jsonObject["timeoutMs"]!!.jsonObject
        assertEquals(JsonPrimitive(0.0), property["maximum"])
        assertEquals(JsonPrimitive(0), property["default"])
    }

    @Test fun modelsAndNestedPaths() {
        val models = mapOf("Item" to Shape(fields = listOf(Field("label", "Label", Shape(Kind.STRING, nullable = true)))))
        val schema = Shape(Kind.ARRAY, items = Shape(model = "Item"), minItems = 1)
        val validator = Validator(models)
        validator.validate(schema, Json.parseToJsonElement("""[{"label":null}]"""))
        val error = assertFailsWith<InvalidValue> { validator.validate(schema, Json.parseToJsonElement("[{}]")) }
        assertEquals("$[0].label", error.path)
        assertEquals(JsonPrimitive("#/\$defs/Item"), schema.jsonSchema(models)["items"]!!.jsonObject["\$ref"])
    }

    @Test fun alternativesMustMatchExactlyOnce() {
        val alternatives = Shape(oneOf = listOf(Shape(Kind.NUMBER), Shape(Kind.INTEGER)))
        assertFailsWith<InvalidValue> { Validator().validate(alternatives, JsonPrimitive(1)) }
        Validator().validate(alternatives, JsonPrimitive(0.1))
        assertFailsWith<InvalidValue> { Validator().validate(alternatives, JsonPrimitive("0.1")) }
    }

    @Test fun invalidMetadataAndExamplesFailTheBuild() {
        val catalog = sampleCatalog()
        catalog.validate()
        val api = catalog.contracts.first()
        fun check(m: Command) = catalog.copy(contracts = listOf(api.copy(methods = listOf(m)))).validate()
        val method = api.methods.first()
        assertFailsWith<IllegalArgumentException> { check(method.copy(requiredPermission = "")) }
        assertFailsWith<IllegalArgumentException> { check(method.copy(outputs = Shape())) }
        assertFailsWith<IllegalArgumentException> { check(method.copy(inputs = Shape(fields = listOf(timeout, timeout)))) }
        assertFailsWith<IllegalArgumentException> { check(method.copy(inputs = Shape(model = "unknown"))) }
        assertFailsWith<InvalidValue> { check(method.copy(inputs = Shape(fields = listOf(timeout.copy(defaultValue = null, required = true))))) }
    }
}
