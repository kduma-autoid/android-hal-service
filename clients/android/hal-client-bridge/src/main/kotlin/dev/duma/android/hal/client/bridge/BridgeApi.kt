package dev.duma.android.hal.client.bridge

/** Receives the bridge-wide events (`halEvent`, `halConnectionState`, ...) as JSON text; see [BridgeContract]. */
fun interface BridgeEventEmitter {
    /**
     * Called from a bridge thread, **serially per bridge client** (events of one client arrive in order;
     * different clients may interleave). Must not block for long. After `closeClient(id)` returned, no event
     * tagged with that id is delivered any more.
     */
    fun emit(eventName: String, payloadJson: String)
}

/** Promise-style completion used by the callback facade (Capacitor's `PluginCall` shape). Exactly one is invoked. */
interface BridgeCallback {
    /** [resultJson] is JSON text, a plain string for string results (`createClient`, `getConnectionState`, `authRequirement`), or null for void. */
    fun resolve(resultJson: String?)

    /** [code] is one of the strings `native-errors.ts` understands (see [BridgeErrors]). */
    fun reject(code: String, message: String)
}

/** A bridge call failed; [code] is the wire code JS maps to an error class (see [BridgeErrors]). */
class BridgeException(val code: String, message: String, cause: Throwable? = null) : Exception(message, cause)
