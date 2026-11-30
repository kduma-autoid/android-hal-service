package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.shell.ShellViewModel
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.HalSource
import dev.duma.android.hal.service.ui.state.HalStateRepository
import dev.duma.android.hal.service.ui.state.ServiceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewViewModelTest {
    private class FakeSource(var snapshot: HalSnapshot) : HalSource {
        var stops = 0
        override suspend fun read() = snapshot
        override fun start() { snapshot = PreviewHalState.running }
        override fun stop() { stops++; snapshot = PreviewHalState.stopped }
    }

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.repository(source: FakeSource) = HalStateRepository(
        source, backgroundScope, clock = { currentTime }, stopTimeoutMillis = 0, ioDispatcher = dispatcher,
    )

    @Test fun `maps repository snapshots to ui state and follows changes`() = runTest(dispatcher) {
        val source = FakeSource(PreviewHalState.running)
        val vm = OverviewViewModel(repository(source), clock = { PreviewHalState.NOW })
        vm.uiState.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(100)
        assertEquals(OverviewService.Running, vm.uiState.value.service)
        assertEquals(2, vm.uiState.value.attention.size)
        source.snapshot = PreviewHalState.lan
        advanceTimeBy(1_100)
        assertEquals("0.0.0.0:8400", vm.uiState.value.address)
        assertEquals(3, vm.uiState.value.attention.size)
    }

    @Test fun `shell asks for confirmation before stopping`() = runTest(dispatcher) {
        val source = FakeSource(PreviewHalState.running)
        val vm = ShellViewModel(repository(source))
        vm.uiState.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(100)
        assertTrue(vm.uiState.value.attentionBadge)
        assertEquals(OverviewService.Running, vm.uiState.value.service)

        vm.requestStop()
        advanceTimeBy(100)
        assertTrue(vm.uiState.value.stopDialogVisible)
        assertEquals(0, source.stops)

        vm.dismissStop()
        advanceTimeBy(100)
        assertFalse(vm.uiState.value.stopDialogVisible)
        assertEquals(0, source.stops)

        vm.requestStop()
        vm.confirmStop()
        advanceTimeBy(1_100)
        assertEquals(1, source.stops)
        assertFalse(vm.uiState.value.stopDialogVisible)
        assertEquals(OverviewService.Stopped, vm.uiState.value.service)
    }

    @Test fun `start from the shell brings a stopped service up`() = runTest(dispatcher) {
        val source = FakeSource(PreviewHalState.stopped)
        val vm = ShellViewModel(repository(source))
        vm.uiState.onEach { }.launchIn(backgroundScope)
        advanceTimeBy(100)
        assertEquals(OverviewService.Stopped, vm.uiState.value.service)
        vm.start()
        advanceTimeBy(1_100)
        assertEquals(ServiceState.Running, source.snapshot.service)
        assertEquals(OverviewService.Running, vm.uiState.value.service)
    }
}
