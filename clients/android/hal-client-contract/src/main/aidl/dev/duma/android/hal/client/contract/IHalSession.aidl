package dev.duma.android.hal.client.contract;

import dev.duma.android.hal.client.contract.HalPayload;

/**
 * One client session. All calls are one-way; outcomes arrive through IHalCallback.onResult keyed by
 * requestId. Authorization/subscription calls are processed in call order, commands may run concurrently.
 * The sender closes its HalPayload objects after the call returns.
 */
interface IHalSession {
    oneway void requestToken(long requestId, in HalPayload request);
    oneway void authenticate(long requestId, String token);
    oneway void execute(long requestId, String method, in HalPayload params);
    oneway void subscribe(long requestId, in String[] events);
    oneway void unsubscribe(long requestId, in String[] events);
    oneway void cancel(long requestId);
    oneway void close();
}
