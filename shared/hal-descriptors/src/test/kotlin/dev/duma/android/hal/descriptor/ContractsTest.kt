package dev.duma.android.hal.descriptor

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import kotlin.test.*

internal fun sampleCatalog() = Catalog(SCHEMA_VERSION, listOf(
    Contract("light", "Light", "Indicator", 1, listOf(
        Command("light.off", "Switch off", "light", listOf(CommandExample("Default", buildJsonObject {}))),
        Command("light.debug", "Diagnostics", "light", listOf(CommandExample("Default", buildJsonObject {})), experimental = true)
    ), isInterface = true),
    Contract("sunmi.led", "LED", "Sunmi provider", 1, emptyList(), bindings = listOf(Binding("light", 50)), devices = setOf("sunmi"))
))

class ContractsTest {
    @Test fun roundTrip() {
        val original = sampleCatalog()
        val encoded = contractJson.encodeToString(original)
        assertEquals(original, contractJson.decodeFromString<Catalog>(encoded))
        val example = contractJson.encodeToJsonElement(original.contracts.first().methods.first().examples.single()).jsonObject
        assertEquals(buildJsonObject {}, example["input"])
        assertFalse("output" in example)
    }

    @Test fun rejectsUnversionedAndFutureCatalogs() {
        assertFailsWith<SerializationException> { contractJson.decodeFromString<Catalog>("""{"contracts":[]}""") }
        assertFailsWith<IllegalArgumentException> { Catalog(2, emptyList()) }
    }

    @Test fun variantsAreIndependent() {
        val catalog = sampleCatalog()
        assertEquals(listOf("light.off"), catalog.forDevice("generic", false).contracts.single().methods.map { it.name })
        assertEquals(2, catalog.forDevice("sunmi", false).contracts.size)
        assertEquals(catalog, catalog.forDevice("sunmi", true))
    }
}
