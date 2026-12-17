package dev.duma.android.hal.descriptor

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class RegistryTest {
    private val method = sampleCatalog().contracts.first().methods.first().copy(
        inputs = Shape(fields = listOf(Field("ms", "Time", Shape(Kind.INTEGER), false, JsonPrimitive(0)))))
    private val input = buildJsonObject { put("ms", "private") }
    private val violations = mutableListOf<Violation>()
    private val calls = mutableListOf<JsonObject>()
    private val route = Registration<Unit, String>(method) { _, json -> calls.add(json); "ok" }
    private fun registry(mode: ValidationMode) = Registry(Unit, listOf(route), { "missing" }, { "invalid" },
        mode, violations::add)

    @Test fun enforcementHappensBeforeAnyHandler() = runTest {
        val registry = registry(ValidationMode.ENFORCE)
        assertEquals(listOf(method), registry.methods)
        assertEquals("missing", registry.dispatch("unknown", input))
        assertEquals("invalid", registry.dispatch(method.name, input))
        assertTrue(calls.isEmpty())
        assertEquals("ok", registry.dispatch(method.name, buildJsonObject {}))
        assertEquals(JsonPrimitive(0), calls.single()["ms"])
    }

    @Test fun observationPreservesInputAndDoesNotLogThePayload() = runTest {
        for (mode in listOf(ValidationMode.OBSERVE, ValidationMode.OFF)) {
            assertEquals("ok", registry(mode).dispatch(method.name, input))
        }
        assertEquals(listOf(input, input), calls)
        assertEquals("$.ms", violations.single().path)
        assertFalse(violations.toString().contains("private"))
    }

    @Test fun duplicateAndUnavailableRoutes() = runTest {
        assertFailsWith<IllegalArgumentException> { Registry(Unit, listOf(route, route), { "" }, { "" }) }
        val debug = Registration<Unit, String>(method.copy(experimental = true)) { _, _ -> error("unreachable") }
        val registry = Registry(Unit, listOf(debug), { "missing" }, { "invalid" })
        assertTrue(registry.methods.isEmpty())
        assertEquals("missing", registry.dispatch(method.name, input))
    }

    @Test fun serializedHandlersShareALockAndReleaseItOnCancellation() = runTest {
        val entered = CompletableDeferred<Unit>()
        val a = Registration<Unit, String>(method, "device") { _, _ -> entered.complete(Unit); awaitCancellation() }
        val b = Registration<Unit, String>(method.copy(name = "light.on"), "device") { _, _ -> "ok" }
        val registry = Registry(Unit, listOf(a, b), { "missing" }, { "invalid" },
            policies = mapOf("device" to ExecutionPolicy.serialized(Mutex())))
        val first = launch { registry.dispatch(method.name, buildJsonObject {}) }
        entered.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { registry.dispatch("light.on", buildJsonObject {}) }
        assertFalse(second.isCompleted)
        first.cancelAndJoin()
        assertEquals("ok", second.await())
    }
}
