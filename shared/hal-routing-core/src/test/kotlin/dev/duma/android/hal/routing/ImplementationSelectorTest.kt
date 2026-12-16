package dev.duma.android.hal.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ImplementationSelectorTest {
    private fun cand(
        sourceId: String, source: PluginSource, build: Long?, pluginVersion: Int = 1,
        state: CandidateState = CandidateState.STANDBY, supported: Boolean = true,
        compatible: Boolean = true, connectable: Boolean = true,
    ) = PluginCandidate("p", sourceId, source, null, null, pluginVersion, build, null, supported, state, compatible, connectable)

    private fun hal(b: Long?) = cand("builtin:p", PluginSource.BUILT_IN, b)
    private fun bundle(b: Long?) = cand("b/.B", PluginSource.EXTERNAL, b)
    private fun pos(b: Long?) = cand("pos/.P", PluginSource.APP_EMBEDDED, b)
    private fun wh(b: Long?) = cand("wh/.W", PluginSource.APP_EMBEDDED, b)

    private fun permutations(l: List<PluginCandidate>): List<List<PluginCandidate>> =
        if (l.size <= 1) listOf(l) else l.flatMap { x -> permutations(l - x).map { listOf(x) + it } }

    private fun row(h: Long?, b: Long?, p: Long?, w: Long?, preferred: String? = null): ImplementationSelection {
        val list = listOfNotNull(h?.let { hal(it) }, b?.let { bundle(it) }, p?.let { pos(it) }, w?.let { wh(it) })
        val results = permutations(list).map { ImplementationSelector.select(it, preferred) }
        assertTrue(results.all { it == results.first() }, "order dependent result")
        return results.first()
    }

    @Test fun `plan table row 1`() = assertEquals("builtin:p", row(20, 19, 18, 17).winner?.sourceId)
    @Test fun `plan table row 2`() = assertEquals("b/.B", row(20, 21, 18, 17).winner?.sourceId)
    @Test fun `plan table row 3`() = assertEquals("pos/.P", row(20, 21, 22, 17).winner?.sourceId)
    @Test fun `plan table row 4 tie goes to built-in`() {
        val s = row(20, 20, 20, 20)
        assertEquals("builtin:p", s.winner?.sourceId)
        assertEquals(SelectionReason.SOURCE_PRIORITY, s.reason)
    }
    @Test fun `plan table row 5`() = assertEquals("b/.B", row(null, 20, 20, 20).winner?.sourceId)
    @Test fun `plan table row 6 sourceId order`() {
        val s = row(null, null, 20, 20)
        assertEquals("pos/.P", s.winner?.sourceId)
        assertEquals(SelectionReason.SOURCE_ID_ORDER, s.reason)
    }
    @Test fun `plan table row 7 preferred bundle`() {
        val s = row(20, 19, 22, 17, preferred = "b/.B")
        assertEquals("b/.B", s.winner?.sourceId)
        assertEquals(SelectionReason.PREFERRED, s.reason)
        assertFalse(s.preferredUnavailable)
        assertEquals(listOf("b/.B", "pos/.P", "builtin:p", "wh/.W"), s.ranking.map { it.sourceId })
    }

    @Test fun `preferred falls back when ineligible and returns when eligible`() {
        val off = bundle(99).copy(state = CandidateState.FAILED)
        val s = ImplementationSelector.select(listOf(hal(20), off), "b/.B")
        assertEquals("builtin:p", s.winner?.sourceId)
        assertTrue(s.preferredUnavailable)
        val back = ImplementationSelector.select(listOf(hal(20), off.copy(state = CandidateState.ACTIVE)), "b/.B")
        assertEquals("b/.B", back.winner?.sourceId)
        assertFalse(back.preferredUnavailable)
    }

    @Test fun `preferred missing entirely is unavailable`() {
        val s = ImplementationSelector.select(listOf(hal(20)), "nope")
        assertTrue(s.preferredUnavailable)
        assertEquals(SelectionReason.ONLY_CANDIDATE, s.reason)
    }

    @Test fun `ineligible states and flags are excluded`() {
        for (st in listOf(CandidateState.DISCOVERED, CandidateState.INSPECTING, CandidateState.UNSUPPORTED,
            CandidateState.FAILED, CandidateState.REMOVED)) {
            assertFalse(ImplementationSelector.isEligible(hal(1).copy(state = st)), st.name)
        }
        for (st in listOf(CandidateState.STANDBY, CandidateState.ACTIVATING, CandidateState.ACTIVE)) {
            assertTrue(ImplementationSelector.isEligible(hal(1).copy(state = st)), st.name)
        }
        assertFalse(ImplementationSelector.isEligible(hal(1).copy(supported = false)))
        assertFalse(ImplementationSelector.isEligible(hal(1).copy(contractCompatible = false)))
        assertFalse(ImplementationSelector.isEligible(hal(1).copy(connectable = false)))
        val s = ImplementationSelector.select(listOf(hal(50).copy(supported = false), bundle(1)), null)
        assertEquals("b/.B", s.winner?.sourceId)
        assertEquals(listOf("b/.B"), s.ranking.map { it.sourceId })
    }

    @Test fun `nothing eligible`() {
        val s = ImplementationSelector.select(listOf(hal(1).copy(state = CandidateState.FAILED)), null)
        assertNull(s.winner)
        assertTrue(s.ranking.isEmpty())
        assertEquals(SelectionReason.NONE, s.reason)
        assertFalse(s.preferredUnavailable)
        assertEquals(SelectionReason.NONE, ImplementationSelector.select(emptyList(), null).reason)
    }

    @Test fun `metadata beats legacy even with higher plugin version`() {
        val legacy = hal(null).copy(pluginVersion = 99)
        val meta = pos(1)
        val s = ImplementationSelector.select(listOf(legacy, meta), null)
        assertEquals(meta, s.winner)
        assertEquals(SelectionReason.HAS_BUILD_METADATA, s.reason)
    }

    @Test fun `legacy compares by plugin version`() {
        val a = hal(null).copy(pluginVersion = 2)
        val b = bundle(null).copy(pluginVersion = 5)
        val s = ImplementationSelector.select(listOf(a, b), null)
        assertEquals(b, s.winner)
        assertEquals(SelectionReason.NEWEST_LEGACY_VERSION, s.reason)
    }

    @Test fun `reasons`() {
        assertEquals(SelectionReason.ONLY_CANDIDATE, ImplementationSelector.select(listOf(hal(1)), null).reason)
        assertEquals(SelectionReason.NEWEST_BUILD, row(1, 2, null, null).reason)
        assertEquals(SelectionReason.SOURCE_PRIORITY, row(5, 5, null, null).reason)
        assertEquals(SelectionReason.SOURCE_ID_ORDER, row(null, null, 5, 5).reason)
    }

    @Test fun `comparator without preference ignores unknown preferred`() {
        val l = listOf(wh(1), pos(1)).sortedWith(ImplementationSelector.comparator(null))
        assertEquals(listOf("pos/.P", "wh/.W"), l.map { it.sourceId })
    }

    @Test fun `source wire names`() {
        assertEquals("built_in", PluginSource.BUILT_IN.wireName)
        assertEquals("external", PluginSource.EXTERNAL.wireName)
        assertEquals("app_embedded", PluginSource.APP_EMBEDDED.wireName)
        assertEquals(PluginSource.APP_EMBEDDED, PluginSource.fromWire("APP_Embedded"))
        assertNull(PluginSource.fromWire("bogus"))
        assertNull(PluginSource.fromWire(null))
        assertEquals("\"app_embedded\"", Json.encodeToString(PluginSource.APP_EMBEDDED))
    }

    @Test fun `models round trip through json`() {
        val slot = PluginSlot("p", listOf(hal(3), pos(null)), "builtin:p", null)
        assertEquals(slot, Json.decodeFromString<PluginSlot>(Json.encodeToString(slot)))
    }
}
