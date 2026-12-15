package dev.duma.android.hal.service.ui.hardware

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HardwareViewModelTest {
    private class FakeBackend : HardwareBackend {
        var lists: HardwareListsUi? = HardwareListsUi(PluginListUi(listOf(PluginListItem("p", "P", PluginStatus.Active, SourceKind.BuiltIn, 1, 1, 0))))
        val calls = mutableListOf<String>()
        override fun readLists() = lists
        override fun readPlugin(id: String): DetailState<PluginDetailUi> =
            if (id == "gone") DetailState.NotFound else DetailState.Ready(
                PluginDetailUi(id, id.uppercase(), 1, SourceKind.BuiltIn, null, PluginStatus.Active, false, emptyList(), emptyList(), false, null, null, emptyList(), emptyList(), emptyList(), emptyList()),
            )
        override fun readInterface(id: String): DetailState<InterfaceDetailUi> =
            DetailState.Ready(InterfaceDetailUi(id, id, 1, emptyList(), null, emptyList(), emptyList(), emptyList(), emptyList(), null))
        override fun setPluginSetting(pluginId: String, key: String, value: Boolean) { calls += "setting $pluginId/$key=$value" }
        override fun setExperimental(pluginId: String, enabled: Boolean) { calls += "exp $pluginId=$enabled" }
        override fun setProviderEnabled(interfaceId: String, pluginId: String, enabled: Boolean) { calls += "enable $interfaceId/$pluginId=$enabled" }
        override fun moveProvider(interfaceId: String, pluginId: String, delta: Int) { calls += "move $interfaceId/$pluginId $delta" }
        override fun setImplementation(pluginId: String, choice: ImplementationChoice) { calls += "impl $pluginId=$choice" }
    }

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(backend: FakeBackend, onChanged: () -> Unit = {}) = HardwareViewModel(backend, onChanged, pollMillis = 1_000, io = dispatcher)

    @Test fun `lists load, follow the backend and report a stopped service as null`() = runTest(dispatcher) {
        val backend = FakeBackend()
        val vm = vm(backend)
        assertFalse(vm.uiState.value.loaded)
        vm.uiState.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(10)
        assertTrue(vm.uiState.value.loaded)
        assertEquals(1, vm.uiState.value.lists!!.plugins.items.size)
        backend.lists = null
        advanceTimeBy(1_100)
        assertNull(vm.uiState.value.lists)
        assertTrue(vm.uiState.value.loaded)
    }

    @Test fun `the detail follows what the UI shows and clears when nothing is open`() = runTest(dispatcher) {
        val vm = vm(FakeBackend())
        vm.detail.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(10)
        assertEquals(HardwareDetail.None, vm.detail.value)
        vm.show(HardwareRef.Plugin("sunmi"))
        advanceTimeBy(10)
        assertEquals("SUNMI", ((vm.detail.value as HardwareDetail.Plugin).state as DetailState.Ready).value.name)
        vm.show(HardwareRef.Interface("printer"))
        advanceTimeBy(10)
        assertTrue(vm.detail.value is HardwareDetail.Interface)
        vm.show(HardwareRef.Plugin("gone"))
        advanceTimeBy(10)
        assertEquals(DetailState.NotFound, (vm.detail.value as HardwareDetail.Plugin).state)
        vm.show(null)
        advanceTimeBy(10)
        assertEquals(HardwareDetail.None, vm.detail.value)
    }

    @Test fun `a write reaches the backend and triggers an immediate refresh and the repository refresh`() = runTest(dispatcher) {
        val backend = FakeBackend()
        var changed = 0
        val vm = vm(backend) { changed++ }
        vm.uiState.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(10)

        backend.lists = null
        vm.setProviderEnabled("printer", "usb", false)
        advanceTimeBy(10) // far less than the poll interval
        assertEquals(listOf("enable printer/usb=false"), backend.calls)
        assertNull(vm.uiState.value.lists)
        assertEquals(1, changed)

        vm.moveProvider("printer", "bt", -1)
        vm.setExperimental("kiosk", true)
        vm.setPluginSetting("ss", "dataMode", false)
        vm.setImplementation("sunmi.printer", ImplementationChoice.Specific("com.pos/.Svc"))
        vm.setImplementation("sunmi.printer", ImplementationChoice.Automatic)
        advanceTimeBy(10)
        assertEquals(
            listOf(
                "enable printer/usb=false", "move printer/bt -1", "exp kiosk=true", "setting ss/dataMode=false",
                "impl sunmi.printer=Specific(sourceId=com.pos/.Svc)", "impl sunmi.printer=Automatic",
            ),
            backend.calls,
        )
        assertEquals(6, changed)
    }

    @Test fun `quick writes run one after another, in order`() {
        val running = java.util.concurrent.atomic.AtomicInteger()
        val overlapped = java.util.concurrent.atomic.AtomicBoolean(false)
        val done = java.util.concurrent.CountDownLatch(3)
        val order = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val backend = object : HardwareBackend by FakeBackend() {
            override fun moveProvider(interfaceId: String, pluginId: String, delta: Int) {
                if (running.incrementAndGet() > 1) overlapped.set(true)
                Thread.sleep(50) // a read-modify-write that another one must not interleave with
                order += delta
                running.decrementAndGet()
                done.countDown()
            }
        }
        val vm = HardwareViewModel(backend, pollMillis = 1_000, io = Dispatchers.Default)
        vm.moveProvider("printer", "bt", 1)
        vm.moveProvider("printer", "bt", 2)
        vm.moveProvider("printer", "bt", 3)
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("two writes ran at the same time", !overlapped.get())
        assertEquals(listOf(1, 2, 3), order)
    }
}
