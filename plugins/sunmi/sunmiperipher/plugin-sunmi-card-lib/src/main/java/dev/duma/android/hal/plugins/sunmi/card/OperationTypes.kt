package dev.duma.android.hal.plugins.sunmi.card

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object GetInfoOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("name", "Device name.", Shape(Kind.STRING)),
        Field("version", "Version.", Shape(Kind.STRING, nullable = true)),
        Field("sn", "Sn.", Shape(Kind.STRING, nullable = true)),
        Field("connected", "Whether the device is connected.", Shape(Kind.BOOLEAN)),
        Field("attached", "Attached.", Shape(Kind.BOOLEAN)),
        Field("permission", "Whether USB permission has been granted.", Shape(Kind.BOOLEAN)),
        Field("sunmiService", "Sunmi service.", Shape(Kind.STRING))
    ))
}

internal object OpenSunmiSettingsOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("opened", "Opened.", Shape(Kind.BOOLEAN))
    ))
}

internal object SwipePayload : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("raw", "Raw.", Shape(Kind.STRING)),
        Field("track1", "Data for the first track.", Shape(Kind.STRING, nullable = true)),
        Field("track2", "Data for the second track.", Shape(Kind.STRING, nullable = true)),
        Field("track3", "Data for the third track.", Shape(Kind.ANY, nullable = true))
    ))
}
