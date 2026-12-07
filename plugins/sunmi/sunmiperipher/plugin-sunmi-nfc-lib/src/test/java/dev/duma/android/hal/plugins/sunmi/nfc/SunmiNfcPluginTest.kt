package dev.duma.android.hal.plugins.sunmi.nfc

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sunmi.nfc.Nfc
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SunmiNfcPluginTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `descriptor declares one getter and one snapshot event`() {
        val plugin = plugin(FakeSdk(), FakeEnvironment()).first
        val descriptor = plugin.getDescriptor()

        assertEquals(1, descriptor.version)
        assertEquals(
            setOf("sunmi.nfc.getModules", "sunmi.nfc.switchModule", "sunmi.nfc.setWatermarkAlpha"),
            descriptor.groups.flatMap { it.methods }.map { it.name }.toSet()
        )
        assertEquals(
            setOf("sunmi.nfc.modulesChanged"),
            descriptor.groups.flatMap { it.events }.map { it.name }.toSet()
        )
    }

    @Test
    fun `module list publishes one deduplicated snapshot with location for the host only`() {
        val sdk = FakeSdk()
        val environment = FakeEnvironment()
        val (plugin, events) = plugin(sdk, environment)
        plugin.initialize(FakePluginContext(context))

        sdk.completeInitialization(true)
        sdk.emit(
            listOf(
                module("HOST", type = 0, selected = true),
                module("READER", type = 2, selected = false, watermarkAlpha = -1),
                module("SCREEN", type = 3, selected = false)
            )
        )

        val ready = readySnapshots(events)
        assertEquals(1, ready.size)
        val snapshot = ready.single()
        assertEquals("builtin", snapshot.getString("controller"))
        assertEquals(25, snapshot.getInt("watermarkAlpha"))
        val modules = snapshot.getJSONArray("modules")
        val host = modules.getJSONObject(0)
        assertEquals("host", host.getString("type"))
        assertTrue(host.getBoolean("selected"))
        assertTrue(host.getBoolean("hasWatermark"))
        assertEquals(1200, host.getJSONObject("location").getJSONObject("rect").getInt("x"))
        assertTrue(host.isNull("locationUnavailableReason"))
        val reader = modules.getJSONObject(1)
        assertEquals("accessory", reader.getString("type"))
        assertFalse(reader.getBoolean("hasWatermark"))
        assertTrue(reader.isNull("location"))
        assertEquals("notBuiltIn", reader.getString("locationUnavailableReason"))
        assertEquals("subScreen", modules.getJSONObject(2).getString("type"))

        environment.fireChanged()
        environment.fireChanged()
        assertEquals(1, readySnapshots(events).size)

        environment.settings = environment.settings.copy(controller = NfcController.EXTERNAL)
        environment.fireChanged()
        assertEquals(2, readySnapshots(events).size)
        assertEquals("external", readySnapshots(events).last().getString("controller"))
    }

    @Test
    fun `watermark change sends a new snapshot`() {
        val sdk = FakeSdk()
        val (plugin, events) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("HOST", 0, true, watermarkAlpha = 25)))
        sdk.emit(listOf(module("HOST", 0, true, watermarkAlpha = 60)))

        assertEquals(listOf(25, 60), readySnapshots(events).map { it.getInt("watermarkAlpha") })
    }

    @Test
    fun `no module with a watermark gives a null watermarkAlpha`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("READER", 2, true, watermarkAlpha = -1)))

        assertTrue(getModules(plugin).isNull("watermarkAlpha"))
    }

    @Test
    fun `getter reports initializing and commands are unavailable before the first list`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))

        assertEquals("initializing", getModules(plugin).getString("state"))
        assertIs<CommandResult.Failure>(plugin.execute("sunmi.nfc.switchModule", "{}"))
        assertIs<CommandResult.Failure>(plugin.execute("sunmi.nfc.setWatermarkAlpha", """{"alpha":50}"""))
        assertTrue(sdk.switchedSerials.isEmpty())
        assertTrue(sdk.watermarkAlphas.isEmpty())
    }

    @Test
    fun `switchModule without sn selects the host and rejects an unlisted sn`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("READER", 2, true), module("HOST", 0, false)))

        assertIs<CommandResult.Success>(plugin.execute("sunmi.nfc.switchModule", "{}"))
        assertIs<CommandResult.Success>(plugin.execute("sunmi.nfc.switchModule", """{"sn":"READER"}"""))
        assertIs<CommandResult.Failure>(plugin.execute("sunmi.nfc.switchModule", """{"sn":"OTHER"}"""))
        assertEquals(listOf("HOST", "READER"), sdk.switchedSerials)
    }

    @Test
    fun `switchModule without sn fails when the list has no host`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("READER", 2, true)))

        assertIs<CommandResult.Failure>(plugin.execute("sunmi.nfc.switchModule", "{}"))
        assertTrue(sdk.switchedSerials.isEmpty())
    }

    @Test
    fun `setWatermarkAlpha validates the range`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("HOST", 0, true)))

        assertIs<CommandResult.Failure>(plugin.execute("sunmi.nfc.setWatermarkAlpha", """{"alpha":101}"""))
        assertIs<CommandResult.Success>(plugin.execute("sunmi.nfc.setWatermarkAlpha", """{"alpha":40}"""))
        assertEquals(listOf(40), sdk.watermarkAlphas)
    }

    @Test
    fun `null initial list becomes ready with no modules`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(null)

        val result = plugin.execute("sunmi.nfc.getModules", "{}") as CommandResult.Success
        val json = JSONObject(result.body.orEmpty())
        assertEquals("ready", json.getString("state"))
        assertEquals(0, json.getJSONArray("modules").length())
    }

    @Test
    fun `failed sdk initialization becomes unavailable`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(false)

        val result = plugin.execute("sunmi.nfc.getModules", "{}") as CommandResult.Success
        assertEquals("unavailable", JSONObject(result.body.orEmpty()).getString("state"))
        assertEquals(0, sdk.registerCount)
    }

    @Test
    fun `dispose unregisters once and stops environment idempotently`() {
        val sdk = FakeSdk()
        val environment = FakeEnvironment()
        val (plugin, _) = plugin(sdk, environment)
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)

        plugin.dispose()
        plugin.dispose()

        assertEquals(1, sdk.unregisterCount)
        assertTrue(environment.stopCount >= 1)
        assertFalse(environment.started)
    }

    @Test
    fun `post-dispose getter cannot expose stale ready modules`() = runBlocking {
        val sdk = FakeSdk()
        val (plugin, _) = plugin(sdk, FakeEnvironment())
        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(true)
        sdk.emit(listOf(module("HOST", 0, true)))

        plugin.dispose()

        val result = plugin.execute("sunmi.nfc.getModules", "{}") as CommandResult.Success
        val snapshot = JSONObject(result.body.orEmpty())
        assertEquals("unavailable", snapshot.getString("state"))
        assertEquals(0, snapshot.getJSONArray("modules").length())
    }

    @Test
    fun `late initialization callback cannot register after disposal`() {
        val sdk = FakeSdk()
        val environment = FakeEnvironment()
        val (plugin, _) = plugin(sdk, environment)
        plugin.initialize(FakePluginContext(context))

        plugin.dispose()
        sdk.completeInitialization(true)

        assertEquals(0, sdk.registerCount)
        assertEquals(0, sdk.unregisterCount)
        assertFalse(environment.started)
    }

    @Test
    fun `reinitialization ignores queued callbacks from the old registered listener`() = runBlocking {
        val sdk = FakeSdk()
        val serialDispatcher = QueuedSerialDispatcher()
        val (plugin, _) = plugin(sdk, FakeEnvironment(), serialDispatcher = serialDispatcher)

        plugin.initialize(FakePluginContext(context))
        sdk.completeInitialization(index = 0, success = true)
        serialDispatcher.runAll()
        assertEquals(1, sdk.registerCount)

        sdk.emitToRegisteredListener(0, listOf(module("OLD", type = 1, selected = true)))
        plugin.initialize(FakePluginContext(context))
        assertEquals(1, sdk.unregisterCount)
        serialDispatcher.runAll()

        sdk.completeInitialization(index = 1, success = true)
        serialDispatcher.runAll()
        sdk.emitToRegisteredListener(1, listOf(module("NEW", type = 2, selected = true)))
        serialDispatcher.runAll()

        val result = plugin.execute("sunmi.nfc.getModules", "{}") as CommandResult.Success
        val modules = JSONObject(result.body.orEmpty()).getJSONArray("modules")
        assertEquals(1, modules.length())
        assertEquals("NEW", modules.getJSONObject(0).getString("sn"))
        assertEquals(2, sdk.registerCount)
        assertEquals(1, sdk.unregisterCount)
        plugin.dispose()
    }

    private suspend fun getModules(plugin: SunmiNfcPlugin): JSONObject {
        val result = plugin.execute("sunmi.nfc.getModules", "{}") as CommandResult.Success
        return JSONObject(result.body.orEmpty())
    }

    private fun readySnapshots(events: RecordingEvents): List<JSONObject> = events.events
        .filter { it.first == "sunmi.nfc.modulesChanged" }
        .map { JSONObject(it.second) }
        .filter { it.getString("state") == "ready" }

    private fun plugin(
        sdk: FakeSdk,
        environment: FakeEnvironment,
        serialDispatcher: SerialDispatcher = SerialDispatcher { it() }
    ): Pair<SunmiNfcPlugin, RecordingEvents> {
        val events = RecordingEvents()
        val plugin = SunmiNfcPlugin(
            context = context,
            sdk = sdk,
            environment = environment,
            serialDispatcher = serialDispatcher
        )
        plugin.setEventCallback(events)
        return plugin to events
    }

    private fun module(sn: String, type: Int, selected: Boolean, watermarkAlpha: Int = 25): Nfc = Nfc().also {
        it.sn = sn
        it.type = type
        it.isSelect = selected
        it.waterMarkAlpha = watermarkAlpha
    }

    private class FakeSdk : NfcSdk {
        private val initCallbacks = mutableListOf<(Boolean) -> Unit>()
        private val registeredListeners = mutableListOf<(List<Nfc>?) -> Unit>()
        var registerCount = 0
        var unregisterCount = 0
        val switchedSerials = mutableListOf<String>()
        val watermarkAlphas = mutableListOf<Int>()

        override fun init(context: Context, callback: (Boolean) -> Unit) {
            initCallbacks += callback
        }

        override fun registerListener(onChanged: (List<Nfc>?) -> Unit): NfcListenerRegistration {
            registerCount++
            registeredListeners += onChanged
            var registered = true
            return NfcListenerRegistration {
                if (registered) {
                    registered = false
                    unregisterCount++
                }
            }
        }

        override fun switchNfc(sn: String) {
            switchedSerials += sn
        }

        override fun setWatermarkAlpha(alpha: Int) {
            watermarkAlphas += alpha
        }

        fun completeInitialization(success: Boolean, index: Int = initCallbacks.lastIndex) {
            assertNotNull(initCallbacks.getOrNull(index)).invoke(success)
        }

        fun emit(modules: List<Nfc>?) {
            registeredListeners.lastOrNull()?.invoke(modules)
        }

        fun emitToRegisteredListener(index: Int, modules: List<Nfc>?) {
            assertNotNull(registeredListeners.getOrNull(index)).invoke(modules)
        }
    }

    private class QueuedSerialDispatcher : SerialDispatcher {
        private val blocks = ArrayDeque<() -> Unit>()

        override fun post(block: () -> Unit) {
            blocks.addLast(block)
        }

        fun runAll() {
            while (blocks.isNotEmpty()) blocks.removeFirst().invoke()
        }
    }

    private class FakeEnvironment : NfcAntennaEnvironment {
        var settings = SettingsSnapshot(
            readable = true,
            locationJson = """[{"posX":"1200","posY":"470","width":"200","height":"200"}]""",
            controller = NfcController.BUILTIN
        )
        var display: DisplaySnapshot = DisplaySnapshot.Available(
            DisplayMetricsSnapshot(0, 1920, 1080, 1920, 1080, 0)
        )
        var started = false
        var stopCount = 0
        private var changed: (() -> Unit)? = null

        override fun readSettings() = settings
        override fun readDisplay() = display

        override fun start(onChanged: () -> Unit) {
            started = true
            changed = onChanged
        }

        override fun stop() {
            stopCount++
            started = false
            changed = null
        }

        fun fireChanged() {
            changed?.invoke()
        }
    }

    private class RecordingEvents : HalPluginEventCallback {
        val events = mutableListOf<Pair<String, String>>()
        override fun onEvent(eventName: String, jsonData: String) {
            events += eventName to jsonData
        }
        override fun onError(deviceType: String, code: Int, message: String) = Unit
    }

    private class FakePluginContext(override val applicationContext: Context) : PluginContext {
        override suspend fun execute(method: String, params: String): CommandResult =
            CommandResult.unsupportedMethod(method)
        override fun getAvailableCapabilities(): List<String> = emptyList()
        override fun hasCapability(capability: String): Boolean = false
        override fun emitEvent(eventName: String, jsonData: String) = Unit
        override fun onEvent(pattern: String, callback: (String, String) -> Unit) = Unit
    }
}
