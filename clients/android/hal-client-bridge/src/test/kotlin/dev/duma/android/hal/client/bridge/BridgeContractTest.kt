package dev.duma.android.hal.client.bridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares [BridgeContract] with the fixture shared with `clients/ts/packages/transport-native`
 * (its vitest `bridge-contract.test.ts` checks the TypeScript side), and the real payloads of [HalBridge]
 * against the fixture's keys.
 */
class BridgeContractTest {
    private val fixture = Json.parseToJsonElement(
        File("../../ts/packages/transport-native/contract/bridge-contract.json").also {
            assertTrue(it.isFile, "fixture not found at ${it.absolutePath}")
        }.readText(),
    ).jsonObject

    private fun strings(path: String, obj: kotlinx.serialization.json.JsonElement = fixture) =
        obj.jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun methodsMatch() {
        assertEquals(strings("methods", fixture["methods"]!!), BridgeContract.METHODS)
        val declared = HalBridge::class.java.methods.map { it.name }.toSet()
        for (m in BridgeContract.METHODS) assertTrue(m in declared, "HalBridge lacks $m")
    }

    @Test
    fun eventNamesMatch() {
        val expected = fixture["events"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertEquals(expected, BridgeContract.EVENTS)
    }

    @Test
    fun payloadKeysAndValuesMatch() {
        val payloads = fixture["payloads"]!!.jsonObject
        assertEquals(BridgeContract.EVENTS.values.toSet(), payloads.keys)
        for ((name, spec) in payloads) {
            assertEquals(strings("", spec.jsonObject["required"]!!), BridgeContract.EVENT_REQUIRED_KEYS[name], "$name required")
            assertEquals(strings("", spec.jsonObject["optional"]!!), BridgeContract.EVENT_OPTIONAL_KEYS[name], "$name optional")
        }
        val values = fixture["values"]!!.jsonObject
        assertEquals(strings("", values["connectionStates"]!!), BridgeContract.CONNECTION_STATES)
        assertEquals(strings("", values["authStates"]!!), BridgeContract.AUTH_STATES)
        assertEquals(strings("", values["remoteSubscriptionStates"]!!), BridgeContract.REMOTE_SUBSCRIPTION_STATES)
        assertEquals(strings("", values["authRequirements"]!!), BridgeContract.AUTH_REQUIREMENTS)
        val objects = fixture["objects"]!!.jsonObject
        assertEquals(strings("", objects["createClientOptions"]!!), BridgeContract.CREATE_CLIENT_OPTIONS_KEYS)
        assertEquals(strings("", objects["tokenRequest"]!!), BridgeContract.TOKEN_REQUEST_KEYS)
        assertEquals(strings("", objects["tokenResult"]!!), BridgeContract.TOKEN_RESULT_KEYS)
        assertEquals(strings("", objects["executeResult"]!!), BridgeContract.EXECUTE_RESULT_KEYS)
    }

    @Test
    fun emittedPayloadsUseOnlyContractKeysAndValues() {
        val backend = FakeBackend()
        val emitter = RecordingEmitter()
        val bridge = HalBridge(emitter, backend, kotlinx.coroutines.Dispatchers.Default)
        try {
            val id = kotlinx.coroutines.runBlocking { bridge.createClient("""{"clientId":"c"}""") }
            val c = backend.clients[0]
            kotlinx.coroutines.runBlocking { bridge.subscribe(id, listOf("p")) }
            await { c.active("p") == 1 }
            c.conn.value = dev.duma.android.hal.client.core.ConnectionState.UNAVAILABLE
            kotlinx.coroutines.runBlocking {
                bridge.setToken(id, "t")
                c.deliver(dev.duma.android.hal.client.core.HalEvent("p", "1", "s"), "p")
            }
            // setToken returns at once; an invalidation that overtakes the authenticate() it started drops its verdict
            // (the token is gone, so "authenticated" is never announced). Let the verdict arrive first.
            await(what = "authenticated") { emitter.named(BridgeContract.AUTH_STATE).any { it.json["state"]?.jsonPrimitive?.content == "authenticated" } }
            c.invalidate("token_revoked")
            c.subStates.value = mapOf("p" to dev.duma.android.hal.client.core.SubscriptionState(
                dev.duma.android.hal.client.core.SubscriptionState.Status.ACTIVE,
                remoteLeg = dev.duma.android.hal.client.core.SubscriptionState.RemoteLeg.ACTIVE))
            await { emitter.events.map { it.name }.toSet() == BridgeContract.EVENTS.values.toSet() }
            for (e in emitter.events) {
                val allowed = BridgeContract.EVENT_REQUIRED_KEYS.getValue(e.name) + BridgeContract.EVENT_OPTIONAL_KEYS.getValue(e.name)
                assertTrue(e.json.keys.all { it in allowed }, "${e.name} has keys ${e.json.keys}")
                assertTrue(BridgeContract.EVENT_REQUIRED_KEYS.getValue(e.name).all { it in e.json.keys }, "${e.name} lacks required keys")
                e.json["state"]?.jsonPrimitive?.content?.let {
                    val ok = when (e.name) {
                        BridgeContract.CONNECTION_STATE -> BridgeContract.CONNECTION_STATES
                        else -> BridgeContract.AUTH_STATES
                    }
                    assertTrue(it in ok, "${e.name} state $it")
                }
                e.json["remote"]?.jsonPrimitive?.content?.let { assertTrue(it in BridgeContract.REMOTE_SUBSCRIPTION_STATES) }
            }
            val exec = Json.parseToJsonElement(kotlinx.coroutines.runBlocking { bridge.execute(id, "r", "m", null) }).jsonObject
            assertTrue(exec.keys.all { it in BridgeContract.EXECUTE_RESULT_KEYS })
            val token = Json.parseToJsonElement(kotlinx.coroutines.runBlocking { bridge.requestToken(id, """{"clientId":"c"}""") }).jsonObject
            assertTrue(token.keys.all { it in BridgeContract.TOKEN_RESULT_KEYS })
        } finally {
            bridge.closeAll()
        }
    }
}
