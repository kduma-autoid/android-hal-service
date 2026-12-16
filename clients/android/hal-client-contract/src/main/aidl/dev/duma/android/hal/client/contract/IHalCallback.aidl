package dev.duma.android.hal.client.contract;

import dev.duma.android.hal.client.contract.HalPayload;
import dev.duma.android.hal.client.contract.HalResponse;

/** Service-to-client channel of a session. The receiver owns (and must close) unparcelled payloads. */
oneway interface IHalCallback {
    void onResult(long requestId, in HalResponse response);
    /**
     * [source] is the logical plugin id; [sourceId] and [buildVersionCode] identify the implementation that emitted
     * the event (the active candidate at emit time). null / 0 mean unknown (no plugin emitted it, or a legacy source).
     */
    void onEvent(String name, in HalPayload data, String source, String sourceId, long buildVersionCode);
    void onSessionInvalidated(String reason);
}
