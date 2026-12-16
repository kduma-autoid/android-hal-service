package dev.duma.android.hal.client.provider

import dev.duma.android.hal.contract.PluginBuildInfo

/** One SHARED plugin to declare: what HAL reads from the manifest before it binds anything. */
data class ProviderPluginDeclaration(
    val pluginId: String,
    /** Human-readable name shown by HAL (`plugin.label`); omitted when null/blank. */
    val label: String? = null,
    /** The plugin's own `version` (`plugin.version`). */
    val version: Int = 0,
    /** Build numbers (`plugin.build.versionCode` / `plugin.build.versionName`); omitted when null. */
    val build: PluginBuildInfo? = null,
)

/** A plugin placed in provider slot [slot] (`HalPluginSlot<slot>`). */
data class SlotAssignment(val slot: Int, val plugin: ProviderPluginDeclaration) {
    val className: String get() = ProviderManifestGenerator.slotClassName(slot)
}

/**
 * Builds the `<service>` manifest elements that export SHARED plugins through the SDK's slot services.
 * Pure JVM: no Android classes, so it is unit-testable and its output format is the reference for the
 * Expo config plugin and the Capacitor sync tool (which are TypeScript and must emit the same XML; the
 * exact format is specified in `docs/spec/embedded-plugins.md`).
 *
 * Slots are assigned in input order: the first plugin gets `HalPluginSlot0`. Keep the order stable
 * between builds, so a plugin keeps its component name (HAL identifies an implementation by component).
 * Input is rejected when it has more than [MAX_SLOTS] plugins, a blank or duplicated plugin id.
 *
 * Meta-data values: `android:value` of a number-looking string is stored by Android as a number and HAL
 * reads it back as text, which is lossless for ids, `plugin.version` and `versionCode`. A
 * `versionName` such as `1.10` would be read as `1.1`; use a three-part name (`1.10.0`) or a suffix.
 */
object ProviderManifestGenerator {
    const val MAX_SLOTS = 16
    const val ACTION_HARDWARE_PLUGIN = "dev.duma.android.hal.HARDWARE_PLUGIN"
    const val SLOT_PACKAGE = "dev.duma.android.hal.client.provider"
    const val SOURCE_APP_EMBEDDED = "app_embedded"

    fun slotClassName(slot: Int): String {
        require(slot in 0 until MAX_SLOTS) { "slot must be in 0..${MAX_SLOTS - 1}: $slot" }
        return "$SLOT_PACKAGE.HalPluginSlot$slot"
    }

    /** Assigns slots 0.. in input order. */
    fun assign(plugins: List<ProviderPluginDeclaration>): List<SlotAssignment> {
        require(plugins.size <= MAX_SLOTS) {
            "At most $MAX_SLOTS plugins can be exposed to HAL from one app, got ${plugins.size}: " +
                plugins.joinToString { it.pluginId }
        }
        val seen = HashSet<String>()
        plugins.forEach {
            require(it.pluginId.isNotBlank()) { "pluginId must not be blank" }
            require(seen.add(it.pluginId)) { "Plugin '${it.pluginId}' is declared twice" }
        }
        return plugins.mapIndexed { index, plugin -> SlotAssignment(index, plugin) }
    }

    /**
     * The `<service>` elements, one per plugin, to place inside `<application>`. [indent] is the
     * indentation of the `<service` line; nested lines add four spaces per level. Elements end with a
     * newline. Empty input gives an empty string.
     */
    fun generate(plugins: List<ProviderPluginDeclaration>, indent: String = "        "): String =
        assign(plugins).joinToString("") { service(it, indent) }

    private fun service(a: SlotAssignment, indent: String): String {
        val i1 = "$indent    "
        val i2 = "$i1    "
        val p = a.plugin
        val sb = StringBuilder()
        sb.append(indent).append("<service\n")
        sb.append(i1).append("android:name=\"").append(a.className).append("\"\n")
        sb.append(i1).append("android:exported=\"true\">\n")
        sb.append(i1).append("<intent-filter>\n")
        sb.append(i2).append("<action android:name=\"").append(ACTION_HARDWARE_PLUGIN).append("\" />\n")
        sb.append(i1).append("</intent-filter>\n")
        meta(sb, i1, "plugin.id", p.pluginId)
        meta(sb, i1, "plugin.source", SOURCE_APP_EMBEDDED)
        meta(sb, i1, "plugin.version", p.version.toString())
        p.build?.let {
            meta(sb, i1, "plugin.build.versionCode", it.versionCode.toString())
            it.versionName?.takeIf(String::isNotBlank)?.let { name -> meta(sb, i1, "plugin.build.versionName", name) }
        }
        p.label?.takeIf(String::isNotBlank)?.let { meta(sb, i1, "plugin.label", it) }
        sb.append(indent).append("</service>\n")
        return sb.toString()
    }

    private fun meta(sb: StringBuilder, indent: String, name: String, value: String) {
        sb.append(indent).append("<meta-data android:name=\"").append(name)
            .append("\" android:value=\"").append(escape(value)).append("\" />\n")
    }

    /**
     * XML attribute escaping plus aapt2 literal-string escaping: a value starting with `@`, `?` or `#`
     * would be read as a resource reference/color, and `\` starts an escape, so `\` becomes `\\` and the
     * leading character gets a `\` prefix.
     */
    private fun escape(value: String): String = buildString {
        val literal = value.replace("\\", "\\\\")
        if (literal.isNotEmpty() && literal[0] in "@?#") append('\\')
        for (c in literal) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }
}
