package dev.duma.android.hal.transport.intent

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.transport.core.CallerContext
import dev.duma.android.hal.transport.core.CallerIdentity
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
 * The caller is identified from the calling activity (see [identifyCaller]), which exists only for
 * `startActivityForResult`. REQUEST_TOKEN requires it (it must deliver the token and bind it to somebody);
 * a fire-and-forget EXECUTE works without it, with an unknown caller, so only with a token that is not
 * bound to a caller.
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
        internal const val REQUEST_TOKEN_NEEDS_RESULT = "REQUEST_TOKEN must be started with startActivityForResult"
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

        val callerContext = identifyCaller()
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
                        ACTION_REQUEST_TOKEN -> if (callerContext.packageName == null) {
                            // No calling activity: nobody to deliver the token to, and no identity to bind it to.
                            CommandResult.badRequest(REQUEST_TOKEN_NEEDS_RESULT)
                        } else {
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

    /**
     * The caller as the system reports it. [getCallingActivity]/[getCallingPackage] are set by the system
     * only when the caller used `startActivityForResult`, and cannot be forged by the caller (unlike extras),
     * so the package, its uid and its signer are trustworthy. An activity started any other way (plain
     * `startActivity`, Tasker, a shortcut, a notification) has no known caller: every field stays null. The
     * auth layer then refuses restricted keys and grants for it, and only a token that is not bound to a caller
     * works from it.
     */
    private fun identifyCaller(): CallerContext {
        val packageName = callingActivity?.packageName ?: callingPackage
            ?: return CallerContext(transport = "intent")
        val uid = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageUid(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return CallerContext(
            transport = "intent",
            packageName = packageName,
            certHash = CallerIdentity.certHashOf(this, packageName),
            callingUid = uid
        )
    }

    override fun onDestroy() {
        // The caller backed out before the command finished: cancel it. For a requestToken waiting for consent
        // that removes it from the queue / dismisses its dialog. A recreation is not a back-out.
        if (isFinishing) scope.cancel()
        super.onDestroy()
    }
}
