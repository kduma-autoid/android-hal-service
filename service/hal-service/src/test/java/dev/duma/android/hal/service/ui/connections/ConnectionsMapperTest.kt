package dev.duma.android.hal.service.ui.connections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionsMapperTest {
    private val server = ServerFacts(false, 8400, false)

    @Test fun `transports map to rows with their addresses`() {
        val ui = ConnectionsMapper.map(FakeConnectionsBackend.facts(), server, development = true)
        assertTrue(ui.running)
        assertEquals(listOf(TransportKind.Aidl, TransportKind.WebSocket, TransportKind.Http, TransportKind.Intent), ui.commands.map { it.kind })
        assertEquals("ws://127.0.0.1:8400/ws", ui.commands[1].url)
        assertEquals("http://127.0.0.1:8400/api", ui.commands[2].url)
        assertEquals("http://127.0.0.1:8400/api", ui.httpBaseUrl)
        assertNull(ui.commands[0].url)
        assertEquals(1, ui.broadcastSelected)
    }

    @Test fun `only the Intent and Broadcast transports are switches`() {
        val ui = ConnectionsMapper.map(FakeConnectionsBackend.facts(), server, true)
        assertEquals(listOf("intent", "broadcast"), (ui.commands + ui.events).filter { it.toggleable }.map { it.id })
        assertFalse(ui.events.first { it.id == "broadcast" }.on)
        assertTrue(ui.commands.first { it.id == "intent" }.on)
    }

    @Test fun `bound to all interfaces the URLs say localhost`() {
        val ui = ConnectionsMapper.map(FakeConnectionsBackend.facts(host = "0.0.0.0", port = 9000), ServerFacts(true, 9000, true), true)
        assertEquals("ws://localhost:9000/ws", ui.commands[1].url)
        assertEquals(ServerSummary(9000, true), ui.server)
    }

    @Test fun `an unknown transport keeps its own name`() {
        val facts = FakeConnectionsBackend.facts().copy(commands = listOf(TransportFact("quic", "QUIC", true, false, true)))
        val row = ConnectionsMapper.map(facts, server, false).commands.single()
        assertEquals(TransportKind.Other, row.kind)
        assertEquals("QUIC", row.displayName)
    }

    @Test fun `a stopped service has no transports but keeps the server summary`() {
        val ui = ConnectionsMapper.map(null, ServerFacts(true, 9001, false), true)
        assertTrue(ui.loaded)
        assertFalse(ui.running)
        assertTrue(ui.isEmpty)
        assertEquals(9001, ui.server.port)
    }

    @Test fun `summary shows the default port while the custom one is off`() {
        assertEquals(8400, ConnectionsMapper.map(null, ServerFacts(false, 9001, false), true).server.port)
    }

    @Test fun `broadcast events keep their groups and the main switch`() {
        val ui = ConnectionsMapper.mapBroadcast(FakeConnectionsBackend().broadcast)
        assertEquals(true, ui.masterOn)
        assertEquals(1, ui.selected)
        assertEquals("sunmi.card.nfcDetected", ui.groups.single().events[1].name)
        assertTrue(ui.groups.single().events[1].experimental)
        assertFalse(ConnectionsMapper.mapBroadcast(null).running)
    }

    @Test fun `ports are valid from 1 to 65535 written with digits`() {
        assertEquals(1, ConnectionsMapper.parsePort("1"))
        assertEquals(8400, ConnectionsMapper.parsePort(" 8400 "))
        assertEquals(65535, ConnectionsMapper.parsePort("65535"))
        for (bad in listOf("", " ", "0", "65536", "99999", "123456", "-1", "+80", "80.5", "8o", "0x50", "٣٣")) {
            assertNull("'$bad'", ConnectionsMapper.parsePort(bad))
        }
    }

    @Test fun `the form is an error only while the custom port is on and the text is bad`() {
        val saved = ServerFacts(false, 8400, false)
        assertFalse(ConnectionsMapper.serverState(ServerForm(false, "", false), saved).portError)
        assertTrue(ConnectionsMapper.serverState(ServerForm(true, "70000", false), saved).portError)
        assertFalse(ConnectionsMapper.serverState(ServerForm(true, "9000", false), saved).portError)
    }

    @Test fun `dirty means different from what is saved`() {
        val saved = ServerFacts(true, 9000, false)
        assertFalse(ConnectionsMapper.serverState(ConnectionsMapper.form(saved), saved).dirty)
        assertTrue(ConnectionsMapper.serverState(ServerForm(true, "9001", false), saved).dirty)
        assertTrue(ConnectionsMapper.serverState(ServerForm(true, "9000", true), saved).dirty)
        assertTrue(ConnectionsMapper.serverState(ServerForm(false, "9000", false), saved).dirty)
        // With the custom port off the port text does not matter.
        val off = ServerFacts(false, 8400, false)
        assertFalse(ConnectionsMapper.serverState(ServerForm(false, "1234", false), off).dirty)
    }

    @Test fun `save needs a change and a valid port`() {
        val saved = ServerFacts(false, 8400, false)
        assertFalse(ConnectionsMapper.serverState(ConnectionsMapper.form(saved), saved).canSave)
        assertFalse(ConnectionsMapper.serverState(ServerForm(true, "", false), saved).canSave)
        assertTrue(ConnectionsMapper.serverState(ServerForm(true, "9000", false), saved).canSave)
        assertTrue(ConnectionsMapper.serverState(ServerForm(false, "8400", true), saved).canSave)
        assertFalse(ConnectionsMapper.serverState(ServerForm(false, "8400", true), saved, saving = true).canSave)
    }

    @Test fun `the endpoint list is the five the server has`() {
        assertEquals(
            listOf("POST /api/token", "POST /api/execute", "GET /api/health", "GET /api/status", "GET /api/describe"),
            HttpEndpoint.entries.map { "${it.verb} ${it.path}" },
        )
    }
}
