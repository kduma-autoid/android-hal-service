package dev.duma.android.hal.contract;

import android.app.PendingIntent;

// Contract 4: HAL -> owning APK, independent of command routing and hardware availability.
interface IPermissionController {
    String getRequirementsJson();
    PendingIntent preparePermission(String permission, String attempt);
    String specialPermissionState(String permission);
    boolean requestUsbPermission(String deviceKey, String attempt);
    void refreshUsbPermission(String deviceKey);
}
