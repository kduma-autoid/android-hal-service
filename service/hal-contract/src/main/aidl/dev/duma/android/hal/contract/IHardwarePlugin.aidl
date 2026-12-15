package dev.duma.android.hal.contract;

import dev.duma.android.hal.contract.IPluginEventCallback;
import dev.duma.android.hal.contract.IPluginContext;
import dev.duma.android.hal.contract.CommandResult;
import dev.duma.android.hal.client.contract.HalPayload;
import dev.duma.android.hal.client.contract.HalResponse;

interface IHardwarePlugin {
    String getPluginId();
    int getVersion();
    boolean isSupported();
    List<String> getCapabilities();
    CommandResult execute(String method, String jsonParams);
    String getDescriptorJson();
    void registerEventCallback(IPluginEventCallback callback);
    void unregisterEventCallback(IPluginEventCallback callback);
    void initialize(IPluginContext context);

    // Added later — appended so older bundles/services stay compatible (an older bundle answers
    // getSettingsJson with null and ignores onSettingChanged).
    /** JSON array of PluginSetting, or null/"[]" when the plugin declares none. */
    String getSettingsJson();
    void onSettingChanged(String key, boolean value);
    // Appended last to keep the transaction codes above stable for older bundles and hosts.
    String getKeyboardFilterRulesJson();

    // Stage 02: build metadata and contract version. Appended last, like the ones above.
    /** JSON PluginMetadata (pluginId, version, build{versionCode,versionName,artifact}). */
    String getMetadataJson();
    /** AIDL contract version of the bundle (PluginContract.CONTRACT_VERSION); older bundles lack it. */
    int getContractVersion();

    // Contract version 3 (plan 9.4): large data. Params above the inline limit travel through a pipe
    // inside HalPayload and the result comes back as HalResponse (streamed above 64 KiB), so neither
    // direction hits the ~1 MiB transaction buffer. Appended last: older bundles do not have it.
    HalResponse executePayload(String method, in HalPayload params);
}
