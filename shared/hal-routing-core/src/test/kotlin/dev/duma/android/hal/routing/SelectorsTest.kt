package dev.duma.android.hal.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MethodSelectorTest {
    @Test fun `plain name`() = assertEquals(MethodSelector("printer.print", null), MethodSelector.parse("printer.print"))
    @Test fun `with provider`() = assertEquals(MethodSelector("printer.print", "usb"), MethodSelector.parse("printer.print@usb"))
    @Test fun `empty provider is null`() = assertEquals(MethodSelector("printer.print", null), MethodSelector.parse("printer.print@"))
    @Test fun `splits on first at`() = assertEquals(MethodSelector("a", "b@c"), MethodSelector.parse("a@b@c"))
    @Test fun `empty input`() = assertEquals(MethodSelector("", null), MethodSelector.parse(""))
}

class EventPatternsTest {
    @Test fun `exact match`() {
        assertTrue(EventPatterns.matchesPattern("scanner.barcode", "scanner.barcode"))
        assertFalse(EventPatterns.matchesPattern("scanner.barcode", "scanner.stop"))
    }
    @Test fun `wildcard prefix`() {
        assertTrue(EventPatterns.matchesPattern("rfid.*", "rfid.tag"))
        assertTrue(EventPatterns.matchesPattern("rfid.*", "rfid.batch"))
        assertFalse(EventPatterns.matchesPattern("rfid.*", "scanner.barcode"))
    }
    @Test fun `global wildcard`() {
        assertTrue(EventPatterns.matchesPattern("*", "rfid.tag"))
        assertTrue(EventPatterns.matchesPattern("*", "scanner.barcode"))
    }
    @Test fun `vendor prefix wildcard`() {
        assertTrue(EventPatterns.matchesPattern("sunmi.scanner.*", "sunmi.scanner.barcode"))
        assertFalse(EventPatterns.matchesPattern("sunmi.scanner.*", "zebra.scanner.barcode"))
    }
    @Test fun `pattern does not partial match`() {
        assertFalse(EventPatterns.matchesPattern("scan", "scanner.barcode"))
        assertFalse(EventPatterns.matchesPattern("scanner", "scanner.barcode"))
    }
    @Test fun `wildcard keeps the dot and does not match the bare prefix`() {
        assertFalse(EventPatterns.matchesPattern("rfid.*", "rfid"))
        assertFalse(EventPatterns.matchesPattern("rfid.*", "rfidx.tag"))
    }
    @Test fun `subscription without source matches any emitter`() {
        assertTrue(EventPatterns.matchesSubscription("scanner.barcode", "scanner.barcode", "any"))
        assertFalse(EventPatterns.matchesSubscription("scanner.barcode", "scanner.stop", "any"))
    }
    @Test fun `subscription with source patterns`() {
        assertTrue(EventPatterns.matchesSubscription("scanner.*@sunmi.*", "scanner.barcode", "sunmi.scanner"))
        assertFalse(EventPatterns.matchesSubscription("scanner.*@sunmi.*", "scanner.barcode", "zebra.scanner"))
        assertTrue(EventPatterns.matchesSubscription("demo.notice@demo.beta", "demo.notice", "demo.beta"))
        assertFalse(EventPatterns.matchesSubscription("demo.notice@demo.beta", "demo.notice", "demo.alpha"))
        assertTrue(EventPatterns.matchesSubscription("*@*", "x.y", "z"))
        assertTrue(EventPatterns.matchesSubscription("x.y@", "x.y", ""))
        assertFalse(EventPatterns.matchesSubscription("x.y@", "x.y", "z"))
    }
}

class LocalRouteTableTest {
    private val table = LocalRouteTable(
        exact = mapOf("printer.print" to "exact"),
        prefixes = mapOf("printer" to "p", "printer.label." to "label", "scanner." to "s"),
    )

    @Test fun `exact wins over prefix`() = assertEquals("exact", table.lookup("printer.print"))
    @Test fun `prefix matches whole segments`() {
        assertEquals("p", table.lookup("printer.status"))
        assertEquals("s", table.lookup("scanner.scan"))
    }
    @Test fun `prefix does not match partial segment`() = assertNull(table.lookup("printerx.print"))
    @Test fun `longest prefix wins`() {
        assertEquals("label", table.lookup("printer.label.print"))
        assertEquals("p", table.lookup("printer.labels.print"))
    }
    @Test fun `no match returns null`() {
        assertNull(table.lookup("rfid.read"))
        assertNull(LocalRouteTable(emptyMap(), emptyMap()).lookup("a.b"))
    }
    @Test fun `trailing dot prefix is normalized`() = assertEquals("s", LocalRouteTable(emptyMap(), mapOf("scanner." to "s")).lookup("scanner.x"))
}
