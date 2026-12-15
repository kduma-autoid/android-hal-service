package dev.duma.android.hal.client.provider

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HalProviderDiagnosticsTest {
    private fun slot(i: Int, id: String?) = DeclaredSlotService("pkg/.HalPluginSlot$i", id)

    @Test
    fun `consistent setup is healthy`() {
        val report = HalProviderDiagnostics.evaluate(mapOf("a" to true, "b" to false), listOf(slot(0, "a")))
        assertTrue(report.isHealthy)
        assertTrue(report.problems.isEmpty())
    }

    @Test
    fun `host missing`() {
        val report = HalProviderDiagnostics.evaluate(null, listOf(slot(0, "a")))
        assertFalse(report.isHealthy)
        assertFalse(report.hostInstalled)
    }

    @Test
    fun `reports every kind of mismatch`() {
        val report = HalProviderDiagnostics.evaluate(
            mapOf("shared.nodecl" to true, "shared.ok" to true, "priv" to false),
            listOf(slot(0, "shared.ok"), slot(1, "ghost"), slot(2, "priv"), slot(3, "shared.ok"), slot(4, null)),
        )
        assertEquals(listOf("shared.nodecl"), report.sharedWithoutSlot)
        assertEquals(listOf("ghost"), report.slotsForUnknownPlugin.map { it.pluginId })
        assertEquals(listOf("priv"), report.slotsForPrivatePlugin.map { it.pluginId })
        assertEquals(mapOf("shared.ok" to listOf("pkg/.HalPluginSlot0", "pkg/.HalPluginSlot3")), report.duplicateSlots)
        assertEquals(listOf("pkg/.HalPluginSlot4"), report.slotsWithoutPluginId)
        assertFalse(report.isHealthy)
        assertEquals(5, report.problems.size)
    }

    @Test
    fun `an unreadable manifest is its own problem and does not blame every plugin`() {
        val report = HalProviderDiagnostics.evaluate(mapOf("a" to true, "b" to true), null)
        assertTrue(report.manifestUnreadable)
        assertFalse(report.isHealthy)
        assertTrue(report.sharedWithoutSlot.isEmpty())
        assertEquals(1, report.problems.size)
    }
}
