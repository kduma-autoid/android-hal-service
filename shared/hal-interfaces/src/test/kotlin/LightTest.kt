package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import kotlin.test.*

class LightTest {
    @Test fun bothMultiFlashFormsAndProviderTimeout() {
        val validator = Validator()
        val schema = MultiFlash.shape()
        FlashExamples.examples().forEach { validator.validate(schema, it.input) }
        val both = JsonObject(FlashExamples.examples().flatMap { it.input.entries }.associate { it.toPair() })
        assertFailsWith<InvalidValue> { validator.validate(schema, both) }
        fun on(ms: Int) = buildJsonObject { put("color", "green"); put("timeoutMs", ms) }
        validator.validate(Steady.shape(), on(0), emptySet())
        validator.validate(Steady.shape(), on(1), setOf("timeout"))
        assertFailsWith<InvalidValue> { validator.validate(Steady.shape(), on(1), emptySet()) }
        validator.validate(RgbSteady.shape(), buildJsonObject { put("color", 7) })
    }
}
