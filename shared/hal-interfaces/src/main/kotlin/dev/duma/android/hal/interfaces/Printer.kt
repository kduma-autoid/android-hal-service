package dev.duma.android.hal.interfaces

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

val printer = Contract(
    "printer", "Printer", "Raw ESC/POS, TSPL and ZPL printing, images and paper cutting on whichever printer is available.", 1,
    isInterface = true,
    features = mapOf(
        "escpos" to "Supports raw ESC/POS command bytes.",
        "tspl" to "Supports raw TSPL command bytes.",
        "zpl" to "Supports raw ZPL command bytes.",
        "image" to "Supports bitmap/image printing.",
        "cut" to "Supports cutting the paper."
    ),
    methods = listOf(
        Command("printer.printEscPos", "Sends raw ESC/POS command bytes (base64) to the printer. Only on providers advertising the 'escpos' feature.", "printer",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"data\":\"G0A=\"}").jsonObject,
                Json.parseToJsonElement("{}"))),
            inputs = Shape(fields = listOf(
                Field("data", "Base64 encoded printer commands.", Shape(Kind.STRING))
            )),
            outputs = Shape(), feature = "escpos"),
        Command("printer.printTspl", "Sends raw TSPL command bytes (base64) to the printer. Only on providers advertising the 'tspl' feature.", "printer",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"data\":\"U0laRSA0LDM=\"}").jsonObject,
                Json.parseToJsonElement("{}"))),
            inputs = Shape(fields = listOf(
                Field("data", "Base64 encoded printer commands.", Shape(Kind.STRING))
            )),
            outputs = Shape(), feature = "tspl"),
        Command("printer.printZpl", "Sends raw ZPL command bytes (base64) to the printer. Only on providers advertising the 'zpl' feature.", "printer",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"data\":\"XlhBXlha\"}").jsonObject,
                Json.parseToJsonElement("{}"))),
            inputs = Shape(fields = listOf(
                Field("data", "Base64 encoded printer commands.", Shape(Kind.STRING))
            )),
            outputs = Shape(), feature = "zpl"),
        Command("printer.printImage", "Prints a bitmap (base64 PNG/JPEG) with optional style. Only on providers advertising the 'image' feature.", "printer",
            listOf(CommandExample("Example", Json.parseToJsonElement("{\"bitmap\":\"iVBORw0KGgo=\",\"style\":{\"algorithm\":\"BINARIZATION\",\"value\":200}}").jsonObject,
                Json.parseToJsonElement("{}"))),
            inputs = Shape(fields = listOf(
                Field("bitmap", "Base64 encoded PNG or JPEG.", Shape(Kind.STRING)),
                Field("style", "Image rendering options.", Shape(fields = listOf(
                    Field("algorithm", "Bitmap conversion algorithm.", Shape(Kind.STRING), required = false),
                    Field("value", "Bitmap conversion threshold.", Shape(Kind.NUMBER), required = false)
                ), open = true), required = false)
            )),
            outputs = Shape(), feature = "image"),
        Command("printer.cut", "Cuts the paper. On providers whose hardware only supports a combined feed+cut, this feeds and cuts. Only on providers advertising the 'cut' feature.", "printer",
            listOf(CommandExample("Example", Json.parseToJsonElement("{}").jsonObject,
                Json.parseToJsonElement("{}"))),
            inputs = Shape(),
            outputs = Shape(), feature = "cut")
    ),
)
