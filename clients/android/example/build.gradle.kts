plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Example app of the HAL client SDK (Kotlin/Compose UI plus a plain-Java activity). One codebase, three installable
// roles (product flavours of the `role` dimension), so the plan's integration scenario (plan section 18.4) can be
// walked through with real APKs; see README.md.
//
//   pos      : embeds DemoAlpha (SHARED) = "the POS app"; default Hybrid mode.
//   posNext  : the same app side by side (applicationId suffix `.next`) with a *newer* Alpha build version code.
//   client   : embeds nothing, Remote only = "the second application".
//
// Gradle properties (all optional):
//   hal.example.alphaVersionCode      build version code of the `pos` Alpha copy (default projectVersionCode)
//   hal.example.alphaNextVersionCode  build version code of the `posNext` Alpha copy (default projectVersionCode + 1000)
val projectVersionCodeValue = (project.properties["projectVersionCode"] as String? ?: "1").toInt()
val projectVersionNameValue = project.properties["projectVersion"] as String? ?: "0.0.0"

fun positiveLongProperty(name: String, default: Long): Long =
    providers.gradleProperty(name).orNull?.let { raw ->
        raw.toLongOrNull()?.takeIf { it > 0 } ?: error("$name must be a positive integer, was '$raw'")
    } ?: default

val alphaVersionCode = positiveLongProperty("hal.example.alphaVersionCode", projectVersionCodeValue.toLong())
val alphaNextVersionCode = positiveLongProperty("hal.example.alphaNextVersionCode", projectVersionCodeValue + 1000L)

/** `0.0.17` while the code is the library's own, `0.0.17-build<code>` once it was changed (shows up in HAL's UI). */
fun alphaVersionName(code: Long) =
    if (code == projectVersionCodeValue.toLong()) projectVersionNameValue else "$projectVersionNameValue-build$code"

android {
    namespace = "dev.duma.android.hal.client.example"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.duma.android.hal.client.example"
        minSdk = 24
        targetSdk = 36
        versionCode = projectVersionCodeValue
        versionName = projectVersionNameValue

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Build numbers of the shared `demo` interface definer (slot 1 of pos/posNext): the demo library's own release,
        // which is what its generated HalBuildInfo reports at runtime.
        manifestPlaceholders["definerVersionCode"] = projectVersionCodeValue.toString()
        manifestPlaceholders["definerVersionName"] = projectVersionNameValue
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    flavorDimensions += "role"
    productFlavors {
        create("pos") {
            dimension = "role"
            buildConfigField("long", "ALPHA_VERSION_CODE", "${alphaVersionCode}L")
            buildConfigField("String", "ALPHA_VERSION_NAME", "\"${alphaVersionName(alphaVersionCode)}\"")
            manifestPlaceholders["alphaVersionCode"] = alphaVersionCode.toString()
            manifestPlaceholders["alphaVersionName"] = alphaVersionName(alphaVersionCode)
        }
        create("posNext") {
            dimension = "role"
            applicationIdSuffix = ".next"
            versionNameSuffix = "-next"
            buildConfigField("long", "ALPHA_VERSION_CODE", "${alphaNextVersionCode}L")
            buildConfigField("String", "ALPHA_VERSION_NAME", "\"${alphaVersionName(alphaNextVersionCode)}\"")
            manifestPlaceholders["alphaVersionCode"] = alphaNextVersionCode.toString()
            manifestPlaceholders["alphaVersionName"] = alphaVersionName(alphaNextVersionCode)
        }
        create("client") {
            dimension = "role"
            applicationIdSuffix = ".client"
            versionNameSuffix = "-client"
        }
    }

    // The embedding code is identical for pos and posNext (only the Alpha build number differs), so both flavours
    // compile the same source directory. The `client` flavour has none of it (and none of the dependencies below).
    sourceSets.getByName("pos").kotlin.directories.add("src/embedded/kotlin")
    sourceSets.getByName("posNext").kotlin.directories.add("src/embedded/kotlin")

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // The SDK: public API plus the optional embedding modules, only in the roles that embed plugins.
    implementation(project(":clients:android:hal-client"))
    add("posImplementation", project(":clients:android:hal-client-provider"))
    add("posNextImplementation", project(":clients:android:hal-client-provider"))
    add("posImplementation", project(":plugins:generic:plugin-generic-demo-lib"))
    add("posNextImplementation", project(":plugins:generic:plugin-generic-demo-lib"))
    add("posImplementation", project(":service:hal-contract"))
    add("posNextImplementation", project(":service:hal-contract"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}
