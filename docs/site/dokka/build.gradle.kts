plugins {
    id("org.jetbrains.dokka") version "2.2.0"
}

repositories {
    mavenCentral()
}

val analysisClasspath by configurations.creating
dependencies {
    analysisClasspath("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.10.2")
    analysisClasspath("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.10.0")
}

val halSource = file(providers.environmentVariable("HAL_SOURCE").orElse("../../..").get())
val versionLabel = providers.environmentVariable("DOCS_VERSION").orElse("local")
val sourceRevision = providers.environmentVariable("HAL_REVISION").orElse("main")
val androidSdk = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))

dokka {
    dokkaPublications.html {
        moduleName.set("HAL Service Android · ${versionLabel.get()}")
        outputDirectory.set(layout.projectDirectory.dir("../.generated/android"))
    }
    dokkaSourceSets.register("android") {
        displayName.set("Android")
        val modules = listOf(
            "clients/android/hal-client",
            "clients/android/hal-client-core",
            "clients/android/hal-client-contract",
            "clients/android/hal-client-embedded",
            "clients/android/hal-client-provider",
            "service/hal-contract",
            "shared/hal-routing-core",
            "shared/hal-descriptors",
        )
        sourceRoots.from(modules.map { halSource.resolve("$it/src/main") }.filter { it.isDirectory })
        classpath.from(analysisClasspath, androidSdk.map { file("$it/platforms/android-36/android.jar") })
        sourceLink {
            localDirectory.set(halSource)
            remoteUrl("https://github.com/kduma-autoid/android-hal-service/blob/${sourceRevision.get()}")
            remoteLineSuffix.set("#L")
        }
    }
}
