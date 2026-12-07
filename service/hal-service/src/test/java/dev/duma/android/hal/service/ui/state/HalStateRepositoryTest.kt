package dev.duma.android.hal.service.ui.state

import dev.duma.android.hal.service.ui.preview.PreviewHalState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HalStateRepositoryTest {

    private class FakeSource(var snapshot: HalSnapshot = PreviewHalState.stopped) : HalSource {
        var reads = 0
        var starts = 0
        var stops = 0
        var failing = false
        override suspend fun read(): HalSnapshot {
            reads++
            if (failing) throw IllegalStateException("plugin process died")
            return snapshot
        }
        override fun start() { starts++ }
        override fun stop() { stops++; snapshot = snapshot.copy(service = ServiceState.Stopped) }
    }

    private fun TestScope.repo(source: FakeSource) = HalStateRepository(
        source, backgroundScope, pollMillis = 1_000, startTimeoutMillis = 5_000,
        clock = { currentTime }, stopTimeoutMillis = 0, ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.collect(r: HalStateRepository): Job = r.snapshot.onEach { }.launchIn(backgroundScope)

    @Test fun `does not poll without subscribers`() = runTest {
        val source = FakeSource()
        repo(source)
        advanceTimeBy(10_000)
        assertEquals(0, source.reads)
    }

    @Test fun `polls about once a second while subscribed and stops afterwards`() = runTest {
        val source = FakeSource()
        val r = repo(source)
        val job = collect(r)
        advanceTimeBy(3_500)
        assertEquals(4, source.reads) // t = 0, 1, 2, 3 s
        job.cancel()
        advanceTimeBy(100)
        val after = source.reads
        advanceTimeBy(10_000)
        assertEquals(after, source.reads)
    }

    @Test fun `a failing read keeps the last snapshot and polling continues`() = runTest {
        val source = FakeSource(PreviewHalState.running)
        val r = repo(source)
        collect(r)
        advanceTimeBy(100)
        assertEquals(ServiceState.Running, r.snapshot.value.service)
        source.failing = true
        advanceTimeBy(2_000)
        assertEquals(ServiceState.Running, r.snapshot.value.service)
        source.failing = false
        source.snapshot = PreviewHalState.stopped
        advanceTimeBy(1_000)
        assertEquals(ServiceState.Stopped, r.snapshot.value.service)
    }

    @Test fun `start goes Starting then Running once the service is up`() = runTest {
        val source = FakeSource()
        val r = repo(source)
        collect(r)
        advanceTimeBy(100)
        r.start()
        advanceTimeBy(100)
        assertEquals(1, source.starts)
        assertEquals(ServiceState.Starting, r.snapshot.value.service)
        source.snapshot = PreviewHalState.running
        advanceTimeBy(1_200)
        assertEquals(ServiceState.Running, r.snapshot.value.service)
    }

    @Test fun `start that never comes up fails after the timeout and can be retried`() = runTest {
        val source = FakeSource()
        val r = repo(source)
        collect(r)
        r.start()
        advanceTimeBy(4_000)
        assertEquals(ServiceState.Starting, r.snapshot.value.service)
        advanceTimeBy(2_500)
        assertEquals(ServiceState.Failed, r.snapshot.value.service)
        r.start()
        advanceTimeBy(100)
        assertEquals(ServiceState.Starting, r.snapshot.value.service)
        assertEquals(2, source.starts)
    }

    @Test fun `stop reaches the source and the UI shows Stopped`() = runTest {
        val source = FakeSource(PreviewHalState.running)
        val r = repo(source)
        collect(r)
        advanceTimeBy(100)
        assertEquals(ServiceState.Running, r.snapshot.value.service)
        r.stop()
        advanceTimeBy(100)
        assertEquals(1, source.stops)
        assertEquals(ServiceState.Stopped, r.snapshot.value.service)
    }

    @Test fun `restricted marks stick only while the row is still missing`() = runTest {
        val source = FakeSource(PreviewHalState.restricted.copy(device = PreviewHalState.restricted.device.copy(restricted = emptySet())))
        val r = repo(source)
        collect(r)
        advanceTimeBy(100)
        r.markRestricted(SetupRow.Overlay)
        advanceTimeBy(100)
        assertEquals(setOf(SetupRow.Overlay), r.snapshot.value.device.restricted)
        source.snapshot = source.snapshot.copy(device = source.snapshot.device.copy(overlayGranted = true))
        r.refresh()
        advanceTimeBy(100)
        assertTrue(r.snapshot.value.device.restricted.isEmpty())
    }
}
