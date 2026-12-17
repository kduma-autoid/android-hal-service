package fixture

import dev.duma.android.hal.descriptor.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class FixtureTest {
    @Test fun generatedRegistration() = runTest {
        val c = FixtureHal.contract
        Catalog(SCHEMA_VERSION, listOf(c)).validate()
        assertEquals(listOf("Zero", "One"), c.methods.single { it.name == "fixture.get" }.examples.map { it.title })
        val registry = Registry(Fixture(), FixtureHal.routes, { "unknown" }, { "invalid" })
        assertEquals("stopped", registry.dispatch("fixture.stop", buildJsonObject {}))
        assertEquals("1", registry.dispatch("fixture.get", buildJsonObject { put("id", 1) }))
        assertEquals("invalid", registry.dispatch("fixture.get", buildJsonObject { put("id", -1) }))
    }
}
