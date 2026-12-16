package dev.duma.android.hal.transport.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestedPermissionsTest {
    private fun parse(json: String?) = RequestedPermissions.parse(json?.let { Json.parseToJsonElement(it) })

    @Test fun `absent and null mean everything`() {
        assertNull(parse(null).getOrThrow())
        assertNull(parse("null").getOrThrow())
    }

    @Test fun `valid arrays are de-duplicated in order`() {
        assertEquals(listOf("a", "b"), parse("""["a","b","a"]""").getOrThrow())
    }

    @Test fun `wrong types are failures`() {
        listOf("\"printer\"", "5", "true", "{}", "{\"a\":1}").forEach { assertTrue(it, parse(it).isFailure) }
    }

    @Test fun `bad elements are failures`() {
        listOf("""[1]""", """[null]""", """[""]""", """[" "]""", """["a",{}]""", """[["a"]]""").forEach {
            assertTrue(it, parse(it).isFailure)
        }
    }

    @Test fun `empty array is a failure that says to omit it`() {
        assertTrue(parse("[]").exceptionOrNull()!!.message!!.contains("omit"))
    }
}
