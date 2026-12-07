package dev.duma.android.hal.service.ui.access

import dev.duma.android.hal.service.auth.AccessDecision
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessMapperTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test fun `wildcard token is full access and has one Everything row`() {
        val t = TokenMapper.map(tokenEntity(1, permissions = "*"), NOW)
        assertTrue(t.fullAccess)
        assertTrue(t.permissions.isEmpty())
        assertTrue(t.permissionRows.single().isEverything)
    }

    @Test fun `a token with no permissions may only call service methods`() {
        val t = TokenMapper.map(tokenEntity(1, permissions = ""), NOW)
        assertFalse(t.fullAccess)
        assertTrue(t.serviceMethodsOnly)
        assertTrue(t.permissionRows.isEmpty())
    }

    @Test fun `permissions are grouped by interface`() {
        val t = TokenMapper.map(tokenEntity(1, permissions = "printer.print, printer.cut ,scale.read"), NOW)
        assertEquals(listOf("printer", "scale"), t.permissionRows.map { it.interfaceId })
        assertEquals(listOf("printer.print", "printer.cut"), t.permissionRows[0].permissions)
    }

    @Test fun `client type and identity follow the binding`() {
        val web = TokenMapper.map(tokenEntity(1, type = "web", pkg = null, origin = "https://pos.example"), NOW)
        assertEquals(ClientTypeUi.Web, web.type)
        assertEquals("https://pos.example", web.identity)
        assertTrue(web.identityIsOrigin)
        val service = TokenMapper.map(tokenEntity(2, type = "unrestricted", pkg = null), NOW)
        assertEquals(ClientTypeUi.Service, service.type)
        assertNull(service.identity)
    }

    @Test fun `expiry is relative, in the biggest sensible unit`() {
        assertEquals(ExpiryUi.Never, TokenMapper.expiry(null, NOW))
        assertEquals(ExpiryUi.In(1, ExpiryUnit.Minutes), TokenMapper.expiry(NOW + 5_000, NOW))
        assertEquals(ExpiryUi.In(45, ExpiryUnit.Minutes), TokenMapper.expiry(NOW + 45 * 60_000, NOW))
        assertEquals(ExpiryUi.In(21, ExpiryUnit.Hours), TokenMapper.expiry(NOW + 21 * HOUR_MS + 5 * 60_000, NOW))
        assertEquals(ExpiryUi.In(23, ExpiryUnit.Days), TokenMapper.expiry(NOW + 23 * DAY_MS + HOUR_MS, NOW))
    }

    @Test fun `expired tokens are left out and the rest is newest first`() {
        val list = TokenMapper.list(
            listOf(
                tokenEntity(1, grantedAt = NOW - 3000),
                tokenEntity(2, grantedAt = NOW - 1000),
                tokenEntity(3, expiresAt = NOW - 1, grantedAt = NOW),
            ),
            NOW,
        )
        assertEquals(listOf(2L, 1L), list.map { it.id })
    }

    @Test fun `grantedBy parses the stored form`() {
        assertEquals(GrantedByUi.Person, TokenMapper.grantedBy("user"))
        assertEquals(GrantedByUi.ServiceKey("dev-42"), TokenMapper.grantedBy("developer_key:dev-42"))
        assertEquals(GrantedByUi.ServiceKey(null), TokenMapper.grantedBy("developer_key"))
        assertEquals(GrantedByUi.DeviceKey(null), TokenMapper.grantedBy("device_key"))
        assertEquals(GrantedByUi.Other("who"), TokenMapper.grantedBy("who"))
    }

    @Test fun `token preview shows only the ends`() {
        assertEquals("01234…cdef1", TokenMapper.preview("0123456789abcdef1"))
        assertEquals("…", TokenMapper.preview("short"))
    }

    @Test fun `selection moves to the token that takes the place of a revoked one`() {
        val before = (1L..4L).map { TokenMapper.map(tokenEntity(it), NOW) }
        val after = before.filter { it.id != 2L }
        assertEquals(3L, TokenMapper.nextSelection(before, after, 2))
        assertEquals(3L, TokenMapper.nextSelection(before, before.filter { it.id != 4L }, 4))
        assertNull(TokenMapper.nextSelection(before.take(1), emptyList(), 1))
    }

    // ------------------------------------------------------------------ requests

    @Test fun `filters group decisions the way the chips say`() {
        fun m(f: RequestFilter) = AccessDecision.entries.filter { RequestMapper.matches(f, it) }.toSet()
        assertEquals(AccessDecision.entries.toSet(), m(RequestFilter.All))
        assertEquals(setOf(AccessDecision.AllowedAlways, AccessDecision.AllowedToday), m(RequestFilter.Allowed))
        assertEquals(setOf(AccessDecision.Denied), m(RequestFilter.Denied))
        assertEquals(setOf(AccessDecision.TimedOut, AccessDecision.Cancelled), m(RequestFilter.TimedOut))
        assertEquals(setOf(AccessDecision.NotShown), m(RequestFilter.NotShown))
    }

    @Test fun `requests are grouped by day, newest first, with today and yesterday named`() {
        val now = 1_795_000_000_000L // 2026-11-18T11:06:40Z
        val dayStart = RequestMapper.dayStart(now, utc)
        val items = RequestMapper.list(
            listOf(
                requestEntity(1, at = now - 1000),
                requestEntity(2, at = dayStart + 60_000),
                requestEntity(3, at = dayStart - 60_000),
                requestEntity(4, at = dayStart - 5 * DAY_MS, decision = AccessDecision.NotShown),
            ),
        )
        val groups = RequestMapper.groups(items, RequestFilter.All, now, utc)
        assertEquals(listOf(DayLabel.Today, DayLabel.Yesterday), groups.take(2).map { it.day })
        assertEquals(listOf(1L, 2L), groups[0].items.map { it.id })
        assertTrue(groups[2].day is DayLabel.Date)
        assertEquals(3, groups.size)

        val filtered = RequestMapper.groups(items, RequestFilter.NotShown, now, utc)
        assertEquals(listOf(4L), filtered.single().items.map { it.id })
    }

    @Test fun `counts follow the filter and unknown stored values degrade`() {
        val state = RequestsUiState(true, RequestMapper.list(listOf(
            requestEntity(1, decision = AccessDecision.AllowedToday), requestEntity(2), requestEntity(3, decision = AccessDecision.Cancelled),
            requestEntity(4).copy(decision = "SomethingNew", channel = "Smoke"),
        )))
        assertEquals(4, state.count(RequestFilter.All))
        assertEquals(1, state.count(RequestFilter.Allowed))
        assertEquals(1, state.count(RequestFilter.Denied))
        assertEquals(2, state.count(RequestFilter.TimedOut)) // cancelled + the unknown one
    }

    @Test fun `a request for everything has the Everything row`() {
        val r = RequestMapper.map(requestEntity(1, permissions = "*"))
        assertTrue(r.permissionRows.single().isEverything)
    }

    @Test fun `refs survive saving`() {
        assertEquals(AccessRef.Token(12), AccessRef.decode(AccessRef.Token(12).encode()))
        assertEquals(AccessRef.Request(7), AccessRef.decode("r:7"))
        assertNull(AccessRef.decode("t:x"))
        assertNull(AccessRef.decode("zzz"))
    }
}
