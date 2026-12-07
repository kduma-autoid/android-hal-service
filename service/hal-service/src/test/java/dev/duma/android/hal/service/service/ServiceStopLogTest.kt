package dev.duma.android.hal.service.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.service.StopClassifier.REASON_ANR
import dev.duma.android.hal.service.service.StopClassifier.REASON_CRASH
import dev.duma.android.hal.service.service.StopClassifier.REASON_EXCESSIVE_RESOURCE_USAGE
import dev.duma.android.hal.service.service.StopClassifier.REASON_LOW_MEMORY
import dev.duma.android.hal.service.service.StopClassifier.REASON_OTHER
import dev.duma.android.hal.service.service.StopClassifier.REASON_PACKAGE_UPDATED
import dev.duma.android.hal.service.service.StopClassifier.REASON_USER_REQUESTED
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class StopClassifierTest {
    @Test fun `low memory and resource kills are system stops`() {
        assertEquals(StopReason.System, StopClassifier.classify(REASON_LOW_MEMORY, null)?.reason)
        assertEquals(StopReason.System, StopClassifier.classify(REASON_EXCESSIVE_RESOURCE_USAGE, null)?.reason)
        assertEquals(StopReason.System, StopClassifier.classify(REASON_OTHER, "cached kill")?.reason)
    }

    @Test fun `crashes and ANRs are errors and keep the system description`() {
        assertEquals(StopReason.Error, StopClassifier.classify(REASON_CRASH, null)?.reason)
        val anr = StopClassifier.classify(REASON_ANR, "input dispatching timed out")!!
        assertEquals(StopReason.Error, anr.reason)
        assertTrue(anr.message.endsWith("input dispatching timed out"))
    }

    @Test fun `a force stop is the users choice`() {
        assertEquals(StopReason.User, StopClassifier.classify(REASON_USER_REQUESTED, null)?.reason)
    }

    @Test fun `an app update is not a failure`() {
        assertNull(StopClassifier.classify(REASON_PACKAGE_UPDATED, null))
    }

    @Test fun `unknown reason codes fall back to system`() {
        assertEquals(StopReason.System, StopClassifier.classify(999, null)?.reason)
    }

    @Test fun `pickExit prefers the dead pid, else the newest since start`() {
        val a = ExitInfo(10, 1_000, REASON_LOW_MEMORY, null)
        val b = ExitInfo(11, 2_000, REASON_CRASH, null)
        assertEquals(a, StopClassifier.pickExit(listOf(b, a), deadPid = 10, since = 0))
        assertEquals(b, StopClassifier.pickExit(listOf(b, a), deadPid = 99, since = 500))
        assertNull(StopClassifier.pickExit(listOf(a), deadPid = 99, since = 5_000))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServiceStopLogTest {
    private var now = 1_000L
    private var exits = emptyList<ExitInfo>()

    private var updatedAt = 0L

    private fun log(pid: Int) = ServiceStopLog(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("stoplog-test", Context.MODE_PRIVATE),
        clock = { now }, pid = pid, exitReasons = { exits }, lastUpdateTime = { updatedAt },
    )

    @Before fun clean() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("stoplog-test", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `fresh install has no stop`() {
        assertNull(log(1).lastStop())
    }

    @Test fun `user stop is recorded and forgotten on restart`() {
        val l = log(1)
        l.markStarted()
        now = 2_000
        l.recordUserStop()
        assertEquals(LastStop(StopReason.User, 2_000, null), l.lastStop())
        l.markStarted()
        assertNull(l.lastStop())
    }

    @Test fun `crash in the service process records time and message`() {
        val l = log(1)
        l.markStarted()
        now = 3_000
        l.recordCrash(IllegalStateException("boom\nsecond line"))
        val stop = l.lastStop()!!
        assertEquals(StopReason.Error, stop.reason)
        assertEquals(3_000, stop.atMillis)
        assertEquals("Crashed: IllegalStateException: boom", stop.error)
    }

    @Test fun `crash of the UI while the service was not running is ignored`() {
        val l = log(1)
        l.recordCrash(RuntimeException("ui"))
        assertNull(l.lastStop())
    }

    @Test fun `startup failure keeps the root cause message`() {
        val l = log(1)
        l.markStarted()
        l.recordStartupFailure(RuntimeException("wrapper", java.net.BindException("Address already in use")))
        assertEquals("Couldn't start: BindException: Address already in use", l.lastStop()!!.error)
        // and it is not turned into a second "system" entry by the next process
        val next = log(2)
        next.resolveDirtyExit()
        assertEquals(StopReason.Error, next.lastStop()!!.reason)
    }

    @Test fun `the first refresh of the process started by an update keeps the marker for the receiver`() {
        now = 1_000
        log(1).markStarted()
        updatedAt = 2_000 // the package was replaced after the service came up
        val next = log(2)
        // HalApplication refreshes the surfaces before PackageReplacedReceiver runs
        next.resolveDirtyExit()
        assertTrue(next.wasRunning())
        assertNull(next.lastStop())
        assertTrue(PackageReplacedReceiver.shouldRestart(next.wasRunning(), next.lastStop()))
    }

    @Test fun `a kill without an update is still classified`() {
        now = 1_000
        log(1).markStarted()
        updatedAt = 500
        val next = log(2)
        next.resolveDirtyExit()
        assertFalse(next.wasRunning())
        assertEquals(StopReason.System, next.lastStop()!!.reason)
    }

    @Test fun `clean stop leaves nothing to classify`() {
        val l = log(1)
        l.markStarted()
        l.markStoppedCleanly()
        val next = log(2)
        next.resolveDirtyExit()
        assertNull(next.lastStop())
    }

    @Test fun `a killed process is classified from its exit reason on the next start`() {
        log(1).markStarted()
        exits = listOf(ExitInfo(1, 5_000, REASON_LOW_MEMORY, null))
        val next = log(2)
        next.resolveDirtyExit()
        val stop = next.lastStop()!!
        assertEquals(StopReason.System, stop.reason)
        assertEquals(5_000, stop.atMillis)
        assertNotNull(stop.error)
        // handled once only
        exits = listOf(ExitInfo(1, 9_000, REASON_CRASH, null))
        next.resolveDirtyExit()
        assertEquals(5_000, next.lastStop()!!.atMillis)
    }

    @Test fun `without exit reasons a dirty exit is still a system stop`() {
        log(1).markStarted()
        now = 7_000
        val next = log(2)
        next.resolveDirtyExit()
        assertEquals(StopReason.System, next.lastStop()!!.reason)
        assertEquals(7_000, next.lastStop()!!.atMillis)
    }

    @Test fun `an update kill is not recorded`() {
        log(1).markStarted()
        exits = listOf(ExitInfo(1, 5_000, REASON_PACKAGE_UPDATED, null))
        val next = log(2)
        next.resolveDirtyExit()
        assertNull(next.lastStop())
    }

    @Test fun `markUpdated drops the marker so no exit is classified`() {
        log(1).markStarted()
        val next = log(2)
        next.markUpdated()
        next.resolveDirtyExit()
        assertNull(next.lastStop())
        assertFalse(next.wasRunning())
    }

    @Test fun `markUpdated keeps the marker of a service already started in the new process`() {
        log(1).markStarted()
        val next = log(2)
        next.markStarted() // service started in the new process before MY_PACKAGE_REPLACED arrived
        assertTrue(next.isMarkedRunningHere())
        next.markUpdated()
        assertTrue(next.wasRunning())
        assertTrue(next.isMarkedRunningHere())
    }

    @Test fun `own pid marker is not a dirty exit`() {
        val l = log(1)
        l.markStarted()
        l.resolveDirtyExit()
        assertNull(l.lastStop())
    }

    @Test fun `package replaced restarts only a service that was running and not user stopped`() {
        assertTrue(PackageReplacedReceiver.shouldRestart(true, null))
        assertTrue(PackageReplacedReceiver.shouldRestart(true, LastStop(StopReason.Error, 1)))
        assertTrue(PackageReplacedReceiver.shouldRestart(true, LastStop(StopReason.System, 1)))
        assertFalse(PackageReplacedReceiver.shouldRestart(true, LastStop(StopReason.User, 1)))
        assertFalse(PackageReplacedReceiver.shouldRestart(false, null))
        assertFalse(PackageReplacedReceiver.shouldRestart(false, LastStop(StopReason.Error, 1)))
    }

    @Test fun `wasRunning follows the running marker`() {
        val l = log(1)
        assertFalse(l.wasRunning())
        l.markStarted()
        assertTrue(l.wasRunning())
        log(2).markUpdated()
        assertFalse(l.wasRunning())
        l.markStarted()
        l.recordUserStop()
        assertFalse(l.wasRunning())
    }

    @Test fun `pickExit ignores an older entry that reused the dead pid`() {
        val old = ExitInfo(10, 1_000, REASON_LOW_MEMORY, null) // an earlier process with the same pid
        val real = ExitInfo(11, 5_000, REASON_CRASH, null)
        assertEquals(real, StopClassifier.pickExit(listOf(real, old), deadPid = 10, since = 3_000))
        assertNull(StopClassifier.pickExit(listOf(old), deadPid = 10, since = 3_000))
    }
}
