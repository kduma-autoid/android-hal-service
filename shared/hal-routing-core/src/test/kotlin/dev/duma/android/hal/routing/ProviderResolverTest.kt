package dev.duma.android.hal.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProviderResolverTest {
    private fun p(
        id: String, priority: Int = 0, version: Int = 1, standard: Boolean = true, ext: Boolean = false,
        features: List<String> = emptyList(), available: Boolean = true, enabled: Boolean = true, authorized: Boolean = true,
    ) = ProviderCandidate(id, priority, features, version, standard, ext, available, enabled, authorized)

    private fun ids(l: List<ProviderCandidate>) = l.map { it.pluginId }

    /** Today's PluginRegistry.providerComparator, re-encoded over (pluginId, priority, isExternal, version). */
    private data class Legacy(val id: String, val priority: Int, val external: Boolean, val version: Int)

    private fun legacyOrder(l: List<Legacy>, order: List<String>): List<String> {
        fun rank(id: String) = order.indexOf(id).let { if (it >= 0) it else Int.MAX_VALUE }
        return l.sortedWith(
            compareBy<Legacy> { rank(it.id) }.thenByDescending { it.priority }
                .thenByDescending { it.external }.thenByDescending { it.version }.thenBy { it.id },
        ).map { it.id }
    }

    @Test fun `reproduces legacy ordering when all providers are standard`() {
        val cases = listOf(
            listOf(Legacy("a", 10, false, 1), Legacy("b", 20, false, 1)),
            listOf(Legacy("a", 10, false, 1), Legacy("b", 10, true, 1)),
            listOf(Legacy("a", 10, false, 3), Legacy("b", 10, false, 2), Legacy("c", 10, false, 2)),
            listOf(Legacy("a", 5, true, 1), Legacy("b", 5, true, 9), Legacy("c", 50, false, 0)),
            listOf(Legacy("x", 1, false, 1), Legacy("y", 100, false, 1), Legacy("z", 50, true, 7)),
        )
        val orders = listOf(emptyList(), listOf("b"), listOf("c", "a"), listOf("z", "y", "x", "b", "a"))
        for (c in cases) for (o in orders) {
            val cands = c.map { p(it.id, it.priority, it.version, standard = true, ext = it.external) }
            assertEquals(legacyOrder(c, o), ids(ProviderResolver.order(cands.reversed(), o)), "case=$c order=$o")
            assertEquals(legacyOrder(c, o), ids(ProviderResolver.order(cands, o)))
        }
    }

    @Test fun `plan section 6 example`() {
        val usb = p("usb", priority = 50, standard = true)
        val sunmi = p("sunmi", priority = 100, standard = false)
        assertEquals(listOf("usb", "sunmi"), ids(ProviderResolver.order(listOf(sunmi, usb), emptyList())))
        assertEquals(listOf("sunmi", "usb"), ids(ProviderResolver.order(listOf(usb, sunmi), listOf("sunmi", "usb"))))
        val r = ProviderResolver.resolve(listOf(sunmi, usb), emptyList(), null, null)
        assertEquals("usb", assertIs<ProviderResolution.Resolved>(r).provider.pluginId)
    }

    @Test fun `unusable providers are dropped from order but kept by comparator`() {
        val all = listOf(p("a", available = false), p("b", enabled = false), p("c", authorized = false), p("d"))
        assertEquals(listOf("d"), ids(ProviderResolver.order(all, emptyList())))
        assertEquals(listOf("a", "b", "c", "d"), ids(all.sortedWith(ProviderResolver.comparator(emptyList()))))
    }

    @Test fun `tie broken by plugin id`() {
        assertEquals(listOf("a", "b"), ids(ProviderResolver.order(listOf(p("b"), p("a")), emptyList())))
    }

    @Test fun `feature gating picks first provider with the feature else first usable`() {
        val a = p("a", priority = 10)
        val b = p("b", priority = 5, features = listOf("color"))
        val r = assertIs<ProviderResolution.Resolved>(ProviderResolver.resolve(listOf(a, b), emptyList(), null, "color"))
        assertEquals("b", r.provider.pluginId)
        assertEquals(listOf("a", "b"), ids(r.ordered))
        val none = assertIs<ProviderResolution.Resolved>(ProviderResolver.resolve(listOf(a, b), emptyList(), null, "duplex"))
        assertEquals("a", none.provider.pluginId)
        val unusable = p("c", priority = 99, features = listOf("color"), enabled = false)
        val skip = assertIs<ProviderResolution.Resolved>(ProviderResolver.resolve(listOf(unusable, a, b), emptyList(), null, "color"))
        assertEquals("b", skip.provider.pluginId)
    }

    @Test fun `explicit selector`() {
        val a = p("a", priority = 10)
        val b = p("b", priority = 5)
        val ok = assertIs<ProviderResolution.Resolved>(ProviderResolver.resolve(listOf(a, b), emptyList(), "b", null))
        assertEquals("b", ok.provider.pluginId)
        assertEquals(listOf("b"), ids(ok.ordered))
        val unknown = assertIs<ProviderResolution.Unavailable>(ProviderResolver.resolve(listOf(a), emptyList(), "zz", null))
        assertTrue("zz" in unknown.message)
        val off = assertIs<ProviderResolution.Unavailable>(ProviderResolver.resolve(listOf(a, b.copy(enabled = false)), emptyList(), "b", null))
        assertTrue("disabled" in off.message)
        assertTrue("not available" in assertIs<ProviderResolution.Unavailable>(
            ProviderResolver.resolve(listOf(b.copy(available = false)), emptyList(), "b", null)).message)
        assertTrue("not authorized" in assertIs<ProviderResolution.Unavailable>(
            ProviderResolver.resolve(listOf(b.copy(authorized = false)), emptyList(), "b", null)).message)
    }

    @Test fun `nothing usable`() {
        assertIs<ProviderResolution.Unavailable>(ProviderResolver.resolve(listOf(p("a", available = false)), emptyList(), null, null))
        assertIs<ProviderResolution.Unavailable>(ProviderResolver.resolve(emptyList(), emptyList(), null, null))
    }
}
