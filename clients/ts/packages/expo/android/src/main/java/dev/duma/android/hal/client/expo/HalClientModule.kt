package dev.duma.android.hal.client.expo

import android.util.Log
import dev.duma.android.hal.client.bridge.BridgeErrors
import dev.duma.android.hal.client.bridge.BridgeEventEmitter
import dev.duma.android.hal.client.bridge.HalBridge
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.CancellationException

/**
 * Expo adapter of [HalBridge] (`hal-client-bridge`), the Android half of `createExpoHalClient`.
 *
 * Deliberately thin: every contract method (`clients/ts/packages/transport-native/contract/bridge-contract.json`)
 * is one coroutine `AsyncFunction` that forwards to the bridge, and every bridge event is forwarded as
 * `{ json: <payload JSON text> }`. Objects cross as JSON text in both directions (the JS adapter
 * stringifies and parses), so nothing here marshals or inspects payloads, and command results are not
 * parsed and re-encoded on the way. A failure is rethrown as a [CodedException] carrying the bridge's wire
 * code, which JS turns back into the SDK's error classes.
 *
 * Lifecycle: the bridge is created in `OnCreate`, so it belongs to one Expo app context (one JS runtime);
 * `OnDestroy` closes every native client. `closeAll` is also exposed to JS, which calls it once on load to
 * drop clients left behind when only the JS side was reloaded.
 */
class HalClientModule : Module() {
  // Bound to the app context: created in OnCreate, closed in OnDestroy.
  private var bridge: HalBridge? = null

  private fun requireBridge(): HalBridge =
    bridge ?: throw CodedException(BridgeErrors.INTERNAL_ERROR, "HAL bridge is not available (module destroyed)", null)

  /** Runs [block] against the bridge, mapping any failure to a [CodedException] with the bridge's wire code. */
  private suspend fun <T> call(block: suspend (HalBridge) -> T): T = try {
    block(requireBridge())
  } catch (e: CodedException) {
    throw e
  } catch (e: CancellationException) {
    // Expo cancels the coroutine when the module goes away; let it unwind.
    throw e
  } catch (e: Throwable) {
    val mapped = BridgeErrors.map(e)
    throw CodedException(mapped.code, mapped.message, mapped)
  }

  /** Called on bridge threads; a module that is already being torn down must not crash them. */
  private fun emit(eventName: String, payloadJson: String) {
    try {
      sendEvent(eventName, mapOf("json" to payloadJson))
    } catch (e: Exception) {
      Log.w(TAG, "Dropping $eventName: ${e.message}")
    }
  }

  override fun definition() = ModuleDefinition {
    Name("HalClient")

    // Same names as `NATIVE_EVENT` in transport-native (checked by the contract fixture test).
    Events("halEvent", "halConnectionState", "halAuthState", "halSessionInvalidated", "halSubscriptionState")

    OnCreate {
      // Without a React context there is nothing to bind with; calls then reject with `internal_error`.
      bridge = appContext.reactContext?.let { context ->
        HalBridge(context, BridgeEventEmitter { eventName, payloadJson -> emit(eventName, payloadJson) })
      }
    }

    OnDestroy {
      bridge?.closeAll()
      bridge = null
    }

    AsyncFunction("createClient") Coroutine { optionsJson: String ->
      call { it.createClient(optionsJson) }
    }

    AsyncFunction("closeClient") Coroutine { clientId: String ->
      call { it.closeClient(clientId) }
    }

    // Not a contract method: JS calls it once per JS context to close clients of a previous context.
    AsyncFunction("closeAll") {
      bridge?.closeAll()
    }

    AsyncFunction("connect") Coroutine { clientId: String ->
      call { it.connect(clientId) }
    }

    AsyncFunction("disconnect") Coroutine { clientId: String, permanent: Boolean ->
      call { it.disconnect(clientId, permanent) }
    }

    AsyncFunction("getConnectionState") Coroutine { clientId: String ->
      call { it.getConnectionState(clientId) }
    }

    AsyncFunction("requestToken") Coroutine { clientId: String, requestJson: String ->
      call { it.requestToken(clientId, requestJson) }
    }

    AsyncFunction("setToken") Coroutine { clientId: String, token: String? ->
      call { it.setToken(clientId, token) }
    }

    AsyncFunction("execute") Coroutine { clientId: String, requestId: String, method: String, paramsJson: String? ->
      call { it.execute(clientId, requestId, method, paramsJson) }
    }

    AsyncFunction("cancel") Coroutine { clientId: String, requestId: String ->
      call { it.cancel(clientId, requestId) }
    }

    AsyncFunction("subscribe") Coroutine { clientId: String, patterns: List<String> ->
      call { it.subscribe(clientId, patterns) }
    }

    AsyncFunction("unsubscribe") Coroutine { clientId: String, patterns: List<String> ->
      call { it.unsubscribe(clientId, patterns) }
    }

    AsyncFunction("authRequirement") Coroutine { clientId: String, name: String, target: String ->
      call { it.authRequirement(clientId, name, target) }
    }
  }
}

private const val TAG = "HalClientModule"
