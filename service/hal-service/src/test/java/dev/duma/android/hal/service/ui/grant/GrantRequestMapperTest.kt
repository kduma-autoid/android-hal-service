package dev.duma.android.hal.service.ui.grant

import dev.duma.android.hal.service.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrantRequestMapperTest {
    private fun input(
        perms: List<String>? = listOf("printer.print"),
        pkg: String? = "com.acme.cashier",
        origin: String? = null,
        label: String? = "Acme Cashier",
        clientId: String = "acme-cashier",
        names: Map<String, String> = emptyMap(),
    ) = GrantRequestInput(clientId, pkg, origin, perms, deadlineMs = 99_000, appLabel = label, interfaceNames = names)

    @Test fun `installed app shows label and package`() {
        val s = GrantRequestMapper.map(input())
        assertEquals(ClientKind.App, s.kind)
        assertEquals("Acme Cashier", s.name)
        assertEquals("com.acme.cashier", s.identity)
        assertEquals("acme-cashier", s.clientId)
        assertEquals(GrantRisk.None, s.risk)
        assertFalse(s.demoteAlways)
        assertEquals(99_000, s.deadlineMs)
    }

    @Test fun `client id line is dropped when it repeats the name`() {
        assertNull(GrantRequestMapper.map(input(clientId = "acme cashier")).clientId)
        assertNull(GrantRequestMapper.map(input(clientId = "com.acme.cashier")).clientId)
    }

    @Test fun `web origin uses the client id as name and the origin as identity`() {
        val s = GrantRequestMapper.map(input(pkg = null, label = null, origin = "https://pos.example-shop.com", clientId = "pos-frontend"))
        assertEquals(ClientKind.Web, s.kind)
        assertEquals("pos-frontend", s.name)
        assertEquals("https://pos.example-shop.com", s.identity)
        assertNull(s.clientId)
        assertEquals(GrantRisk.None, s.risk)
    }

    @Test fun `package that is not installed is an unknown app with an error banner`() {
        val s = GrantRequestMapper.map(input(label = null, clientId = "unknown-client", pkg = "com.unknown.app"))
        assertEquals(ClientKind.Unknown, s.kind)
        assertEquals("unknown-client", s.name)
        assertEquals("com.unknown.app", s.identity)
        assertEquals(GrantRisk.Unknown, s.risk)
        assertTrue(s.demoteAlways)
    }

    @Test fun `no package and no origin is unknown without identity`() {
        val s = GrantRequestMapper.map(input(pkg = null, label = null, origin = null))
        assertEquals(ClientKind.Unknown, s.kind)
        assertNull(s.identity)
    }

    @Test fun `request for everything is a warning and demotes Always allow`() {
        for (perms in listOf(null, listOf("*"), listOf("printer.print", "*"))) {
            val s = GrantRequestMapper.map(input(perms = perms))
            assertEquals(GrantRisk.FullAccess, s.risk)
            assertTrue(s.demoteAlways)
            val row = s.rows.single()
            assertTrue(row.isEverything)
            assertEquals(listOf("*"), row.permissions)
        }
    }

    @Test fun `unknown wins over full access when both apply`() {
        assertEquals(GrantRisk.Unknown, GrantRequestMapper.map(input(perms = null, label = null)).risk)
    }

    @Test fun `plain http origin is flagged but loopback is not`() {
        fun risk(origin: String) = GrantRequestMapper.map(input(pkg = null, label = null, origin = origin)).risk
        assertEquals(GrantRisk.Unencrypted, risk("http://pos.example-shop.com"))
        assertEquals(GrantRisk.Unencrypted, risk("http://192.168.1.5:3000"))
        assertEquals(GrantRisk.None, risk("http://localhost:3000"))
        assertEquals(GrantRisk.None, risk("http://127.0.0.1:8080"))
        assertEquals(GrantRisk.None, risk("http://[::1]:8080"))
        assertEquals(GrantRisk.None, risk("https://pos.example-shop.com"))
    }

    @Test fun `permissions are grouped per interface in request order`() {
        val rows = GrantRequestMapper.map(
            input(perms = listOf("printer.print", "scale.read", "printer.cut", "printer.print")),
        ).rows
        assertEquals(listOf("printer", "scale"), rows.map { it.interfaceId })
        assertEquals(listOf("printer.print", "printer.cut"), rows[0].permissions)
        assertEquals(R.string.grant_iface_printer, rows[0].nameRes)
        assertNull(rows[0].name)
    }

    @Test fun `bare interface prefix means all methods`() {
        val row = GrantRequestMapper.map(input(perms = listOf("printer"))).rows.single()
        assertTrue(row.allMethods)
    }

    @Test fun `unknown interface takes the registry name, else the capitalised id`() {
        val rows = GrantRequestMapper.map(
            input(perms = listOf("demo.echo", "vendorx.do"), names = mapOf("demo" to "Demo")),
        ).rows
        assertEquals("Demo", rows[0].name)
        assertNull(rows[0].nameRes)
        assertEquals("Vendorx", rows[1].name)
    }

    @Test fun `super permission is marked`() {
        assertTrue(GrantRequestMapper.map(input(perms = listOf("printer.print", "printer.super"))).rows.single().isSuper)
    }

    @Test fun `empty request has no rows`() {
        assertTrue(GrantRequestMapper.map(input(perms = emptyList())).rows.isEmpty())
    }

    @Test fun `a huge client id is shortened for display`() {
        val huge = "x".repeat(10_000)
        val unknown = GrantRequestMapper.map(input(pkg = null, label = null, clientId = huge))
        assertEquals(GrantRequestMapper.MAX_DISPLAY, unknown.name.length)
        assertTrue(unknown.name.endsWith("\u2026"))
        val app = GrantRequestMapper.map(input(clientId = huge))
        assertEquals(GrantRequestMapper.MAX_DISPLAY, app.clientId!!.length)
        assertEquals("Acme Cashier", app.name)
    }
}
