package dev.duma.android.hal.service.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.TransportConfig
import dev.duma.android.hal.transport.intent.IntentGatewayActivity
import dev.duma.android.hal.transport.intent.IntentTransport
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * The gateway runs its command in a coroutine tied to the activity. A recreation must not cancel it (that
 * would dismiss the dialog the person is answering); a back-out (finishing) must.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntentGatewayRecreationTest {
    private val started = AtomicInteger()
    private val cancelled = CompletableDeferred<Unit>()

    private val handler = object : CommandHandler {
        override suspend fun requestToken(request: String, callerContext: CallerContext): CommandResult {
            started.incrementAndGet()
            try {
                CompletableDeferred<Unit>().await() // consent: waits for the person
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled.complete(Unit)
                throw e
            }
            return CommandResult.Success("{}")
        }
        override suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override suspend fun subscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override fun getStatus() = "{}"
        override fun describeApi() = "{}"
    }

    @After fun tearDown() { IntentTransport().stop() }

    private fun pump(until: () -> Boolean) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (until()) return
            Thread.sleep(10)
        }
        error("condition not reached")
    }

    /** REQUEST_TOKEN needs a caller (it must be started for result), so the activity is given one. */
    private fun requestingActivity() = Robolectric.buildActivity(
        IntentGatewayActivity::class.java,
        Intent(IntentGatewayActivity.ACTION_REQUEST_TOKEN).putExtra("clientId", "app")
    ).also { shadowOf(it.get()).setCallingActivity(ComponentName("com.example.caller", "com.example.caller.Main")) }

    @Test fun `recreation keeps the request, finishing cancels it`() {
        IntentTransport().start(handler, TransportConfig(context = ApplicationProvider.getApplicationContext<Context>()))
        val controller = requestingActivity().setup()
        pump { started.get() == 1 }

        controller.recreate() // no finish(): e.g. a configuration change that is not declared
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(100)
        assertFalse("a recreation must not cancel the request", cancelled.isCompleted)

        val second = requestingActivity().setup()
        // Robolectric's recreated instance has no calling activity (a real recreation keeps it), so the gateway
        // refuses it as an unidentified caller and does not restart the command: `second` is the second start.
        // Only once it is running can finishing cancel it: cancelling before its body was dispatched would skip
        // the handler.
        pump { started.get() >= 2 }
        second.get().finish()
        second.destroy()
        pump { cancelled.isCompleted }
        assertTrue(cancelled.isCompleted)
    }
}
