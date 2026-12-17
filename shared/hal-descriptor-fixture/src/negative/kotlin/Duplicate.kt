package fixture
import dev.duma.android.hal.descriptor.*

@HalPluginSpec("invalid", "Invalid", "Duplicate command")
class Duplicate : Base() {
    @HalCommand("stop", "Also stops scanning")
    @HalExample("Duplicate")
    fun another(): String = "duplicate"
}
