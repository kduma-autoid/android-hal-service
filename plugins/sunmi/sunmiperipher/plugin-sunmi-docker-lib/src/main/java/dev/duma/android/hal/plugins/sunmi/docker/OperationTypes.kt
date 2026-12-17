package dev.duma.android.hal.plugins.sunmi.docker

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

internal object IsReversePowerEnabledOutput : ShapeProvider {
    override fun shape() = Shape(fields = listOf(
        Field("enabled", "Enable background listening.", Shape(Kind.BOOLEAN))
    ))
}
