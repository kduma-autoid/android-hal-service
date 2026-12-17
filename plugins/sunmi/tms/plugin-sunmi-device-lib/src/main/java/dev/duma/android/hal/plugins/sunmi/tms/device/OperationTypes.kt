package dev.duma.android.hal.plugins.sunmi.tms.device

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object DeviceInfoGetSerialNoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device serial number", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetModelOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device model", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetManufactureOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device manufacturer name", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetBrandOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device brand", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetAndroidOSVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Android OS version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetAndroidKernelVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Android kernel version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetROMVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets ROM version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetFirmwareVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets firmware version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetHardwareVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets hardware version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetSDKVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Android SDK version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetSunmiOsVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Sunmi OS version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetSystemBuildDisplayIdOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets system build DisplayId", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetMemoryOccupationOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets used system memory in bytes", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceInfoGetMacOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Wi-Fi MAC address (Wi-Fi must be on)", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetDeviceBluetoothMacAddressOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets Bluetooth MAC address (BT must be connected)", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetIpAddressesOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device IP addresses", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetIMEIOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets IMEI (slot 1)", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetIMSIOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets IMSI (preferred SIM)", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoIsFinancialDeviceOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if device is financial-certified", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoIsInnerScannerSupportedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if built-in scanner is supported", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoIsInnerPrinterSupportedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if built-in printer is supported", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoGetGmsFlagOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if device has GMS (Google Mobile Services)", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoGetIMEIBySlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceInfoGetIMEIBySlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets IMEI for specific SIM slot", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetIMSIBySlotIndexInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceInfoGetIMSIBySlotIndexOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets IMSI for specific SIM slot", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetFullICCIDInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("slotIndex", "Slot index.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceInfoGetFullICCIDOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets full ICCID for SIM slot", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetSystemPropertyInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("key", "Key.", Shape(Kind.STRING))
    ))
}

internal object DeviceInfoGetSystemPropertyOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets system property by key", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoVerifyCrpInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filePath", "File path.", Shape(Kind.STRING))
    ))
}

internal object DeviceInfoVerifyCrpOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Verifies CRP package. Blocking operation.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoInstallCrpInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filePath", "File path.", Shape(Kind.STRING))
    ))
}

internal object DeviceInfoInstallCrpOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Installs CRP package. Blocking operation.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceInfoGetCrpTypeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filePath", "File path.", Shape(Kind.STRING))
    ))
}

internal object DeviceInfoGetCrpTypeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets CRP type (0=custom, 1=general)", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceInfoGetCrpVersionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("crpType", "Crp type.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceInfoGetCrpVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets installed CRP version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetPciHardwareVersionOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the PCI hardware version", Shape(Kind.STRING), required = false)
    ))
}

internal object DeviceInfoGetBatteryInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets detailed battery information (level, status, capacity, health, cycle count, etc.)", Shape(fields = listOf(
            Field("batteryLevel", "Battery level.", Shape(Kind.INTEGER)),
            Field("batteryStatus", "Battery status.", Shape(Kind.INTEGER)),
            Field("batteryHealth", "Battery health.", Shape(Kind.INTEGER)),
            Field("batteryCycleCount", "Battery cycle count.", Shape(Kind.INTEGER)),
            Field("isSupportBattery", "Is support battery.", Shape(Kind.INTEGER))
        )), required = false)
    ))
}

internal object DeviceManagerSetSystemTimeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("second", "Second.", Shape(Kind.INTEGER)),
        Field("minute", "Minute.", Shape(Kind.INTEGER)),
        Field("hour", "Hour.", Shape(Kind.INTEGER)),
        Field("day", "Day.", Shape(Kind.INTEGER)),
        Field("month", "Month.", Shape(Kind.INTEGER)),
        Field("year", "Year.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerSetTimeZoneInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeZone", "Time zone.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerSetBootAnimationInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filePath", "File path.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerEnableBluetoothInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerSwitchBTModuleEnableInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerIsBTModuleEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks if Bluetooth module is enabled in settings", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceManagerSetCustomKeyFunctionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("key", "Key.", Shape(Kind.STRING)),
        Field("type", "Type.", Shape(Kind.STRING)),
        Field("value", "Value.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerSetPowerButtonEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerIsPowerButtonEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Checks power button short-press state", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceManagerSetWallpaperInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("filePath", "File path.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerSetScreenBrightnessInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("value", "Value.", Shape(Kind.NUMBER))
    ))
}

internal object DeviceManagerGetScreenBrightnessOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets current screen brightness value", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerSetScreenTimeoutInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeout", "Operation timeout.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerSetBrightnessModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerGetMinimumScreenBrightnessSettingOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets minimum settable screen brightness", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerGetMaximumScreenBrightnessSettingOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets maximum settable screen brightness", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerSetDeviceOwnerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("packageName", "Android application package name.", Shape(Kind.STRING)),
        Field("classFullPathName", "Class full path name.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerEnableAutoTimeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerEnableAutoTimeZoneInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerEnableLocationInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerSet24HourInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("is24Hour", "Is24hour.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerSetAirplaneModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("open", "Open.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerSetPhysicKeyEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerGetPhysicKeyEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerGetPhysicKeyEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets physical key availability (type: 0=Fn, 1=*)", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object DeviceManagerEnableGPSInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("isEnable", "Is enable.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerEnableWIFIInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("isEnable", "Is enable.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerEnableNFCInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable this option.", Shape(Kind.BOOLEAN))
    ))
}

internal object DeviceManagerGetDeviceDockStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the device dock/cradle status", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerGetDefaultUsbModeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the default USB mode", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerSetDefaultUsbModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerSetDefaultUsbModeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Sets the default USB mode", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerSupportsBuiltinLedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Reports built-in RGB LED support (CPad). status: supported | unsupported | invalid_rom | no_service | <code>", Shape(Kind.BOOLEAN), required = false),
        Field("status", "Status.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerGetNfcReaderCardemulationStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets the NFC reader card-emulation status", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerSetNfcReaderCardemulationStatusInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Status.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceManagerSetNfcReaderCardemulationStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Sets the NFC reader card-emulation status", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerDeleteTTSVoicePackageCacheInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("names", "Names.", Shape(Kind.ARRAY, items = Shape(Kind.STRING)))
    ))
}

internal object DeviceManagerDeleteTTSVoicePackageCacheOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Deletes cached TTS voice packages by name", Shape(Kind.INTEGER), required = false)
    ))
}

internal object DeviceManagerInstallTTSVoicePackageInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER)),
        Field("path", "Path.", Shape(Kind.STRING))
    ))
}

internal object DeviceManagerInstallTTSVoicePackageOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Installs a TTS voice package. Async — resolves with the result Bundle.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGetGPSLocationOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets cached GPS location", Shape(fields = listOf(
            Field("longitude", "Longitude.", Shape(Kind.STRING)),
            Field("latitude", "Latitude.", Shape(Kind.STRING)),
            Field("altitude", "Altitude.", Shape(Kind.STRING)),
            Field("speed", "Speed.", Shape(Kind.STRING)),
            Field("bearing", "Bearing.", Shape(Kind.STRING))
        )), required = false)
    ))
}

internal object RuntimeGetGPSLocationWithTimeoutInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeout", "Operation timeout.", Shape(Kind.INTEGER))
    ))
}

internal object RuntimeGetNetworkLocationWithTimeoutInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("timeout", "Operation timeout.", Shape(Kind.INTEGER))
    ))
}

internal object RuntimeGetBatteryCapacityOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets battery level percentage string", Shape(Kind.STRING), required = false)
    ))
}

internal object RuntimeGetRamTotalSizeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets total RAM in bytes", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGetRamUsedSizeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets used RAM in bytes", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGetRomTotalSizeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets total storage capacity in bytes", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGetRomUsedSizeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets used storage capacity in bytes", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGetCpuUsageOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets CPU usage percentage", Shape(Kind.NUMBER), required = false)
    ))
}

internal object RuntimeGetTurnOnMillsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Gets device boot time in milliseconds", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RuntimeGpsLocationChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("longitude", "Longitude.", Shape(Kind.STRING)),
        Field("latitude", "Latitude.", Shape(Kind.STRING)),
        Field("altitude", "Altitude.", Shape(Kind.STRING)),
        Field("speed", "Speed.", Shape(Kind.STRING)),
        Field("bearing", "Bearing.", Shape(Kind.STRING))
    ))
}

internal object RuntimeNetworkLocationChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("longitude", "Longitude.", Shape(Kind.STRING)),
        Field("latitude", "Latitude.", Shape(Kind.STRING)),
        Field("altitude", "Altitude.", Shape(Kind.STRING)),
        Field("speed", "Speed.", Shape(Kind.STRING)),
        Field("bearing", "Bearing.", Shape(Kind.STRING))
    ))
}
