package dev.duma.android.hal.contract;

import dev.duma.android.hal.contract.CommandResult;

import dev.duma.android.hal.contract.IPermissionHost;

interface IPluginContext {
    CommandResult execute(String method, String jsonParams);
    List<String> getAvailableCapabilities();
    boolean hasCapability(String capability);

    // Added later — appended so older bundles/services stay compatible. A bundle calling these on an
    // older hal-service gets the empty reply: a no-op / null.
    void setPluginAvailable(boolean available);
    /** Stored value of one of the plugin's settings as "true"/"false", or null when never changed. */
    String getSetting(String key);

    // Contract version 3 (plan 5.5): the outcome of one initialize, bound to this context (= one initialize
    // generation). Appended last. A provider calls it at most once per initialize; an older hal-service
    // ignores the unknown transaction, an older provider never calls it (HAL then counts the plugin as
    // initialized once IHardwarePlugin.initialize returned).
    /** `success=false`: the plugin could not start (HAL fails over to the next copy); `error` is a short reason. */
    void onInitialized(boolean success, String error);

    // Contract 4. A missing endpoint means the peer predates coordinated permissions.
    IPermissionHost getPermissionHost();
}
