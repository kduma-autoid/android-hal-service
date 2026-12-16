package dev.duma.android.hal.transport.core

import android.os.IBinder

/**
 * A transport that is reachable through `Service.onBind` (today: AIDL). HAL Service finds it among the
 * registered transports and returns [binder], instead of reflecting on a private field.
 */
interface BindableTransport {
    /** The binder handed to bound clients. Stable for the lifetime of the transport object. */
    val binder: IBinder
}
