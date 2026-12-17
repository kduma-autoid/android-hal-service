package fixture

import dev.duma.android.hal.descriptor.*

@HalPluginSpec("invalid.fields", "Invalid", "Repeated field")
class RepeatedField {
    @HalCommand("run", "Run")
    @HalInput("count", Kind.INTEGER, "Count")
    @HalInput("count", Kind.STRING, "Conflicting count")
    @HalExample("Run", """{"count":1}""")
    fun run(): String = "unreachable"
}

@HalPluginSpec("invalid.signature", "Invalid", "Unexpected handler argument")
class WrongSignature {
    @HalCommand("run", "Run")
    @HalExample("Run")
    fun run(value: Int): Int = value
}

@HalPluginSpec("invalid.binding", "Invalid", "Missing provider")
class UnboundAlias {
    @HalCommand("run", "Run")
    @HalImplements("light.on")
    @HalExample("Run")
    fun run(): String = "unreachable"
}
