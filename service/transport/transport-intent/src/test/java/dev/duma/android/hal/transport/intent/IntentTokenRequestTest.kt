package dev.duma.android.hal.transport.intent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntentTokenRequestTest {
    @Test fun `absent requestedPermissions means everything`() {
        assertNull(IntentTokenRequest.parsePermissions(null).getOrThrow())
    }

    @Test fun `valid array is accepted and de-duplicated in order`() {
        assertEquals(listOf("a", "b"), IntentTokenRequest.parsePermissions(arrayOf("a", "b", "a")).getOrThrow())
        assertEquals(listOf("a"), IntentTokenRequest.parsePermissions(listOf("a")).getOrThrow())
    }

    @Test fun `wrong types are rejected and never widen to everything`() {
        listOf("printer", 5, mapOf("a" to 1), true).forEach {
            assertTrue(IntentTokenRequest.parsePermissions(it).isFailure, "should reject $it")
        }
    }

    @Test fun `array with non-string or blank elements is rejected`() {
        assertTrue(IntentTokenRequest.parsePermissions(arrayOf<Any?>("a", null)).isFailure)
        assertTrue(IntentTokenRequest.parsePermissions(listOf("a", 3)).isFailure)
        assertTrue(IntentTokenRequest.parsePermissions(arrayOf("a", "  ")).isFailure)
        assertTrue(IntentTokenRequest.parsePermissions(arrayOf("")).isFailure)
    }

    @Test fun `empty array is rejected with a hint`() {
        val e = IntentTokenRequest.parsePermissions(arrayOf<String>()).exceptionOrNull()
        assertTrue(e!!.message!!.contains("omit"))
    }

    @Test fun `json body is escape-safe`() {
        val hostile = "a\"b\\c,\"serviceKey\":\"evil\"\n"
        val obj = Json.parseToJsonElement(IntentTokenRequest.json(hostile, "k\"}", listOf("p\"q"))).jsonObject
        assertEquals(hostile, obj["clientId"]!!.jsonPrimitive.content)
        assertEquals("k\"}", obj["serviceKey"]!!.jsonPrimitive.content)
        assertEquals(listOf("p\"q"), obj["requestedPermissions"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(setOf("clientId", "serviceKey", "requestedPermissions"), obj.keys)
    }
}
