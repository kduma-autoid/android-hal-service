package dev.duma.android.hal.transport.ws

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Tests for [WsProtocol] — parsing client messages, serializing server responses/events,
 * and handling invalid input.
 */
class WsProtocolTest {
    @Test
    fun `parse requestToken message`() {
        val json = """{"id":"1","type":"requestToken","clientId":"app","serviceKey":"jwt"}"""
        val msg = WsProtocol.parse(json)
        assertIs<WsMessage.RequestToken>(msg)
        assertEquals("1", msg.id)
        assertEquals("app", msg.clientId)
        assertEquals("jwt", msg.serviceKey)
    }

    @Test
    fun `parse command message`() {
        val json = """{"id":"2","type":"command","method":"printer.print","params":{"x":1}}"""
        val msg = WsProtocol.parse(json)
        assertIs<WsMessage.Command>(msg)
        assertEquals("printer.print", msg.method)
    }

    @Test
    fun `parse subscribe with wildcards`() {
        val json = """{"id":"3","type":"subscribe","events":["scanner.barcode","rfid.*"]}"""
        val msg = WsProtocol.parse(json)
        assertIs<WsMessage.Subscribe>(msg)
        assertEquals(listOf("scanner.barcode", "rfid.*"), msg.events)
    }

    @Test
    fun `serialize response`() {
        val json = WsProtocol.serializeResponse("1", """{"status":"ok"}""")
        val parsed = Json.parseToJsonElement(json).jsonObject
        assertEquals("1", parsed["id"]?.jsonPrimitive?.content)
        assertEquals("response", parsed["type"]?.jsonPrimitive?.content)
        // No handling provider → no `provider` header.
        assertEquals(null, parsed["provider"])
    }

    @Test
    fun `serialize response with provider`() {
        val json = WsProtocol.serializeResponse("1", """{"ok":true}""", "sunmi.tms.led")
        val parsed = Json.parseToJsonElement(json).jsonObject
        // Handling provider exposed in the frame header, sibling of `result`.
        assertEquals("sunmi.tms.led", parsed["provider"]?.jsonPrimitive?.content)
        assertEquals("response", parsed["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `serialize event`() {
        val json = WsProtocol.serializeEvent("rfid.tag", """{"epc":"E200"}""", "sunmi.rfid")
        val parsed = Json.parseToJsonElement(json).jsonObject
        assertEquals("event", parsed["type"]?.jsonPrimitive?.content)
        assertEquals("rfid.tag", parsed["event"]?.jsonPrimitive?.content)
        // Emitting plugin id is exposed in the frame header, not inside `data`.
        assertEquals("sunmi.rfid", parsed["source"]?.jsonPrimitive?.content)
    }

    @Test
    fun `invalid json returns parse error`() {
        val msg = WsProtocol.parse("not json")
        assertIs<WsMessage.ParseError>(msg)
    }

    @Test
    fun `parse requestToken with requestedPermissions`() {
        val msg = WsProtocol.parse("""{"id":"1","type":"requestToken","clientId":"app","requestedPermissions":["printer.print","scale.read"]}""")
        assertIs<WsMessage.RequestToken>(msg)
        assertEquals(listOf("printer.print", "scale.read"), msg.requestedPermissions)
        assertEquals(null, (WsProtocol.parse("""{"id":"1","type":"requestToken","clientId":"app"}""") as WsMessage.RequestToken).requestedPermissions)
    }

    @Test
    fun `requestToken body is escape-safe`() {
        val hostile = "a\"b\\c,\"serviceKey\":\"evil\"\n"
        val body = WsProtocol.tokenRequestJson(
            WsMessage.RequestToken("1", hostile, serviceKey = "k\"}", requestedPermissions = listOf("p\"q"))
        )
        val obj = Json.parseToJsonElement(body).jsonObject
        assertEquals(hostile, obj["clientId"]!!.jsonPrimitive.content)
        assertEquals("k\"}", obj["serviceKey"]!!.jsonPrimitive.content)
        assertEquals(listOf("p\"q"), obj["requestedPermissions"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(setOf("clientId", "serviceKey", "requestedPermissions"), obj.keys)
    }

    @Test
    fun `requestToken body omits absent optional fields`() {
        val obj = Json.parseToJsonElement(WsProtocol.tokenRequestJson(WsMessage.RequestToken("1", "app", null))).jsonObject
        assertEquals(setOf("clientId"), obj.keys)
    }

    private fun parseReq(perms: String) =
        WsProtocol.parse("""{"id":"1","type":"requestToken","clientId":"app","requestedPermissions":$perms}""") as WsMessage.RequestToken

    @Test
    fun `requestedPermissions of the wrong type is an error and not everything`() {
        listOf("\"printer\"", "5", "{\"a\":1}", "true").forEach {
            val m = parseReq(it)
            assertEquals(null, m.requestedPermissions, it)
            assertTrue(m.requestedPermissionsError != null, it)
        }
    }

    @Test
    fun `requestedPermissions with non-string or blank elements is an error`() {
        listOf("[1]", "[null]", "[\"a\",\"\"]", "[\" \"]", "[{\"x\":1}]", "[[\"a\"]]").forEach {
            assertTrue(parseReq(it).requestedPermissionsError != null, it)
        }
    }

    @Test
    fun `empty requestedPermissions is an error mentioning omit`() {
        assertTrue(parseReq("[]").requestedPermissionsError!!.contains("omit"))
    }

    @Test
    fun `duplicate requestedPermissions are removed and null means absent`() {
        assertEquals(listOf("a", "b"), parseReq("""["a","b","a"]""").requestedPermissions)
        val m = parseReq("null")
        assertEquals(null, m.requestedPermissions)
        assertEquals(null, m.requestedPermissionsError)
    }
}
