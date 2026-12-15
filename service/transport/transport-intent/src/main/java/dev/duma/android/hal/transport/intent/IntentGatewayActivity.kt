package dev.duma.android.hal.transport.intent

import android.app.Activity
import android.os.Bundle
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.toErrorJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transparent gateway activity handling one-shot Intent commands.
 * Supports REQUEST_TOKEN and EXECUTE actions. Returns JSON result
 * in the "result" extra.
 *
 * The command runs in a coroutine, never blocking the main thread: a requestToken may wait a long time
 * behind other consent dialogs, and the overlay dialog itself needs the main thread to be shown. The
 * result is delivered (and the activity finished) when the command completes. If the activity is destroyed
 * first (the caller backed out: the activity is finishing), the request is cancelled, which also removes it
 * from the consent queue.
 *
 * Recreation: the manifest declares the configuration changes this translucent, UI-less activity can ignore
 * (rotation, locale, uiMode, ...), so those do not recreate it. If it is recreated anyway (a change that is
 * not declared) the running request is *not* cancelled: cancelling would dismiss the dialog the person may
 * be answering. The new instance starts the command again (also when [onCreate] gets a non-null
 * `savedInstanceState` after process death, where the old request died with the process and nothing was
 * granted); an identical consent request joins the one already waiting, so nobody is asked twice.
 */
class IntentGatewayActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    companion object {
        const val ACTION_REQUEST_TOKEN = "dev.duma.hal.REQUEST_TOKEN"
        const val ACTION_EXECUTE = "dev.duma.hal.EXECUTE"
        const val EXTRA_REQUESTED_PERMISSIONS = "requestedPermissions"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val handler = IntentTransport.handler
        if (handler == null || !IntentTransport.isTransportEnabled) {
            setResult(RESULT_CANCELED, android.content.Intent().apply {
                putExtra("result", """{"error":"service_unavailable","message":"Intent transport not available"}""")
            })
            finish()
            return
        }

        val callerContext = CallerContext(
            transport = "intent",
            callingUid = callingActivity?.let { 0 }
        )
        val action = intent?.action
        // Read on the main thread, before anything suspends.
        val serviceKey = intent?.getStringExtra("serviceKey")
        val clientId = intent?.getStringExtra("clientId") ?: "unknown"
        val rawPermissions = intent?.extras?.get(EXTRA_REQUESTED_PERMISSIONS)
        val token = intent?.getStringExtra("token") ?: ""
        val method = intent?.getStringExtra("method") ?: ""
        val params = intent?.getStringExtra("params") ?: "{}"

        scope.launch {
            val commandResult = try {
                withContext(Dispatchers.Default) {
                    when (action) {
                        ACTION_REQUEST_TOKEN -> {
                            val permissions = IntentTokenRequest.parsePermissions(rawPermissions)
                            if (permissions.isFailure) {
                                CommandResult.badRequest(permissions.exceptionOrNull()?.message ?: "Invalid requestedPermissions")
                            } else {
                                handler.requestToken(IntentTokenRequest.json(clientId, serviceKey, permissions.getOrNull()), callerContext)
                            }
                        }
                        ACTION_EXECUTE -> handler.execute(token, method, params, callerContext)
                        else -> CommandResult.badRequest("Unknown action")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CommandResult.Failure("internal_error", e.message ?: "Command failed", CommandResult.ErrorType.INTERNAL)
            }

            val jsonResult = when (commandResult) {
                is CommandResult.Success -> commandResult.body ?: "{}"
                is CommandResult.Failure -> commandResult.toErrorJson()
            }
            // Handling provider (interface methods) goes in a separate extra, not the result body.
            val provider = (commandResult as? CommandResult.Success)?.provider

            setResult(RESULT_OK, android.content.Intent().apply {
                putExtra("result", jsonResult)
                provider?.let { putExtra("provider", it) }
            })
            finish()
        }
    }

    override fun onDestroy() {
        // The caller backed out before the command finished: cancel it. For a requestToken waiting for consent
        // that removes it from the queue / dismisses its dialog. A recreation is not a back-out.
        if (isFinishing) scope.cancel()
        super.onDestroy()
    }
}
