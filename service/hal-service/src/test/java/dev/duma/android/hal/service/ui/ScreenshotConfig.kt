package dev.duma.android.hal.service.ui

import org.junit.Assume
import java.io.File

/**
 * Where and whether screenshot tests run. Both values come from Gradle (see `build.gradle.kts`):
 * `-Phal.screenshots=true` enables the tests (otherwise they are skipped, so a plain `./gradlew test`
 * stays fast and never writes anything), `-Phal.screenshots.dir=<abs path>` overrides the output root,
 * which defaults to `<module>/build/outputs/roborazzi`.
 */
object ScreenshotConfig {
    val enabled: Boolean get() = System.getProperty("hal.screenshots") == "true"

    private val root: String
        get() = System.getProperty("hal.screenshots.dir")?.takeIf { it.isNotBlank() }
            ?: "build/outputs/roborazzi"

    /** Output directory for [sub] (created on demand). */
    fun dir(sub: String = ""): String =
        (if (sub.isEmpty()) File(root) else File(root, sub)).also { it.mkdirs() }.path

    /** Skips (does not fail) the calling test unless screenshots were requested. */
    fun assumeEnabled() = Assume.assumeTrue("Screenshot tests are opt-in: pass -Phal.screenshots=true", enabled)
}
