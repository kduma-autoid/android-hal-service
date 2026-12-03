package dev.duma.android.hal.service.ui.connections

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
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
class ConnectionsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val backend = FakeConnectionsBackend()
    private var changed = 0

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(): ConnectionsViewModel {
        val vm = ConnectionsViewModel(backend, onChanged = { changed++ }, pollMillis = 1_000, io = dispatcher)
        vm.uiState.onEach { }.launchIn(backgroundScope)
        vm.broadcast.onEach { }.launchIn(backgroundScope)
        return vm
    }

    @Test fun `state loads and follows the transports`() = runTest(dispatcher) {
        val vm = vm()
        assertFalse(vm.uiState.value.loaded)
        runCurrent()
        assertTrue(vm.uiState.value.running)
        backend.transports = null
        advanceTimeBy(1_500)
        assertFalse(vm.uiState.value.running)
    }

    @Test fun `a toggle is written and the screen shows the transport's answer`() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val intent = vm.uiState.value.commands.first { it.id == "intent" }
        vm.toggle(intent, false)
        runCurrent()
        assertEquals(listOf("enable intent=false"), backend.calls)
        assertFalse(vm.uiState.value.commands.first { it.id == "intent" }.enabled)
        assertEquals(1, changed)
    }

    @Test fun `a failed toggle says so and the switch stays where it was`() = runTest(dispatcher) {
        val vm = vm()
        val messages = mutableListOf<ConnectionsMessage>()
        vm.messages.onEach { messages += it }.launchIn(backgroundScope)
        runCurrent()
        backend.failWrites = true
        vm.toggle(vm.uiState.value.commands.first { it.id == "intent" }, false)
        runCurrent()
        assertEquals(listOf<ConnectionsMessage>(ConnectionsMessage.ToggleFailed("Android Intent")), messages)
        assertTrue(vm.uiState.value.commands.first { it.id == "intent" }.enabled)
    }

    @Test fun `broadcast master and events write through`() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.setBroadcastMaster(false)
        vm.setBroadcastEvent("sunmi.card.nfcDetected", true)
        runCurrent()
        assertEquals(listOf("enable broadcast=false", "event sunmi.card.nfcDetected=true"), backend.calls)
        assertEquals(false, vm.broadcast.value.masterOn)
        assertEquals(2, vm.broadcast.value.selected)
    }

    @Test fun `a failed broadcast write is reported`() = runTest(dispatcher) {
        val vm = vm()
        val messages = mutableListOf<ConnectionsMessage>()
        vm.messages.onEach { messages += it }.launchIn(backgroundScope)
        backend.failWrites = true
        vm.setBroadcastEvent("x", true)
        runCurrent()
        assertEquals(listOf<ConnectionsMessage>(ConnectionsMessage.BroadcastFailed), messages)
    }

    // ------------------------------------------------------------------ server settings

    @Test fun `opening Server settings loads what is saved`() = runTest(dispatcher) {
        backend.server = ServerFacts(true, 9000, true)
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        assertEquals(ServerForm(true, "9000", true), vm.server.value.form)
        assertFalse(vm.server.value.dirty)
    }

    @Test fun `the port field takes digits only, at most five`() = runTest(dispatcher) {
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        vm.setPortText("8a4 0-0123456")
        runCurrent()
        assertEquals("84001", vm.server.value.form.portText)
    }

    @Test fun `an invalid port cannot be saved`() = runTest(dispatcher) {
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        vm.setCustomPort(true)
        runCurrent()
        vm.setPortText("70000")
        runCurrent()
        assertTrue(vm.server.value.portError)
        vm.saveServer()
        runCurrent()
        assertTrue(backend.calls.isEmpty())
        vm.setPortText("")
        runCurrent()
        assertTrue(vm.server.value.portError)
        vm.saveServer()
        runCurrent()
        assertTrue(backend.calls.isEmpty())
    }

    @Test fun `saving writes the settings, announces it and restarts the server`() = runTest(dispatcher) {
        val vm = vm()
        val messages = mutableListOf<ConnectionsMessage>()
        vm.messages.onEach { messages += it }.launchIn(backgroundScope)
        vm.openServerSettings()
        runCurrent()
        vm.setCustomPort(true)
        runCurrent()
        vm.setPortText("9000")
        runCurrent()
        vm.setLan(true)
        runCurrent()
        vm.saveServer()
        runCurrent()
        assertEquals(listOf("save true 9000 true", "restart"), backend.calls)
        assertEquals(listOf<ConnectionsMessage>(ConnectionsMessage.SavedRestarting), messages)
        assertFalse(vm.server.value.dirty)
        assertFalse(vm.server.value.saving)
        assertEquals(9000 to true, ConnectionsMapper.serverSummary(backend.readServer()))
    }

    @Test fun `with the custom port off an unfinished port text is ignored but a port is not lost`() = runTest(dispatcher) {
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        vm.setLan(true)
        runCurrent()
        vm.setPortText("")
        runCurrent()
        vm.saveServer()
        runCurrent()
        assertEquals(listOf("save false null true", "restart"), backend.calls)
    }

    @Test fun `a port that is already taken is refused instead of saved`() = runTest(dispatcher) {
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        backend.busyPorts = setOf(9000)
        vm.setCustomPort(true)
        runCurrent()
        vm.setPortText("9000")
        runCurrent()
        vm.saveServer()
        runCurrent()
        assertTrue(vm.server.value.portBusy)
        assertFalse(vm.server.value.saving)
        assertTrue(backend.calls.isEmpty())
        // Editing the port clears the error and a free port saves.
        vm.setPortText("9001")
        runCurrent()
        assertFalse(vm.server.value.portBusy)
        vm.saveServer()
        runCurrent()
        assertEquals(listOf("save true 9001 false", "restart"), backend.calls)
    }

    @Test fun `a failed save reports it and does not restart`() = runTest(dispatcher) {
        val vm = vm()
        val messages = mutableListOf<ConnectionsMessage>()
        vm.messages.onEach { messages += it }.launchIn(backgroundScope)
        vm.openServerSettings()
        runCurrent()
        vm.setLan(true)
        runCurrent()
        backend.failSave = true
        vm.saveServer()
        runCurrent()
        assertEquals(listOf<ConnectionsMessage>(ConnectionsMessage.SaveFailed), messages)
        assertFalse(backend.calls.contains("restart"))
        assertFalse(vm.server.value.saving)
        assertTrue(vm.server.value.dirty)
    }

    @Test fun `nothing is saved without a change`() = runTest(dispatcher) {
        val vm = vm()
        vm.openServerSettings()
        runCurrent()
        vm.saveServer()
        runCurrent()
        assertTrue(backend.calls.isEmpty())
        assertNull(null)
    }
}
