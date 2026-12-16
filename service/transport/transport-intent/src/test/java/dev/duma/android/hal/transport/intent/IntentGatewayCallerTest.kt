package dev.duma.android.hal.transport.intent

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.TransportConfig
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CALLER = "com.partner.posapp"
private const val CALLER_UID = 10_456
private val CERT = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x0A, 0x02, 0x82.toByte(), 0x01, 0x01, 0x00, 0x7F)

private fun expectedHash(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

/**
 * The gateway identifies its caller from the calling activity (set by the system for
 * `startActivityForResult` only), never from extras: the handler gets the package, its signer hash and
 * its real uid, REQUEST_TOKEN refuses to run without a caller, and EXECUTE still works fire-and-forget.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntentGatewayCallerTest {
    private class Call(val kind: String, val caller: CallerContext)

    private val calls = CopyOnWriteArrayList<Call>()

    private val handler = object : CommandHandler {
        override suspend fun requestToken(request: String, callerContext: CallerContext): CommandResult {
            calls += Call("requestToken", callerContext)
            return CommandResult.Success("""{"token":"t"}""")
        }
        override suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext): CommandResult {
            calls += Call("execute", callerContext)
            return CommandResult.Success("""{"ok":true}""")
        }
        override suspend fun subscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext) = CommandResult.Success("{}")
        override fun getStatus() = "{}"
        override fun describeApi() = "{}"
    }

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = CALLER
            applicationInfo = ApplicationInfo().apply { packageName = CALLER; uid = CALLER_UID }
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(CERT))
            signingInfo = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(CERT))) }
        })
        IntentTransport().start(handler, TransportConfig(context = context))
    }

    @After fun tearDown() { IntentTransport().stop() }

    private fun launch(action: String, forResultFrom: String?, configure: Intent.() -> Unit = {}): ActivityController<IntentGatewayActivity> {
        val controller = Robolectric.buildActivity(
            IntentGatewayActivity::class.java,
            Intent(action).putExtra("clientId", "app").putExtra("token", "tok").putExtra("method", "x.y").apply(configure)
        )
        if (forResultFrom != null) shadowOf(controller.get()).setCallingActivity(ComponentName(forResultFrom, "$forResultFrom.Main"))
        controller.setup()
        return controller
    }

    /** The activity finishes once its command completed; returns what it answered. */
    private fun answerOf(controller: ActivityController<IntentGatewayActivity>): Pair<Int, String?> {
        val activity = controller.get()
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (activity.isFinishing) {
                val shadow = shadowOf(activity)
                return shadow.resultCode to shadow.resultIntent?.getStringExtra("result")
            }
            Thread.sleep(10)
        }
        error("the gateway never finished")
    }

    @Test fun `started for result the handler gets the package, signer hash and real uid`() {
        val answer = answerOf(launch(IntentGatewayActivity.ACTION_REQUEST_TOKEN, CALLER))

        val caller = calls.single().caller
        assertEquals("intent", caller.transport)
        assertEquals(CALLER, caller.packageName)
        assertEquals(expectedHash(CERT), caller.certHash)
        assertEquals(CALLER_UID, caller.callingUid)
        assertEquals(Activity.RESULT_OK, answer.first)
        assertEquals("""{"token":"t"}""", answer.second)
    }

    @Test fun `execute started for result carries the same identity`() {
        answerOf(launch(IntentGatewayActivity.ACTION_EXECUTE, CALLER))

        val call = calls.single()
        assertEquals("execute", call.kind)
        assertEquals(CALLER, call.caller.packageName)
        assertEquals(expectedHash(CERT), call.caller.certHash)
        assertEquals(CALLER_UID, call.caller.callingUid)
    }

    @Test fun `the calling package alone identifies the caller too`() {
        val controller = Robolectric.buildActivity(IntentGatewayActivity::class.java, Intent(IntentGatewayActivity.ACTION_EXECUTE))
        shadowOf(controller.get()).setCallingPackage(CALLER)
        controller.setup()
        answerOf(controller)

        assertEquals(CALLER, calls.single().caller.packageName)
        assertEquals(expectedHash(CERT), calls.single().caller.certHash)
    }

    @Test fun `an extra naming another package does not change who the caller is`() {
        answerOf(launch(IntentGatewayActivity.ACTION_REQUEST_TOKEN, CALLER) {
            putExtra("packageName", "com.victim").putExtra("callingPackage", "com.victim")
        })

        assertEquals(CALLER, calls.single().caller.packageName)
    }

    @Test fun `a calling package the package manager does not know has a hash and uid of null`() {
        val answer = answerOf(launch(IntentGatewayActivity.ACTION_REQUEST_TOKEN, "com.example.ghost"))

        val caller = calls.single().caller
        assertEquals("com.example.ghost", caller.packageName)
        assertNull(caller.certHash)
        assertNull(caller.callingUid)
        assertEquals(Activity.RESULT_OK, answer.first)
    }

    @Test fun `REQUEST_TOKEN without a calling activity is bad_request and never reaches the handler`() {
        val answer = answerOf(launch(IntentGatewayActivity.ACTION_REQUEST_TOKEN, null) {
            putExtra("serviceKey", "a-key-extracted-from-a-partner-apk")
        })

        assertTrue(calls.isEmpty(), "the handler must not be called")
        val body = assertNotNull(answer.second)
        assertTrue(body.contains(""""error":"bad_request""""), body)
        assertTrue(body.contains("startActivityForResult"), body)
    }

    @Test fun `EXECUTE without a calling activity runs with an unknown caller`() {
        val answer = answerOf(launch(IntentGatewayActivity.ACTION_EXECUTE, null))

        val caller = calls.single().caller
        assertEquals("intent", caller.transport)
        assertNull(caller.packageName)
        assertNull(caller.certHash)
        assertNull(caller.callingUid)
        assertEquals("""{"ok":true}""", answer.second)
    }
}
