package dev.duma.android.hal.client.contract;

import dev.duma.android.hal.client.contract.IHalCallback;
import dev.duma.android.hal.client.contract.IHalSession;

/**
 * Entry point of the HAL Service client contract (protocol v2). Every [openSession] call creates an
 * independent session (own identity, token, subscriptions, in-flight requests, lifecycle).
 */
interface IHalService {
    /** Returns [HalProtocol.VERSION] of the service. */
    int getProtocolVersion();

    /** Opens a new session; results and events are delivered to [callback]. */
    IHalSession openSession(IHalCallback callback);
}
