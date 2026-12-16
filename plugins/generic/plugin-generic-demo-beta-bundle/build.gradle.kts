plugins {
    alias(libs.plugins.android.application)
}

// Independent bundle APK for the demo interface's second provider (DemoBetaPlugin, plugin.id `demo.beta`).  It also ships the `demo` interface definer (DemoInterface, plugin.id `interface.demo`) as a second service. It exists
// to let testers install/uninstall an extra provider next to HAL Service and the client example app
// (:clients:android:example, see its README.md). Same layout as the other bundles.
//
// Optional `-Phal.demoBeta.versionCode=<n>` overrides the *build* version code the plugin reports (and the manifest
// meta-data), so version-ordering scenarios can be tried without touching the library. The APK's own versionCode
// stays `projectVersionCode`.
val projectVersionCodeValue = (project.properties["projectVersionCode"] as String? ?: "1").toInt()
val projectVersionNameValue = project.properties["projectVersion"] as String? ?: "0.0.0"
val betaBuildVersionCode: Long = providers.gradleProperty("hal.demoBeta.versionCode").orNull
    ?.let { raw -> raw.toLongOrNull()?.takeIf { it > 0 } ?: error("hal.demoBeta.versionCode must be a positive integer, was '$raw'") }
    ?: projectVersionCodeValue.toLong()
val betaBuildVersionName = if (betaBuildVersionCode == projectVersionCodeValue.toLong()) projectVersionNameValue
else "$projectVersionNameValue-build$betaBuildVersionCode"

android {
    namespace = "dev.duma.android.hal.plugins.generic.demo.beta.bundle"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.duma.android.hal.plugins.generic.demo.beta.bundle"
        minSdk = 24
        targetSdk = 36
        versionCode = projectVersionCodeValue
        versionName = projectVersionNameValue

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("long", "BETA_BUILD_VERSION_CODE", "${betaBuildVersionCode}L")
        buildConfigField("String", "BETA_BUILD_VERSION_NAME", "\"$betaBuildVersionName\"")
        manifestPlaceholders["betaBuildVersionCode"] = betaBuildVersionCode.toString()
        manifestPlaceholders["betaBuildVersionName"] = betaBuildVersionName
    }

    buildFeatures {
        buildConfig = true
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

    flavorDimensions += "stability"
    productFlavors {
        create("development") {
            dimension = "stability"
        }
        create("stable") {
            dimension = "stability"
        }
    }
}

dependencies {
    implementation(project(":service:hal-contract"))
    implementation(project(":plugins:generic:plugin-generic-demo-lib"))
}
