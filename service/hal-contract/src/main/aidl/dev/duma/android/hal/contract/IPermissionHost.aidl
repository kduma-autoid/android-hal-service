package dev.duma.android.hal.contract;

import dev.duma.android.hal.contract.IPermissionResult;

// One host per initialize generation. A result binder identifies one cancellable waiter.
interface IPermissionHost {
    void setPluginAvailability(boolean available, String reason, String message);
    boolean reportUsbPermission(String deviceKey, String state, String attempt);
    void ensureRuntimePermission(String permission, IPermissionResult callback);
    oneway void cancelRuntimePermission(IPermissionResult callback);
}
