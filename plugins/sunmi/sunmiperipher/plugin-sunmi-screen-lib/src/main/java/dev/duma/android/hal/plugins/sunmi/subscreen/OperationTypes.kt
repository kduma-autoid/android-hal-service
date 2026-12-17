package dev.duma.android.hal.plugins.sunmi.subscreen

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetScreensOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("screens", "Screens.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("sn", "Sn.", Shape(Kind.STRING)),
                Field("model", "Reader model identifier.", Shape(Kind.STRING, nullable = true), required = false),
                Field("nickname", "Nickname.", Shape(Kind.STRING, nullable = true)),
                Field("display", "Display.", Shape(fields = listOf(
                    Field("widthPx", "Width px.", Shape(Kind.INTEGER, nullable = true)),
                    Field("heightPx", "Height px.", Shape(Kind.INTEGER, nullable = true)),
                    Field("sizeInch", "Size inch.", Shape(Kind.NUMBER, nullable = true))
                ))),
                Field("hasNfc", "Has nfc.", Shape(Kind.BOOLEAN)),
                Field("firmware", "Reader firmware revision.", Shape(fields = listOf(
                    Field("app", "App.", Shape(Kind.STRING, nullable = true)),
                    Field("fw", "Fw.", Shape(Kind.STRING, nullable = true)),
                    Field("hw", "Hw.", Shape(Kind.STRING, nullable = true)),
                    Field("resource", "Resource.", Shape(Kind.STRING, nullable = true)),
                    Field("uboot", "Uboot.", Shape(Kind.STRING, nullable = true))
                ), nullable = true), required = false),
                Field("settings", "Settings.", Shape(fields = listOf(
                    Field("screenEnabled", "Screen enabled.", Shape(Kind.BOOLEAN, nullable = true)),
                    Field("touchEnabled", "Touch enabled.", Shape(Kind.BOOLEAN, nullable = true)),
                    Field("brightness", "Brightness.", Shape(Kind.INTEGER, nullable = true))
                )))
            ))))
    ))
}

internal object SetScreenEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("sn", "Sn.", Shape(Kind.STRING)),
        Field("enabled", "Enable background listening.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetTouchEnabledInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("sn", "Sn.", Shape(Kind.STRING)),
        Field("enabled", "Enable background listening.", Shape(Kind.BOOLEAN))
    ))
}

internal object SetBrightnessInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("sn", "Sn.", Shape(Kind.STRING)),
        Field("brightness", "Brightness.", Shape(Kind.INTEGER, minimum = 1.0, maximum = 100.0))
    ))
}

internal object SetNicknameInput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("sn", "Sn.", Shape(Kind.STRING)),
        Field("nickname", "Nickname.", Shape(Kind.STRING, minLength = 1))
    ))
}

internal object ScreensChangedPayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("screens", "Screens.", Shape(Kind.ARRAY, items = Shape(fields = listOf(
                Field("sn", "Sn.", Shape(Kind.STRING)),
                Field("model", "Reader model identifier.", Shape(Kind.STRING, nullable = true), required = false),
                Field("nickname", "Nickname.", Shape(Kind.STRING, nullable = true)),
                Field("display", "Display.", Shape(fields = listOf(
                    Field("widthPx", "Width px.", Shape(Kind.INTEGER, nullable = true)),
                    Field("heightPx", "Height px.", Shape(Kind.INTEGER, nullable = true)),
                    Field("sizeInch", "Size inch.", Shape(Kind.NUMBER, nullable = true))
                ))),
                Field("hasNfc", "Has nfc.", Shape(Kind.BOOLEAN)),
                Field("firmware", "Reader firmware revision.", Shape(fields = listOf(
                    Field("app", "App.", Shape(Kind.STRING, nullable = true)),
                    Field("fw", "Fw.", Shape(Kind.STRING, nullable = true)),
                    Field("hw", "Hw.", Shape(Kind.STRING, nullable = true)),
                    Field("resource", "Resource.", Shape(Kind.STRING, nullable = true)),
                    Field("uboot", "Uboot.", Shape(Kind.STRING, nullable = true))
                ), nullable = true), required = false),
                Field("settings", "Settings.", Shape(fields = listOf(
                    Field("screenEnabled", "Screen enabled.", Shape(Kind.BOOLEAN, nullable = true)),
                    Field("touchEnabled", "Touch enabled.", Shape(Kind.BOOLEAN, nullable = true)),
                    Field("brightness", "Brightness.", Shape(Kind.INTEGER, nullable = true))
                )))
            ))))
    ))
}
