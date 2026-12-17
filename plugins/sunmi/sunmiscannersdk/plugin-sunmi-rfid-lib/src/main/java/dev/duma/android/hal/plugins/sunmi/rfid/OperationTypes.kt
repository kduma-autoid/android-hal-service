package dev.duma.android.hal.plugins.sunmi.rfid

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetScanModelOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("available", "Available.", Shape(Kind.BOOLEAN)),
        Field("modelId", "Model id.", Shape(Kind.INTEGER)),
        Field("model", "Reader model identifier.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object InventoryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btRepeat", "Bt repeat.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object InventoryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object RealTimeInventoryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btRepeat", "Bt repeat.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object RealTimeInventoryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object CustomizedSessionTargetInventoryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btSession", "Bt session.", Shape(Kind.INTEGER)),
        Field("btTarget", "Bt target.", Shape(Kind.INTEGER)),
        Field("btSL", "Bt sl.", Shape(Kind.INTEGER)),
        Field("btPhase", "Bt phase.", Shape(Kind.INTEGER)),
        Field("btPowerSave", "Bt power save.", Shape(Kind.INTEGER)),
        Field("btRepeat", "Bt repeat.", Shape(Kind.INTEGER))
    ))
}

internal object CustomizedSessionTargetInventoryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object FastSwitchAntInventoryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btA", "Bt a.", Shape(Kind.INTEGER)),
        Field("btStayA", "Bt stay a.", Shape(Kind.INTEGER)),
        Field("btB", "Bt b.", Shape(Kind.INTEGER)),
        Field("btStayB", "Bt stay b.", Shape(Kind.INTEGER)),
        Field("btC", "Bt c.", Shape(Kind.INTEGER)),
        Field("btStayC", "Bt stay c.", Shape(Kind.INTEGER)),
        Field("btD", "Bt d.", Shape(Kind.INTEGER)),
        Field("btStayD", "Bt stay d.", Shape(Kind.INTEGER)),
        Field("btInterval", "Bt interval.", Shape(Kind.INTEGER)),
        Field("btRepeat", "Bt repeat.", Shape(Kind.INTEGER))
    ))
}

internal object FastSwitchAntInventoryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object RealTimeInventoryWithTidInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("scanTime", "Scan time.", Shape(Kind.INTEGER)),
        Field("btTidLen", "Bt tid len.", Shape(Kind.INTEGER)),
        Field("btTarget", "Bt target.", Shape(Kind.INTEGER)),
        Field("btScan", "Bt scan.", Shape(Kind.INTEGER)),
        Field("btAryEpc", "Bt ary epc.", Shape(Kind.STRING), required = false)
    ))
}

internal object RealTimeInventoryWithTidOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object Iso180006BInventoryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object GetInventoryBufferOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object GetAndResetInventoryBufferOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Device status.", Shape(Kind.STRING))
    ))
}

internal object ReadTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btMemBank", "Bt mem bank.", Shape(Kind.INTEGER)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER)),
        Field("btWordCnt", "Bt word cnt.", Shape(Kind.INTEGER)),
        Field("btAryPassWord", "Bt ary pass word.", Shape(Kind.STRING))
    ))
}

internal object WriteTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryPassWord", "Bt ary pass word.", Shape(Kind.STRING)),
        Field("btMemBank", "Bt mem bank.", Shape(Kind.INTEGER)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER)),
        Field("btWordCnt", "Bt word cnt.", Shape(Kind.INTEGER)),
        Field("btAryData", "Bt ary data.", Shape(Kind.STRING))
    ))
}

internal object LockTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryPassWord", "Bt ary pass word.", Shape(Kind.STRING)),
        Field("btMemBank", "Bt mem bank.", Shape(Kind.INTEGER)),
        Field("btLockType", "Bt lock type.", Shape(Kind.INTEGER))
    ))
}

internal object KillTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryPassWord", "Bt ary pass word.", Shape(Kind.STRING))
    ))
}

internal object SetAccessEpcMatchInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryEpc", "Bt ary epc.", Shape(Kind.STRING))
    ))
}

internal object SetImpinjFastTidInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("blnOpen", "Bln open.", Shape(Kind.BOOLEAN)),
        Field("blnSave", "Bln save.", Shape(Kind.BOOLEAN))
    ))
}

internal object Iso180006BReadTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryUID", "Bt ary uid.", Shape(Kind.STRING)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER)),
        Field("btWordCnt", "Bt word cnt.", Shape(Kind.INTEGER))
    ))
}

internal object Iso180006BWriteTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryUID", "Bt ary uid.", Shape(Kind.STRING)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER)),
        Field("btWordCnt", "Bt word cnt.", Shape(Kind.INTEGER)),
        Field("btAryBuffer", "Bt ary buffer.", Shape(Kind.STRING))
    ))
}

internal object Iso180006BLockTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryUID", "Bt ary uid.", Shape(Kind.STRING)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER))
    ))
}

internal object Iso180006BQueryLockTagInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryUID", "Bt ary uid.", Shape(Kind.STRING)),
        Field("btWordAdd", "Bt word add.", Shape(Kind.INTEGER))
    ))
}

internal object SetWorkAntennaInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAntId", "Bt ant id.", Shape(Kind.INTEGER))
    ))
}

internal object SetOutputAllPowerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btOutputPower", "Bt output power.", Shape(Kind.INTEGER))
    ))
}

internal object SetOutputPowerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btPower1", "Bt power1.", Shape(Kind.INTEGER)),
        Field("btPower2", "Bt power2.", Shape(Kind.INTEGER)),
        Field("btPower3", "Bt power3.", Shape(Kind.INTEGER)),
        Field("btPower4", "Bt power4.", Shape(Kind.INTEGER))
    ))
}

internal object SetTemporaryOutputPowerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btOutputPower", "Bt output power.", Shape(Kind.INTEGER))
    ))
}

internal object SetFrequencyRegionInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btRegion", "Bt region.", Shape(Kind.INTEGER)),
        Field("btStart", "Bt start.", Shape(Kind.INTEGER)),
        Field("btEnd", "Bt end.", Shape(Kind.INTEGER))
    ))
}

internal object SetUserDefineFrequencyInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btQuantity", "Bt quantity.", Shape(Kind.INTEGER)),
        Field("btFreqInterval", "Bt freq interval.", Shape(Kind.INTEGER)),
        Field("nStartFreq", "N start freq.", Shape(Kind.INTEGER))
    ))
}

internal object SetBeeperModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btMode", "Bt mode.", Shape(Kind.INTEGER))
    ))
}

internal object SetRfLinkProfileInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btProfile", "Bt profile.", Shape(Kind.INTEGER))
    ))
}

internal object GetRfPortReturnLossInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btFreq", "Bt freq.", Shape(Kind.INTEGER))
    ))
}

internal object SetAntConnectionDetectorInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btPower", "Bt power.", Shape(Kind.INTEGER))
    ))
}

internal object SetReaderIdentifierInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAryIdentifier", "Bt ary identifier.", Shape(Kind.STRING))
    ))
}

internal object GetReaderCustomSNInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btMode", "Bt mode.", Shape(Kind.INTEGER))
    ))
}

internal object WriteGpioValueInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btPort", "Bt port.", Shape(Kind.INTEGER)),
        Field("btValue", "Bt value.", Shape(Kind.INTEGER))
    ))
}

internal object SetReaderAddressInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btAddress", "Bt address.", Shape(Kind.INTEGER))
    ))
}

internal object SetTagMaskInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btMaskId", "Bt mask id.", Shape(Kind.INTEGER)),
        Field("btTarget", "Bt target.", Shape(Kind.INTEGER)),
        Field("btAction", "Bt action.", Shape(Kind.INTEGER)),
        Field("btMembank", "Bt membank.", Shape(Kind.INTEGER)),
        Field("btStartAdd", "Bt start add.", Shape(Kind.INTEGER)),
        Field("btMaskLen", "Bt mask len.", Shape(Kind.INTEGER)),
        Field("btAryMaskData", "Bt ary mask data.", Shape(Kind.STRING))
    ))
}

internal object ClearTagMaskInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("btMaskId", "Bt mask id.", Shape(Kind.INTEGER))
    ))
}

internal object SetImpinjSaveTagFocusInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("blnOpen", "Bln open.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetPowerDownInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("nIdleTime", "N idle time.", Shape(Kind.INTEGER)),
        Field("btUnit", "Bt unit.", Shape(Kind.INTEGER))
    ))
}

internal object TagFoundPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("isNew", "Is new.", Shape(Kind.BOOLEAN)),
        Field("epc", "Epc.", Shape(Kind.STRING), required = false),
        Field("pc", "Pc.", Shape(Kind.STRING), required = false),
        Field("rssi", "Rssi.", Shape(Kind.STRING), required = false),
        Field("readCount", "Read count.", Shape(Kind.INTEGER), required = false),
        Field("time", "Time.", Shape(Kind.INTEGER), required = false),
        Field("antId", "Ant id.", Shape(Kind.INTEGER), required = false),
        Field("crc", "Crc.", Shape(Kind.STRING), required = false),
        Field("tid", "Tid.", Shape(Kind.STRING), required = false),
        Field("freq", "Freq.", Shape(Kind.STRING), required = false),
        Field("uid", "Uid.", Shape(Kind.STRING), required = false),
        Field("ant1Count", "Ant1count.", Shape(Kind.INTEGER), required = false),
        Field("ant2Count", "Ant2count.", Shape(Kind.INTEGER), required = false),
        Field("ant3Count", "Ant3count.", Shape(Kind.INTEGER), required = false),
        Field("ant4Count", "Ant4count.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object OperationErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("errorCode", "Error code.", Shape(Kind.INTEGER)),
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object DeviceNotFoundPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object DeviceDisconnectedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object BatteryLowPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("batteryPercent", "Battery percent.", Shape(Kind.INTEGER))
    ))
}

internal object DeviceOpenedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object DeviceClosedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object DeviceConnectedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object DeviceDisconnectedBroadcastPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object ReaderBootPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("message", "Message.", Shape(Kind.STRING))
    ))
}

internal object SerialNumberPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("sn", "Sn.", Shape(Kind.STRING))
    ))
}

internal object CustomSerialNumberPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("customSn", "Custom sn.", Shape(Kind.STRING))
    ))
}

internal object FirmwareVersionBroadcastPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("firmwareVersion", "Firmware version.", Shape(Kind.STRING))
    ))
}

internal object BatteryVoltageBroadcastPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("batteryVoltage", "Battery voltage.", Shape(Kind.INTEGER))
    ))
}

internal object BatteryPercentBroadcastPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("batteryPercent", "Battery percent.", Shape(Kind.INTEGER))
    ))
}

internal object BatteryChargingPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("charging", "Charging.", Shape(Kind.BOOLEAN))
    ))
}

internal object BatteryChargingNumTimesPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("numTimes", "Num times.", Shape(Kind.INTEGER))
    ))
}

internal object RfidResponse : ShapeProvider {
    override fun shape() = Shape(model = "RfidResponse")
    val models = mapOf("RfidResponse" to Shape(fields = listOf(
        Field("dataCount", "Data count.", Shape(Kind.INTEGER), required = false),
        Field("count", "Count.", Shape(Kind.INTEGER), required = false),
        Field("readRate", "Read rate.", Shape(Kind.INTEGER), required = false),
        Field("commandDuration", "Command duration.", Shape(Kind.INTEGER), required = false),
        Field("startTime", "Start time.", Shape(Kind.INTEGER), required = false),
        Field("endTime", "End time.", Shape(Kind.INTEGER), required = false),
        Field("pc", "Pc.", Shape(Kind.STRING), required = false),
        Field("epc", "Epc.", Shape(Kind.STRING), required = false),
        Field("crc", "Crc.", Shape(Kind.STRING), required = false),
        Field("tid", "Tid.", Shape(Kind.STRING), required = false),
        Field("data", "Data.", Shape(Kind.STRING), required = false),
        Field("dataLen", "Data len.", Shape(Kind.INTEGER), required = false),
        Field("epcFilter", "Epc filter.", Shape(Kind.STRING), required = false),
        Field("readCount", "Read count.", Shape(Kind.INTEGER), required = false),
        Field("rssi", "Rssi.", Shape(Kind.STRING), required = false),
        Field("uid", "Uid.", Shape(Kind.STRING), required = false),
        Field("antId", "Ant id.", Shape(Kind.INTEGER), required = false),
        Field("fastTidStatus", "Fast tid status.", Shape(Kind.INTEGER), required = false),
        Field("lockStatus", "Lock status.", Shape(Kind.INTEGER), required = false),
        Field("workAntenna", "Work antenna.", Shape(Kind.INTEGER), required = false),
        Field("outputPower", "Output power.", Shape(Kind.STRING), required = false),
        Field("frequencyRegion", "Frequency region.", Shape(Kind.INTEGER), required = false),
        Field("frequencyStart", "Frequency start.", Shape(Kind.INTEGER), required = false),
        Field("frequencyEnd", "Frequency end.", Shape(Kind.INTEGER), required = false),
        Field("userDefineChannelQuantity", "User define channel quantity.", Shape(Kind.INTEGER), required = false),
        Field("userDefineStartFrequency", "User define start frequency.", Shape(Kind.INTEGER), required = false),
        Field("userDefineFrequencyInterval", "User define frequency interval.", Shape(Kind.INTEGER), required = false),
        Field("plusMinus", "Plus minus.", Shape(Kind.INTEGER), required = false),
        Field("temperature", "Temperature.", Shape(Kind.INTEGER), required = false),
        Field("gpio1", "Gpio1.", Shape(Kind.INTEGER), required = false),
        Field("gpio2", "Gpio2.", Shape(Kind.INTEGER), required = false),
        Field("antConnectionDetector", "Ant connection detector.", Shape(Kind.INTEGER), required = false),
        Field("readerIdentifier", "Reader identifier.", Shape(Kind.STRING), required = false),
        Field("rfLinkProfile", "Rf link profile.", Shape(Kind.INTEGER), required = false),
        Field("rfPortReturnLoss", "Rf port return loss.", Shape(Kind.INTEGER), required = false),
        Field("beepMode", "Beep mode.", Shape(Kind.INTEGER), required = false),
        Field("scanType", "Scan type.", Shape(Kind.INTEGER), required = false),
        Field("sn", "Sn.", Shape(Kind.STRING), required = false),
        Field("firmwareVersion", "Firmware version.", Shape(Kind.STRING), required = false),
        Field("firmwareMainVersion", "Firmware main version.", Shape(Kind.STRING), required = false),
        Field("firmwareMinVersion", "Firmware min version.", Shape(Kind.STRING), required = false),
        Field("batteryVoltage", "Battery voltage.", Shape(Kind.STRING), required = false),
        Field("batteryRemainingPercent", "Battery remaining percent.", Shape(Kind.STRING), required = false),
        Field("batteryCharging", "Battery charging.", Shape(Kind.STRING), required = false),
        Field("batteryChargingNumTimes", "Battery charging num times.", Shape(Kind.STRING), required = false),
        Field("id", "Id.", Shape(Kind.INTEGER), required = false),
        Field("target", "Target.", Shape(Kind.INTEGER), required = false),
        Field("action", "Action.", Shape(Kind.INTEGER), required = false),
        Field("membank", "Membank.", Shape(Kind.INTEGER), required = false),
        Field("startAddress", "Start address.", Shape(Kind.INTEGER), required = false),
        Field("length", "Length.", Shape(Kind.INTEGER), required = false),
        Field("value", "Value.", Shape(Kind.STRING), required = false),
    )))
}
