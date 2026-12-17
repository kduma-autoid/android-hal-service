package fixture

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

open class Base {
    @HalCommand("stop", "Stop scanning")
    @HalExample("Idle")
    fun stop(): String = "stopped"
}

@HalPluginSpec("fixture", "Fixture", "KSP compilation fixture")
class Fixture : Base() {
    @HalCommand("get", "Get a label")
    @HalInput("id", Kind.INTEGER, "Label id", minimum = "0")
    @HalInput("prefix", Kind.STRING, "Label prefix", required = false)
    @HalOutput("label", Kind.STRING, "Label")
    @HalExample("Zero", """{"id":0}""", """{"label":"0"}""")
    @HalExample("One", """{"id":1}""", """{"label":"1"}""")
    suspend fun get(input: JsonObject): String = input.getValue("id").toString()
}
