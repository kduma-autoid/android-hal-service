package dev.duma.android.hal.contract;

oneway interface IPermissionResult {
    void complete(String state);
}
