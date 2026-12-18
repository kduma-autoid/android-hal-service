package dev.duma.android.hal.dotnet

import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeJsonTest {
    @Test
    fun optionalSettingsAreLeftToTheSdk() {
        val options = parseOptions("""{"clientId":"test"}""")
        assertEquals(HalMode.AUTO, options.mode)
        assertNull(options.commandTimeoutMs)
        assertNull(options.tokenRequestTimeoutMs)
        assertNull(options.maxReconnectDelayMs)
        assertNull(options.token)
    }

    @Test
    fun readsManagedOptionsAndProtectsSecretsOnFailure() {
        val options = parseOptions(
            """{"clientId":"test","serviceKey":"key","token":"token","mode":"AUTO",
                "requestedPermissions":["scan"],"autoRequestToken":true,
                "commandTimeoutMs":1200,"tokenRequestTimeoutMs":6000,"maxReconnectDelayMs":2000,
                "localRoutes":{"example.get":"example"},"localRoutePrefixes":{"scan":"reader"}}"""
        )
        assertEquals(listOf("scan"), options.requestedPermissions)
        assertEquals("example", options.localRoutes["example.get"])
        assertEquals("reader", options.localRoutePrefixes["scan"])
        assertEquals(1200L, options.commandTimeoutMs)
        assertEquals(6000L, options.tokenRequestTimeoutMs)
        assertEquals(2000L, options.maxReconnectDelayMs)
        val error = assertThrows(IllegalArgumentException::class.java) {
            parseOptions("""{"clientId":"test","token":"secret","mode":"UNKNOWN"}""")
        }
        assertEquals("Invalid HAL client options", error.message)
        assertNull(error.cause)
    }

    @Test
    fun keepsPayloadsAndMetadataSeparate() {
        val body = """{"mode":"offline","local":{"plugins":[]}}"""
        val result = HalResult(body, null, null, true).json()
        assertEquals(
            Json.parseToJsonElement("""{"body":$body,"provider":null,"sourceId":null,"executedLocally":true}"""),
            Json.parseToJsonElement(result),
        )
        val event = HalEvent("scan", "[1,2]", "plugin", "component", 1234567890123L).json()
        assertEquals(
            Json.parseToJsonElement(
                """{"name":"scan","data":[1,2],"source":"plugin","sourceId":"component","buildVersionCode":1234567890123}"""
            ),
            Json.parseToJsonElement(event),
        )
        val plain = Json.parseToJsonElement(HalEvent("test", "{broken", null).json()).jsonObject
        assertEquals(JsonPrimitive("{broken"), plain["data"])
        val empty = Json.parseToJsonElement(HalResult(null, null, null, false).json()).jsonObject
        assertEquals(JsonNull, empty["body"])
    }

    @Test
    fun tokenHasNullableEpochMillisecondsAndStringPermissions() {
        val token = TokenInfo("test", listOf("scan"), null).json()
        assertEquals(
            Json.parseToJsonElement("""{"token":"test","permissions":["scan"],"expiresAt":null}"""),
            Json.parseToJsonElement(token),
        )
    }
}
