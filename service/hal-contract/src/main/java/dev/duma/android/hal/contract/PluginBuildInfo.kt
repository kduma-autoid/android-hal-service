package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap

/**
 * Release a plugin implementation was built as, taken from the `HalBuildInfo` class the root build
 * script generates into every plugin/client library (see the root `build.gradle.kts`). Because it is
 * baked into the library, an app that embeds the library keeps the library's identity; the app's own
 * version never influences which implementation wins.
 */
@Serializable
data class PluginBuildInfo(
    /** Monotonic release number of the implementation (`projectVersionCode`). */
    val versionCode: Long,
    /** User-facing version (`projectVersion`). */
    val versionName: String? = null,
    /** Gradle project / Maven artifact name of the library. */
    val artifact: String? = null,
) {
    companion object {
        private const val CLASS_NAME = "HalBuildInfo"

        /** Cache of answers per plugin class; a miss is cached too (Optional-style holder). */
        private val cache = ConcurrentHashMap<Class<*>, Holder>()

        private class Holder(val value: PluginBuildInfo?)

        /**
         * Finds the build info of the library [pluginClass] lives in: tries `<package>.HalBuildInfo`,
         * then the parent packages (most specific first), stopping before packages with fewer than two
         * segments. Fields are read reflectively. Never throws; `null` when nothing usable is found
         * (e.g. a plugin built before build info existed).
         */
        fun lookup(pluginClass: Class<*>): PluginBuildInfo? =
            (cache[pluginClass] ?: Holder(find(pluginClass)).also { cache.putIfAbsent(pluginClass, it) }).value

        private fun find(pluginClass: Class<*>): PluginBuildInfo? = try {
            var pkg = pluginClass.name.substringBeforeLast('.', missingDelimiterValue = "")
            var result: PluginBuildInfo? = null
            while (result == null && pkg.count { it == '.' } >= 1) {
                result = read(pluginClass.classLoader, "$pkg.$CLASS_NAME")
                pkg = pkg.substringBeforeLast('.')
            }
            result
        } catch (_: Throwable) {
            null
        }

        private fun read(loader: ClassLoader?, className: String): PluginBuildInfo? = try {
            val cls = Class.forName(className, true, loader)
            val code = cls.getField("VERSION_CODE").getLong(null)
            val name = cls.getField("VERSION_NAME").get(null) as? String
            val artifact = cls.getField("ARTIFACT").get(null) as? String
            PluginBuildInfo(code, name, artifact)
        } catch (_: Throwable) {
            // Missing class, missing/mistyped field, linkage error: treat as "no build info here".
            null
        }
    }
}
