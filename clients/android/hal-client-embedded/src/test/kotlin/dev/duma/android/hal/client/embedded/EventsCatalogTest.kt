package dev.duma.android.hal.client.embedded

import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Bundle
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.InterfaceBinding
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EventsCatalogTest {

    private fun emitter(id: String) = FakePlugin(id, capabilities = listOf(id), methods = listOf("$id.go"), events = listOf("$id.evt"))

    private class Recorder : RemoteObserver {
        val events = mutableListOf<Pair<String, String>>()
        val availability = mutableListOf<Boolean>()
        val errors = mutableListOf<String>()
        override fun onEvent(eventName: String, jsonData: String) { events += eventName to jsonData }
        override fun onAvailabilityChanged(available: Boolean) { availability += available }
        override fun onError(deviceType: String, code: Int, message: String) { errors += "$deviceType:$code:$message" }
    }

    @Test
    fun `events carry their source to local collectors and interest activates only matching plugins`() = runTest {
        val a = emitter("e.a")
        val h = host(reg(a))
        val got = mutableListOf<HalEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.events.toList(got) }
        assertEquals(0, a.initCount, "collecting events initializes nothing")
        h.setEventInterest(setOf("e.a.*"))
        assertEquals(1, a.initCount)
        a.ctx.emitEvent("e.a.evt", """{"x":1}""")
        a.callback!!.onEvent("e.a.hw", "{}")
        assertEquals(listOf(HalEvent("e.a.evt", """{"x":1}""", "e.a"), HalEvent("e.a.hw", "{}", "e.a")), got)
    }

    @Test
    fun `local listeners use patterns, never hear their own events and die with their generation`() = runTest {
        val a = emitter("e.a")
        val b = emitter("e.b")
        val h = host(reg(a), reg(b))
        val la = h.acquire("e.a", LeaseOwner.LOCAL)
        val lb = h.acquire("e.b", LeaseOwner.LOCAL)
        val heardByA = mutableListOf<String>()
        val heardByB = mutableListOf<String>()
        a.ctx.onEvent("e.*") { n, _ -> heardByA += n }
        b.ctx.onEvent("*@e.a") { n, _ -> heardByB += n }
        b.ctx.onEvent("e.b.evt") { n, _ -> heardByB += "own:$n" }
        a.ctx.emitEvent("e.a.evt", "{}")
        b.ctx.emitEvent("e.b.evt", "{}")
        assertEquals(listOf("e.b.evt"), heardByA)
        assertEquals(listOf("e.a.evt"), heardByB)
        // New generation of b: its old listeners are gone.
        lb.release()
        h.acquire("e.b", LeaseOwner.LOCAL)
        a.ctx.emitEvent("e.a.evt", "{}")
        assertEquals(listOf("e.a.evt"), heardByB)
        la.release()
    }

    @Test
    fun `event feedback loops are cut`() = runTest {
        val a = emitter("e.a")
        val b = emitter("e.b")
        val h = host(reg(a), reg(b))
        h.acquire("e.a", LeaseOwner.LOCAL)
        h.acquire("e.b", LeaseOwner.LOCAL)
        var deliveries = 0
        a.ctx.onEvent("ping") { _, _ -> deliveries++; a.ctx.emitEvent("pong", "{}") }
        b.ctx.onEvent("pong") { _, _ -> deliveries++; b.ctx.emitEvent("ping", "{}") }
        b.ctx.emitEvent("ping", "{}")
        assertTrue(deliveries in 1..20, "bounded, was $deliveries")
    }

    @Test
    fun `events and errors reach remote observers and stop after unregister`() = runTest {
        val a = emitter("e.a")
        val h = host(reg(a, PluginExposure.SHARED))
        val rec = Recorder()
        val reg = h.addRemoteObserver("e.a", rec)
        val lease = h.acquire("e.a", LeaseOwner.REMOTE)
        a.ctx.emitEvent("e.a.evt", "{}")
        a.callback!!.onEvent("e.a.hw", """{"k":1}""")
        a.callback!!.onError("printer", 3, "paper")
        assertEquals(listOf("e.a.evt" to "{}", "e.a.hw" to """{"k":1}"""), rec.events)
        assertEquals(listOf("printer:3:paper"), rec.errors)
        reg.close()
        a.ctx.emitEvent("e.a.evt", "{}")
        assertEquals(2, rec.events.size)
        lease.release()
    }

    @Test
    fun `availability updates the catalog and is forwarded`() = runTest {
        val a = emitter("e.a")
        val h = host(reg(a, PluginExposure.SHARED))
        val rec = Recorder()
        h.addRemoteObserver("e.a", rec)
        assertTrue(h.catalog.value.plugins.single().available)
        h.acquire("e.a", LeaseOwner.LOCAL)
        a.ctx.setPluginAvailable(false)
        assertFalse(h.catalog.value.plugins.single().available)
        assertEquals(listOf(false), rec.availability)
        a.ctx.setPluginAvailable(false) // no change, no echo
        a.ctx.setPluginAvailable(true)
        assertTrue(h.catalog.value.plugins.single().available)
        assertEquals(listOf(false, true), rec.availability)
        assertEquals(listOf("e.a"), a.ctx.getAvailableCapabilities())
        a.ctx.setPluginAvailable(false)
        assertTrue(a.ctx.getAvailableCapabilities().isEmpty())
        assertFalse(a.ctx.hasCapability("e.a"))
        // Late observer is told the current state right away.
        val late = Recorder()
        h.addRemoteObserver("e.a", late)
        assertEquals(listOf(false), late.availability)
    }

    @Test
    fun `catalog describes plugins, bindings, contracts, build info and exposure`() {
        val definer = FakePlugin("interface.light", defines = listOf(demoContract))
        val prov = FakePlugin("l.a", interfaces = listOf(InterfaceBinding("light", 7, listOf("flash"))), ver = 4)
        val own = FakePlugin("v.x", capabilities = listOf("v.x"), methods = listOf("v.x.a", "v.x.b"), events = listOf("v.x.e"))
        val off = FakePlugin("v.off", methods = listOf("v.off.a"), supported = false)
        val h = host(reg(definer), reg(prov, PluginExposure.SHARED), reg(own), reg(off), sourceIds = mapOf("l.a" to "pkg/.Slot3", "v.x" to "pkg/.Slot4"))
        val cat = h.catalog.value
        assertEquals(listOf("interface.light", "l.a", "v.x", "v.off"), cat.plugins.map { it.pluginId })
        val l = cat.plugins.first { it.pluginId == "l.a" }
        assertTrue(l.shared); assertEquals("pkg/.Slot3", l.sourceId); assertEquals(4, l.version)
        assertEquals(listOf("light"), l.interfaces.map { it.interfaceId }); assertEquals(7, l.interfaces.single().priority)
        assertEquals(listOf("flash"), l.interfaces.single().features)
        val x = cat.plugins.first { it.pluginId == "v.x" }
        assertFalse(x.shared); assertNull(x.sourceId, "PRIVATE plugins have no provider component")
        assertEquals(listOf("v.x.a", "v.x.b"), x.methods); assertEquals(listOf("v.x.e"), x.events)
        assertTrue(x.descriptorJson.contains("\"pluginId\":\"v.x\""))
        assertEquals(listOf("light"), cat.plugins.first { it.pluginId == "interface.light" }.definedInterfaces)
        assertTrue(cat.interfaceContracts.getValue("light").contains("light.flash"))
        assertFalse(cat.plugins.first { it.pluginId == "v.off" }.available)
    }

    @Test
    fun `own provider plugin id stored as an Integer by aapt2 still resolves`() {
        val pm = shadowOf(app().packageManager)
        val component = ComponentName(app().packageName, "${app().packageName}.NumericSlot")
        val info = ServiceInfo().apply {
            packageName = component.packageName
            name = component.className
            applicationInfo = app().applicationInfo
            metaData = Bundle().apply { putInt("plugin.id", 12345) }
        }
        pm.addOrUpdateService(info)
        pm.addIntentFilterForService(component, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        assertEquals(component.flattenToShortString(), OwnProviderComponents.resolve(app())["12345"])
    }

    @Test
    fun `sourceId comes from the app's own HARDWARE_PLUGIN service with matching plugin id`() {
        val pm = shadowOf(app().packageManager)
        val component = ComponentName(app().packageName, "${app().packageName}.Slot0")
        val info = ServiceInfo().apply {
            packageName = component.packageName
            name = component.className
            applicationInfo = app().applicationInfo
            metaData = Bundle().apply { putString("plugin.id", "e.a") }
        }
        pm.addOrUpdateService(info)
        pm.addIntentFilterForService(component, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        val resolved = OwnProviderComponents.resolve(app())
        assertEquals(mapOf("e.a" to component.flattenToShortString()), resolved)

        val h = EmbeddedPluginHost(app(), listOf(reg(emitter("e.a"), PluginExposure.SHARED), reg(emitter("e.b"), PluginExposure.SHARED)), AndroidMainThread)
        val byId = h.catalog.value.plugins.associateBy { it.pluginId }
        assertEquals(component.flattenToShortString(), byId.getValue("e.a").sourceId)
        assertNull(byId.getValue("e.b").sourceId, "no manifest service for e.b")
        assertEquals(setOf("e.a", "e.b"), h.sharedPluginIds)
    }
}
