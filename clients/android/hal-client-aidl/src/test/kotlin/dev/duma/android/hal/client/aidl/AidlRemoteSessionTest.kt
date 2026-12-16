@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.aidl

import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.core.HalEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AidlRemoteSessionTest {
    private fun big() = "\"" + "q".repeat(100_000) + "\""

    private fun kotlinx.coroutines.test.TestScope.newSession(events: MutableList<HalEvent> = ArrayList()): Pair<AidlRemoteSession, FakeHalSession> {
        lateinit var fake: FakeHalSession
        val s = AidlRemoteSession(
            sessionFactory = { cb -> FakeHalSession(cb).also { fake = it } },
            eventSink = { events += it },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        return s to fake
    }

    private fun assertClosed(payload: HalPayload) {
        assertFailsWith<IllegalStateException> { payload.readUtf8() }
    }

    @Test
    fun `a reply arriving after the caller was cancelled is closed`() = runTest {
        val (session, fake) = newSession()
        fake.onExecute = { _, _, _, _ -> }
        val job = launch { session.execute("m", "{}") }
        runCurrent()
        val id = fake.ids.single()
        job.cancel(); runCurrent()
        val response = HalResponse.success(big())
        fake.callback.onResult(id, response)
        assertClosed(response.result!!)
    }

    @Test
    fun `a reply completed but never consumed because the caller was cancelled is closed`() = runTest {
        val (session, fake) = newSession()
        fake.onExecute = { _, _, _, _ -> }
        val job = launch { session.execute("m", "{}") }
        runCurrent()
        val response = HalResponse.success(big())
        fake.callback.onResult(fake.ids.single(), response) // completes the waiter; the resume is still queued
        job.cancel() // cancelled before it could consume the response
        runCurrent()
        assertClosed(response.result!!)
        assertEquals(0, session.pendingCount)
    }

    @Test
    fun `an event arriving after the session ended has its payload closed`() = runTest {
        val (session, fake) = newSession()
        session.markLost("gone")
        val payload = HalPayload.of(big())
        fake.callback.onEvent("e", payload, null, null, 0L)
        assertClosed(payload)
    }

    @Test
    fun `reauthentication drops and closes events waiting to be decoded`() = runTest {
        val events = ArrayList<HalEvent>()
        val (session, fake) = newSession(events)
        val payload = HalPayload.of(big())
        fake.callback.onEvent("e", payload, null, null, 0L)
        session.authenticate("next")
        fake.event("e", "2")
        runCurrent()
        assertClosed(payload)
        assertEquals(listOf("2"), events.map { it.data })
        session.close()
    }

    @Test
    fun `queued events are closed when the session ends`() = runTest {
        val events = ArrayList<HalEvent>()
        val (session, fake) = newSession(events)
        val payloads = List(3) { HalPayload.of(big()) }
        payloads.forEach { fake.callback.onEvent("e", it, null, null, 0L) } // consumer has not run yet (test dispatcher)
        session.markLost("gone")
        runCurrent()
        assertTrue(events.isEmpty())
        payloads.forEach { assertClosed(it) }
    }
}
