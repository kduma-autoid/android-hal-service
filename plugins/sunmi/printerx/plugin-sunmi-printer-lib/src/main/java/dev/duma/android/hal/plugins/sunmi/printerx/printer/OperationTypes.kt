package dev.duma.android.hal.plugins.sunmi.printerx.printer

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object CanvasInitCanvasInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("width", "Width.", Shape(Kind.INTEGER), required = false),
        Field("height", "Height.", Shape(Kind.INTEGER), required = false),
        Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
        Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
        Field("label", "Label.", Shape(Kind.BOOLEAN), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false),
        Field("align", "Align.", Shape(Kind.STRING), required = false),
        Field("renderColor", "Render color.", Shape(Kind.STRING), required = false),
        Field("reverse", "Reverse.", Shape(Kind.BOOLEAN), required = false),
        Field("mirror", "Mirror.", Shape(Kind.BOOLEAN), required = false),
        Field("back", "Back.", Shape(Kind.BOOLEAN), required = false),
        Field("tear", "Tear.", Shape(Kind.BOOLEAN), required = false)
    ))
}

internal object CanvasRenderTextInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("text", "Text to render.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("textSize", "Text size.", Shape(Kind.INTEGER), required = false),
            Field("textWidthRatio", "Text width ratio.", Shape(Kind.INTEGER), required = false),
            Field("textHeightRatio", "Text height ratio.", Shape(Kind.INTEGER), required = false),
            Field("textSpace", "Text space.", Shape(Kind.INTEGER), required = false),
            Field("bold", "Bold.", Shape(Kind.BOOLEAN), required = false),
            Field("underline", "Underline.", Shape(Kind.BOOLEAN), required = false),
            Field("strikethrough", "Strikethrough.", Shape(Kind.BOOLEAN), required = false),
            Field("italics", "Italics.", Shape(Kind.BOOLEAN), required = false),
            Field("invert", "Invert.", Shape(Kind.BOOLEAN), required = false),
            Field("antiColor", "Anti color.", Shape(Kind.BOOLEAN), required = false),
            Field("font", "Font.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false),
            Field("renderColor", "Render color.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasRenderBarCodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("dotWidth", "Dot width.", Shape(Kind.INTEGER), required = false),
            Field("barHeight", "Bar height.", Shape(Kind.INTEGER), required = false),
            Field("readable", "Readable.", Shape(Kind.STRING), required = false),
            Field("symbology", "Symbology.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasRenderQrCodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("dot", "Dot.", Shape(Kind.INTEGER), required = false),
            Field("errorLevel", "Error level.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasRenderBitmapInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("bitmap", "Base64 encoded image.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("algorithm", "Algorithm.", Shape(Kind.STRING), required = false),
            Field("value", "Bitmap conversion threshold.", Shape(Kind.NUMBER), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasRenderAreaInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("shape", "Shape.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("thick", "Thick.", Shape(Kind.INTEGER), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasPrintCanvasInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("count", "Count.", Shape(Kind.INTEGER), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CanvasPrintCanvasOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("resultCode", "Printer result code.", Shape(Kind.INTEGER)),
        Field("message", "Message returned by the printer.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object CommandSendEscCommandInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Base64 encoded command bytes.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object CommandSendTsplCommandInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("data", "Base64 encoded command bytes.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object FilePrintFileInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("path", "File path on the Android device.", Shape(Kind.STRING)),
        Field("copies", "Copies.", Shape(Kind.INTEGER), required = false),
        Field("duplex", "Duplex.", Shape(Kind.STRING), required = false),
        Field("rotate", "Rotate.", Shape(Kind.STRING), required = false),
        Field("collate", "Collate.", Shape(Kind.BOOLEAN), required = false),
        Field("pageStart", "Page start.", Shape(Kind.INTEGER), required = false),
        Field("pageEnd", "Page end.", Shape(Kind.INTEGER), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object FilePrintFileOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("resultCode", "Printer result code.", Shape(Kind.INTEGER)),
        Field("message", "Message returned by the printer.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object FilePrintFileSimpleInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("path", "File path on the Android device.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object FilePrintFileSimpleOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("resultCode", "Printer result code.", Shape(Kind.INTEGER)),
        Field("message", "Message returned by the printer.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object LineInitLineInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("align", "Align.", Shape(Kind.STRING), required = false),
        Field("width", "Width.", Shape(Kind.INTEGER), required = false),
        Field("height", "Height.", Shape(Kind.INTEGER), required = false),
        Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false),
        Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
        Field("renderColor", "Render color.", Shape(Kind.STRING), required = false)
    ))
}

internal object LineAddTextInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("text", "Text to render.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("textSize", "Text size.", Shape(Kind.INTEGER), required = false),
            Field("textWidthRatio", "Text width ratio.", Shape(Kind.INTEGER), required = false),
            Field("textHeightRatio", "Text height ratio.", Shape(Kind.INTEGER), required = false),
            Field("textSpace", "Text space.", Shape(Kind.INTEGER), required = false),
            Field("bold", "Bold.", Shape(Kind.BOOLEAN), required = false),
            Field("underline", "Underline.", Shape(Kind.BOOLEAN), required = false),
            Field("strikethrough", "Strikethrough.", Shape(Kind.BOOLEAN), required = false),
            Field("italics", "Italics.", Shape(Kind.BOOLEAN), required = false),
            Field("invert", "Invert.", Shape(Kind.BOOLEAN), required = false),
            Field("antiColor", "Anti color.", Shape(Kind.BOOLEAN), required = false),
            Field("font", "Font.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false),
            Field("renderColor", "Render color.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintTextInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("text", "Text to render.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("textSize", "Text size.", Shape(Kind.INTEGER), required = false),
            Field("textWidthRatio", "Text width ratio.", Shape(Kind.INTEGER), required = false),
            Field("textHeightRatio", "Text height ratio.", Shape(Kind.INTEGER), required = false),
            Field("textSpace", "Text space.", Shape(Kind.INTEGER), required = false),
            Field("bold", "Bold.", Shape(Kind.BOOLEAN), required = false),
            Field("underline", "Underline.", Shape(Kind.BOOLEAN), required = false),
            Field("strikethrough", "Strikethrough.", Shape(Kind.BOOLEAN), required = false),
            Field("italics", "Italics.", Shape(Kind.BOOLEAN), required = false),
            Field("invert", "Invert.", Shape(Kind.BOOLEAN), required = false),
            Field("antiColor", "Anti color.", Shape(Kind.BOOLEAN), required = false),
            Field("font", "Font.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false),
            Field("renderColor", "Render color.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintTextsInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("texts", "Texts.", Shape(Kind.ARRAY, items = Shape(Kind.STRING))),
        Field("colsWidth", "Cols width.", Shape(Kind.ARRAY, items = Shape(Kind.INTEGER))),
        Field("styles", "Styles.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("textSize", "Text size.", Shape(Kind.INTEGER), required = false),
                Field("textWidthRatio", "Text width ratio.", Shape(Kind.INTEGER), required = false),
                Field("textHeightRatio", "Text height ratio.", Shape(Kind.INTEGER), required = false),
                Field("textSpace", "Text space.", Shape(Kind.INTEGER), required = false),
                Field("bold", "Bold.", Shape(Kind.BOOLEAN), required = false),
                Field("underline", "Underline.", Shape(Kind.BOOLEAN), required = false),
                Field("strikethrough", "Strikethrough.", Shape(Kind.BOOLEAN), required = false),
                Field("italics", "Italics.", Shape(Kind.BOOLEAN), required = false),
                Field("invert", "Invert.", Shape(Kind.BOOLEAN), required = false),
                Field("antiColor", "Anti color.", Shape(Kind.BOOLEAN), required = false),
                Field("font", "Font.", Shape(Kind.STRING), required = false),
                Field("align", "Align.", Shape(Kind.STRING), required = false),
                Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
                Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
                Field("width", "Width.", Shape(Kind.INTEGER), required = false),
                Field("height", "Height.", Shape(Kind.INTEGER), required = false),
                Field("rotate", "Rotate.", Shape(Kind.STRING), required = false),
                Field("renderColor", "Render color.", Shape(Kind.STRING), required = false)
            ))), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintBarCodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("dotWidth", "Dot width.", Shape(Kind.INTEGER), required = false),
            Field("barHeight", "Bar height.", Shape(Kind.INTEGER), required = false),
            Field("readable", "Readable.", Shape(Kind.STRING), required = false),
            Field("symbology", "Symbology.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintQrCodeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("code", "Code.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("dot", "Dot.", Shape(Kind.INTEGER), required = false),
            Field("errorLevel", "Error level.", Shape(Kind.STRING), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false),
            Field("rotate", "Rotate.", Shape(Kind.STRING), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintBitmapInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("bitmap", "Base64 encoded image.", Shape(Kind.STRING)),
        Field("style", "Rendering style.", Shape(fields = listOf(
            Field("algorithm", "Algorithm.", Shape(Kind.STRING), required = false),
            Field("value", "Bitmap conversion threshold.", Shape(Kind.NUMBER), required = false),
            Field("align", "Align.", Shape(Kind.STRING), required = false),
            Field("posX", "Pos x.", Shape(Kind.INTEGER), required = false),
            Field("posY", "Pos y.", Shape(Kind.INTEGER), required = false),
            Field("width", "Width.", Shape(Kind.INTEGER), required = false),
            Field("height", "Height.", Shape(Kind.INTEGER), required = false)
        ), open = true), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintDividingLineInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("style", "Rendering style.", Shape(Kind.STRING)),
        Field("offset", "Offset.", Shape(Kind.INTEGER), required = false),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LineAutoOutInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LineEnableTransModeInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enable", "Enable.", Shape(Kind.BOOLEAN)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintTransInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object LinePrintTransOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("resultCode", "Printer result code.", Shape(Kind.INTEGER)),
        Field("message", "Message returned by the printer.", Shape(Kind.STRING, nullable = true))
    ))
}

internal object QueryGetStatusInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object QueryGetStatusOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Result.", Shape(Kind.STRING))
    ))
}

internal object QueryGetInfoInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("info", "Info.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object QueryGetInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Result.", Shape(Kind.STRING))
    ))
}

internal object QueryGetParamInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("param", "Param.", Shape(Kind.STRING)),
        Field("printerId", "Printer identifier. Omit to select the default printer.", Shape(Kind.STRING), required = false)
    ))
}

internal object QueryGetParamOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("result", "Result.", Shape(Kind.STRING))
    ))
}

internal object StatusReadyPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusOutOfPaperPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusPaperJamPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusOverheatingPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusMotorOverheatingPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusCoverOpenPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusCoverIncompletePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusCutterErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusCutterRepairedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusBlackLabelNotDetectedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusLabelNotDetectedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusUnknownErrorPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusPaperNotRemovedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusPaperLowPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}

internal object StatusPrinterNotDetectedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("broadcast", "Android printer status broadcast action.", Shape(Kind.STRING))
    ))
}
