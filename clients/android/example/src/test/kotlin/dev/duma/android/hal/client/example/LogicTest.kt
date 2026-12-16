package dev.duma.android.hal.client.example

import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.SubscriptionState
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LogicTest {
    @Test
    fun commandSpecSplitsMethodAndProvider() {
        val plain = CommandSpec.parse(" demo.ping ")
        assertEquals("demo.ping", plain.method)
        assertNull(plain.provider)
        assertEquals("demo.ping", plain.raw)

        val pinned = CommandSpec.parse("demo.echo@demo.beta")
        assertEquals("demo.echo", pinned.method)
        assertEquals("demo.beta", pinned.provider)
        assertEquals("demo.echo@demo.beta", pinned.raw)
        assertEquals("demo.echo@demo.beta", CommandSpec.pinned("demo.echo", "demo.beta"))
    }

    @Test
    fun commandSpecRejectsBlankMethodAndEmptyProvider() {
        assertThrows<IllegalArgumentException> { CommandSpec.parse("") }
        assertThrows<IllegalArgumentException> { CommandSpec.parse("   ") }
        assertThrows<IllegalArgumentException> { CommandSpec.parse("@demo.beta") }
        assertThrows<IllegalArgumentException> { CommandSpec.parse("demo.echo@") }
    }

    @Test
    fun paramsAreBlankOrValidJson() {
        assertNull(CommandSpec.parseParams("  "))
        assertEquals("""{"a":1}""", CommandSpec.parseParams(""" {"a":1} """))
        assertThrows<IllegalArgumentException> { CommandSpec.parseParams("{oops") }
    }

    @Test
    fun modesMapToTheSdkModes() {
        assertEquals(HalMode.REMOTE_ONLY, DemoMode.REMOTE.halMode)
        assertEquals(HalMode.LOCAL_ONLY, DemoMode.STANDALONE.halMode)
        assertEquals(HalMode.AUTO, DemoMode.HYBRID.halMode)
    }

    private val merged = """
        {"mode":"online","plugins":[
          {"pluginId":"demo.alpha","name":"Alpha","version":1,"local":true,"available":true,"providesInterfaces":["demo"],
           "implementation":{"source":"app_embedded","sourceId":"pos/.Slot0","packageName":"pos","buildVersionCode":20,"buildVersionName":"0.0.17"}},
          {"pluginId":"demo.beta","version":1}],
         "interfaces":[{"interfaceId":"demo","providers":[
           {"pluginId":"demo.alpha","source":"app_embedded","isDefault":true,"enabled":true,"available":true,"features":["uppercase"]},
           {"pluginId":"demo.beta","source":"external","isDefault":false,"enabled":false}]}],
         "conflicts":[{"interfaceId":"x","reason":"contract_version_mismatch","message":"x differs"}]}
    """.trimIndent()

    @Test
    fun catalogParserReadsImplementationProvidersAndConflicts() {
        val c = CatalogParser.parse(merged)!!
        assertEquals(true, c.online)
        val alpha = c.plugin("demo.alpha")!!
        assertEquals("pos/.Slot0", alpha.implementation!!.sourceId)
        assertEquals(20L, alpha.implementation!!.buildVersionCode)
        assertTrue(alpha.local)
        assertEquals("demo.beta", c.plugin("demo.beta")!!.name)
        assertNull(c.plugin("demo.beta")!!.implementation)
        assertEquals("demo.alpha", c.interfaces.single().defaultProvider)
        assertEquals(false, c.providersOf("demo").last().enabled)
        assertEquals("contract_version_mismatch", c.conflicts.single().reason)
    }

    @Test
    fun catalogParserToleratesGarbage() {
        assertNull(CatalogParser.parse(null))
        assertNull(CatalogParser.parse("not json"))
        assertNull(CatalogParser.parse("[1,2]"))
        val empty = CatalogParser.parse("{}")!!
        assertNull(empty.online)
        assertTrue(empty.plugins.isEmpty())
    }

    @Test
    fun catalogDiffDescribesImplementationDefaultProviderAndProviderSetChanges() {
        val old = CatalogParser.parse(merged)!!
        val new = CatalogParser.parse(
            merged.replace("pos/.Slot0", "next/.Slot0").replace("\"buildVersionCode\":20", "\"buildVersionCode\":1020")
                .replace("\"isDefault\":true", "\"isDefault\":false").replace("\"isDefault\":false,\"enabled\":false", "\"isDefault\":true,\"enabled\":true"),
        )!!
        val lines = CatalogDiff.describe(old, new)
        assertTrue(lines.any { it.startsWith("Active implementation of demo.alpha") && "next/.Slot0" in it && "1020" in it }, lines.toString())
        assertTrue(lines.any { it == "Default provider of demo: demo.alpha -> demo.beta" }, lines.toString())

        val gone = CatalogParser.parse("""{"plugins":[],"interfaces":[]}""")!!
        val removal = CatalogDiff.describe(old, gone)
        assertTrue("Plugin disappeared: demo.alpha" in removal)
        assertTrue("Interface disappeared: demo" in removal)
        assertEquals(emptyList(), CatalogDiff.describe(old, old))
    }

    @Test
    fun subscriptionChangesNameNewChangedAndEndedPatterns() {
        val pending = SubscriptionState(SubscriptionState.Status.PENDING_REMOTE, remoteLeg = SubscriptionState.RemoteLeg.PENDING)
        val active = SubscriptionState(SubscriptionState.Status.ACTIVE, remoteLeg = SubscriptionState.RemoteLeg.ACTIVE)
        assertEquals(listOf("Events 'demo.*': new -> PENDING_REMOTE (remote PENDING)"), DemoController.subscriptionChanges(emptyMap(), mapOf("demo.*" to pending)))
        assertEquals(
            listOf("Events 'demo.*': PENDING_REMOTE (remote PENDING) -> ACTIVE (remote ACTIVE)"),
            DemoController.subscriptionChanges(mapOf("demo.*" to pending), mapOf("demo.*" to active)),
        )
        assertEquals(listOf("Events 'demo.*': ended"), DemoController.subscriptionChanges(mapOf("demo.*" to active), emptyMap()))
        assertEquals(emptyList(), DemoController.subscriptionChanges(mapOf("a" to active), mapOf("a" to active)))
    }
}
