package dev.duma.android.hal.client.contract;

import dev.duma.android.hal.client.contract.HalPayload;
import dev.duma.android.hal.client.contract.HalResponse;

/** Service-to-client channel of a session. The receiver owns (and must close) unparcelled payloads. */
oneway interface IHalCallback {
    void onResult(long requestId, in HalResponse response);
    void onEvent(String name, in HalPayload data, String source);
    void onSessionInvalidated(String reason);
}
