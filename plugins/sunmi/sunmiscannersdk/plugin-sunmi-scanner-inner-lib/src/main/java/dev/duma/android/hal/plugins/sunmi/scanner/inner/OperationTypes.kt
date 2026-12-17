package dev.duma.android.hal.plugins.sunmi.scanner.inner

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object TriggerOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("status", "Status.", Shape(Kind.STRING))
    ))
}

internal object SendCommandInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("command", "Command.", Shape(Kind.STRING))
    ))
}

internal object SendQueryInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("query", "Query.", Shape(Kind.STRING))
    ))
}

internal object SendQueryOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.STRING)),
        Field("data", "Decoded data.", Shape())
    ))
}

internal object SendKeyEventInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("action", "Action.", Shape(Kind.INTEGER), required = false),
        Field("keyCode", "Key code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object IsServiceConnectedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("connected", "Connected.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetScannerModelOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("id", "Id.", Shape(Kind.INTEGER)),
        Field("name", "Name.", Shape(Kind.STRING))
    ))
}

internal object SetScannerModelInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("model", "Model.", Shape(Kind.INTEGER, nullable = true))
    ))
}

internal object GetOutputTypeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER)),
        Field("interval", "Interval.", Shape(Kind.INTEGER)),
        Field("tab", "Tab.", Shape(Kind.BOOLEAN)),
        Field("enter", "Enter.", Shape(Kind.BOOLEAN)),
        Field("space", "Space.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetOutputTypeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER)),
        Field("enter", "Enter.", Shape(Kind.BOOLEAN), required = false),
        Field("tab", "Tab.", Shape(Kind.BOOLEAN), required = false),
        Field("asEvent", "As event.", Shape(Kind.BOOLEAN), required = false),
        Field("space", "Space.", Shape(Kind.BOOLEAN), required = false),
        Field("interval", "Interval.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object GetOutputEncodingCodeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("encoding", "Encoding.", Shape(Kind.INTEGER))
    ))
}

internal object SetOutputEncodingCodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("encoding", "Encoding.", Shape(Kind.INTEGER))
    ))
}

internal object GetScanResultCodeIDOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER))
    ))
}

internal object SetScanResultCodeIDInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("type", "Type.", Shape(Kind.INTEGER))
    ))
}

internal object IsOutputBroadcastEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetOutputBroadcastEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetBroadcastConfigurationOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("action", "Action.", Shape(Kind.STRING)),
        Field("dataKey", "Data key.", Shape(Kind.STRING)),
        Field("byteKey", "Byte key.", Shape(Kind.STRING))
    ))
}

internal object SetBroadcastConfigurationInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("action", "Action.", Shape(Kind.STRING), required = false),
        Field("dataKey", "Data key.", Shape(Kind.STRING), required = false),
        Field("byteKey", "Byte key.", Shape(Kind.STRING), required = false),
        Field("startAction", "Start action.", Shape(Kind.STRING), required = false),
        Field("endAction", "End action.", Shape(Kind.STRING), required = false)
    ))
}

internal object GetTriggerMethodOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER)),
        Field("timeout", "Timeout.", Shape(Kind.INTEGER)),
        Field("sleep", "Sleep.", Shape(Kind.INTEGER))
    ))
}

internal object SetTriggerMethodInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER)),
        Field("timeout", "Timeout.", Shape(Kind.INTEGER), required = false),
        Field("sleep", "Sleep.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object SetTriggerInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object IsBeepOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN, nullable = true))
    ))
}

internal object SetBeepInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsVibrateOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetVibrateInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsFlashOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetFlashInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetCenterFlagScanOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER))
    ))
}

internal object SetCenterFlagScanInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("mode", "Mode.", Shape(Kind.INTEGER))
    ))
}

internal object GetSceneOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("scene", "Scene.", Shape(Kind.INTEGER))
    ))
}

internal object SetSceneInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("scene", "Scene.", Shape(Kind.INTEGER))
    ))
}

internal object SwitchSpecialSceneInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("scene", "Scene.", Shape(Kind.INTEGER))
    ))
}

internal object IsVirtualFloatingScanButtonOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetVirtualFloatingScanButtonInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetPrefixOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("content", "Content.", Shape(Kind.STRING))
    ))
}

internal object SetPrefixInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("content", "Content.", Shape(Kind.STRING), required = false)
    ))
}

internal object GetSuffixOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("content", "Content.", Shape(Kind.STRING))
    ))
}

internal object SetSuffixInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("content", "Content.", Shape(Kind.STRING), required = false)
    ))
}

internal object GetPrefixCharactersRemovedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("length", "Length.", Shape(Kind.INTEGER))
    ))
}

internal object SetPrefixCharactersRemovedInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("length", "Length.", Shape(Kind.INTEGER))
    ))
}

internal object GetSuffixCharactersRemovedOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("length", "Length.", Shape(Kind.INTEGER))
    ))
}

internal object SetSuffixCharactersRemovedInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("length", "Length.", Shape(Kind.INTEGER))
    ))
}

internal object IsRemoveGroupSeparatorOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetRemoveGroupSeparatorInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object IsAdvancedFormatEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetAdvancedFormatEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetAdvancedFormatsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("formats", "Formats.", Shape(Kind.MAP, items = Shape(Kind.STRING)))
    ))
}

internal object SetAdvancedFormatsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("formats", "Formats.", Shape(Kind.MAP, items = Shape(Kind.STRING)))
    ))
}

internal object AddAdvancedFormatInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("search", "Search.", Shape(Kind.STRING)),
        Field("replacement", "Replacement.", Shape(Kind.STRING))
    ))
}

internal object RemoveAdvancedFormatInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("search", "Search.", Shape(Kind.STRING))
    ))
}

internal object GetBarcodesListOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("barcodes", "Barcodes.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("name", "Name.", Shape(Kind.STRING)),
                Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
            ))))
    ))
}

internal object GetBarcodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING))
    ))
}

internal object GetBarcodeOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING)),
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetBarcodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING)),
        Field("enabled", "Whether the option is enabled.", Shape(Kind.BOOLEAN))
    ))
}

internal object GetBarcodeConfigInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING))
    ))
}

internal object GetBarcodeConfigOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING)),
        Field("minLen", "Min len.", Shape(Kind.INTEGER)),
        Field("maxLen", "Max len.", Shape(Kind.INTEGER))
    ))
}

internal object SetBarcodeConfigInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Name.", Shape(Kind.STRING)),
        Field("minLen", "Min len.", Shape(Kind.INTEGER), required = false),
        Field("maxLen", "Max len.", Shape(Kind.INTEGER), required = false),
        Field("checkCharType", "Check char type.", Shape(Kind.INTEGER), required = false),
        Field("checkCharMode", "Check char mode.", Shape(Kind.INTEGER), required = false),
        Field("isStartEndType", "Is start end type.", Shape(Kind.BOOLEAN), required = false),
        Field("startEndFormat", "Start end format.", Shape(Kind.INTEGER), required = false),
        Field("isExtendCode1", "Is extend code1.", Shape(Kind.BOOLEAN), required = false),
        Field("isExtendCode2", "Is extend code2.", Shape(Kind.BOOLEAN), required = false),
        Field("isSystemCharZero", "Is system char zero.", Shape(Kind.BOOLEAN), required = false),
        Field("isExtendToCode", "Is extend to code.", Shape(Kind.BOOLEAN), required = false),
        Field("doubleCode", "Double code.", Shape(Kind.INTEGER), required = false),
        Field("isMicroCode", "Is micro code.", Shape(Kind.BOOLEAN), required = false),
        Field("inverseCode", "Inverse code.", Shape(Kind.INTEGER), required = false),
        Field("formatCode", "Format code.", Shape(Kind.INTEGER), required = false)
    ))
}

internal object BarcodePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Decoded data.", Shape(Kind.STRING)),
        Field("format", "Decoded barcode format.", Shape(Kind.STRING))
    ))
}

internal object ScanStartPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object ScanStopPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object ServiceConnectedPayload : ShapeProvider {
    override fun shape() = Shape()
}

internal object ServiceDisconnectedPayload : ShapeProvider {
    override fun shape() = Shape()
}
