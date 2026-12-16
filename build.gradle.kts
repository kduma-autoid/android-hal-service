// Top-level build file where you can add configuration options common to all sub-projects/modules.
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

allprojects {
    version = project.properties["projectVersion"] as String? ?: "0.0.0"

    // Byte-identical archives (jars, sources/javadoc jars, AARs: AGP's BundleAar is a Zip task too) for the same
    // sources: `sreg --skip-existing` skips versions a partly failed tag build already published, and
    // verify_registry.py compares the sha256 of a rebuilt file with the registry. Gradle 9 already defaults to
    // this; it is pinned here so that no project property or plugin can silently turn it off.
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}

// Plugin libraries are embeddable by default. SDK/shared libraries opt in and service
// transports stay internal. A plugin may opt out in its own gradle.properties.
fun Project.shouldPublishLibrary(): Boolean {
    if (path.startsWith(":service:transport:")) return false
    val flag = findProperty("publishLibrary")?.toString()
    return when (flag) {
        null -> path.startsWith(":plugins:")
        "true" -> true
        "false" -> false
        else -> error("$path: publishLibrary must be true or false")
    }
}

subprojects {
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            signingConfigs {
                create("release") {
                    storeFile = rootProject.file("keys.jks")
                    storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                        ?: project.findProperty("signingStorePassword") as String? ?: ""
                    keyAlias = "release"
                    keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                        ?: project.findProperty("signingKeyPassword") as String? ?: ""
                }
            }
            buildTypes {
                getByName("release") {
                    signingConfig = signingConfigs.getByName("release")
                    signingConfig?.enableV1Signing = true
                    signingConfig?.enableV2Signing = true
                }
            }
        }
    }

    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.variant.LibraryAndroidComponentsExtension> {
            finalizeDsl { library ->
                library.publishing {
                    // Flavors are declared in each module after the root plugin hook. Include
                    // every value explicitly: filtering only by build type selects no variants
                    // for a flavored library in AGP 9.
                    multipleVariants("release") {
                        includeBuildTypeValues("release")
                        library.flavorDimensions.forEach { dimension ->
                            val values = library.productFlavors.filter { it.dimension == dimension }
                                .map { it.name }.toTypedArray()
                            includeFlavorDimensionAndValues(dimension, *values)
                        }
                        withSourcesJar()
                        withJavadocJar()
                    }
                }
            }
        }

        if (project.shouldPublishLibrary()) {
            configureHalPublishing(componentName = "release")
        }
    }

    // Plain Kotlin/JVM libraries (shared routing rules, client core) publish the `java` component.
    plugins.withId("java-library") {
        if (project.shouldPublishLibrary()) {
            configureHalPublishing(componentName = "java")
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Build metadata (HalBuildInfo) for plugin and client libraries.
//
// Every Android library under `:plugins:` and `:clients:android:` gets a generated class
// `<namespace>.HalBuildInfo` carrying the release it was built as (projectVersionCode,
// projectVersion, Gradle project name). It travels inside the AAR, so an app that embeds the
// library keeps the library's identity whatever its own version is. hal-contract's
// `PluginBuildInfo.lookup` reads it reflectively at runtime.
// ---------------------------------------------------------------------------------------------

/** Writes `<namespace>/HalBuildInfo.java` into [outputDir]. Inputs are plain values (configuration-cache safe). */
abstract class GenerateHalBuildInfoTask : DefaultTask() {
    @get:Input abstract val namespace: Property<String>
    @get:Input abstract val versionCode: Property<Long>
    @get:Input abstract val versionName: Property<String>
    @get:Input abstract val artifact: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val ns = namespace.get()
        val dir = outputDir.get().asFile.resolve(ns.replace('.', '/'))
        dir.mkdirs()
        fun lit(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        dir.resolve("HalBuildInfo.java").writeText(
            """
            |// Generated by the root build script (GenerateHalBuildInfoTask). Do not edit.
            |package $ns;
            |
            |public final class HalBuildInfo {
            |    public static final long VERSION_CODE = ${versionCode.get()}L;
            |    public static final String VERSION_NAME = ${lit(versionName.get())};
            |    public static final String ARTIFACT = ${lit(artifact.get())};
            |
            |    private HalBuildInfo() {
            |    }
            |}
            |""".trimMargin()
        )
    }
}

subprojects {
    if (path.startsWith(":plugins:") || path.startsWith(":clients:android:")) {
        plugins.withId("com.android.library") {
            val versionCodeValue = (rootProject.findProperty("projectVersionCode") as String?)?.toLongOrNull() ?: 0L
            val versionNameValue = rootProject.version.toString()
            val artifactName = name
            extensions.configure<com.android.build.api.variant.LibraryAndroidComponentsExtension> {
                onVariants { variant ->
                    val task = tasks.register<GenerateHalBuildInfoTask>(
                        "generate${variant.name.replaceFirstChar { it.uppercase() }}HalBuildInfo"
                    ) {
                        namespace.set(variant.namespace)
                        versionCode.set(versionCodeValue)
                        versionName.set(versionNameValue)
                        artifact.set(artifactName)
                    }
                    variant.sources.java?.addGeneratedSourceDirectory(task, GenerateHalBuildInfoTask::outputDir)
                }
            }
        }
    }
}

/**
 * One Maven publication `release` for a library module: group `dev.duma.android.hal`, artifactId = the
 * Gradle project name, version = `projectVersion`. Android libraries attach AGP's `release` component,
 * JVM libraries the `java` one.
 *
 * Publishing target: the Serverless Registry accepts uploads only through its `sreg` CLI (init, presigned
 * PUT, commit), never through a Maven HTTP PUT. So Gradle publishes into the local staging repository
 * `<rootDir>/build/registry-staging` (`RegistryStaging`) and CI then runs
 * `scripts/registry/publish-maven.sh`, which calls `sreg maven publish` once per artifact version.
 * Notes on that tree:
 *  - Gradle writes `.md5/.sha1/.sha256/.sha512` next to every file and a `maven-metadata.xml` per artifact;
 *    `sreg` skips both (the registry computes checksums and generates the metadata itself).
 *  - The generated POMs are effective POMs (no `<parent>`, no `${...}`), which the registry requires.
 *  - Gradle module metadata (`.module`) is published too and uploaded as the `.module` file role.
 */
fun Project.configureHalPublishing(componentName: String) {
    // Published libraries depend on each other through project(...) dependencies; their POM/module
    // metadata take the coordinates from the target project's group, so every publishable module
    // carries the Maven group.
    group = "dev.duma.android.hal"
    // Apply publishing before attaching the components after evaluation.
    apply(plugin = "maven-publish")
    afterEvaluate {
        extensions.configure<org.gradle.api.publish.PublishingExtension> {
            publications {
                create<org.gradle.api.publish.maven.MavenPublication>("release") {
                    // AGP may register the component after this afterEvaluate callback,
                    // especially for newly added flavored libraries. Attach it when it is
                    // registered instead of depending on callback registration order.
                    val publication = this
                    components.matching { it.name == componentName }.all {
                        publication.from(this)
                    }
                    groupId = "dev.duma.android.hal"
                    artifactId = project.name
                    version = rootProject.version.toString()
                }
            }
            repositories {
                maven {
                    name = "RegistryStaging"
                    url = uri(rootProject.layout.buildDirectory.dir("registry-staging"))
                }
            }
        }
    }
}
