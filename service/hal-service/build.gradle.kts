plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.duma.android.hal.service"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.duma.android.hal.service"
        minSdk = 24
        targetSdk = 36
        versionCode = (project.properties["projectVersionCode"] as String? ?: "1").toInt()
        versionName = project.properties["projectVersion"] as String? ?: "0.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Development builds (see product flavors) flip this on to expose the configurable
        // listen address/port. Production builds keep the service bound to localhost.
        buildConfigField("boolean", "DEVELOPMENT", "false")
    }

    buildFeatures {
        aidl = true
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

    // Two orthogonal dimensions:
    //   device    — which vendor plugins are on the classpath (generic vs sunmi)
    //   stability  — whether experimental methods are compiled in (stable vs development)
    // The `stability` dimension is shared with the plugin modules, so selecting a single Build
    // Variant in Android Studio switches the app and every plugin together (no per-module fiddling).
    flavorDimensions += listOf("device", "stability")
    productFlavors {
        create("generic") {
            dimension = "device"
        }
        create("sunmi") {
            dimension = "device"
        }
        create("stable") {
            dimension = "stability"
            // Production build: experimental methods are compiled out of the plugins.
        }
        create("development") {
            dimension = "stability"
            // Full build: every plugin and method, including experimental, plus the
            // development-only options (configurable listen address/port).
            buildConfigField("boolean", "DEVELOPMENT", "true")
        }
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    packaging {
        resources {
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // Exported Room schemas (schemas/) are the baseline of the migration test. Unit tests see the merged assets
    // of the app variant, so the schemas go into the debug assets (never into a release build).
    sourceSets.getByName("debug").assets.directories.add("$projectDir/schemas")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// AGP generates dependency configurations per flavour and per build type, but NOT for
// multi-dimension flavour combinations, so there is no `sunmiDevelopmentImplementation`. Collect
// the plugins that belong only to the sunmi+development combination in this dependency bucket and
// extend just the matching variants' classpaths with it (see the androidComponents block below).
val sunmiDevelopmentOnly = configurations.create("sunmiDevelopmentOnly") {
    isCanBeResolved = false
    isCanBeConsumed = false
}

androidComponents {
    onVariants { variant ->
        // Variant names are the flavour combination + build type, e.g. sunmiDevelopmentRelease.
        if (variant.name.startsWith("sunmiDevelopment")) {
            variant.compileConfiguration.extendsFrom(sunmiDevelopmentOnly)
            variant.runtimeConfiguration.extendsFrom(sunmiDevelopmentOnly)
            // Tests of these drivers need the same classpath as the matching APK.
            variant.hostTests.values.forEach { test ->
                test.compileConfiguration.extendsFrom(sunmiDevelopmentOnly)
                test.runtimeConfiguration.extendsFrom(sunmiDevelopmentOnly)
            }
        }
    }
}

dependencies {
    // Project modules - core
    implementation(project(":service:hal-contract"))
    // Candidate selection and provider ordering shared with the client SDK (plan sections 5 and 6).
    implementation(project(":shared:hal-routing-core"))
    implementation(project(":service:transport:transport-core"))
    implementation(project(":service:transport:transport-ktor-core"))

    // Project modules - transports
    implementation(project(":service:transport:transport-aidl"))
    implementation(project(":service:transport:transport-ws"))
    implementation(project(":service:transport:transport-http"))
    implementation(project(":service:transport:transport-intent"))
    implementation(project(":service:transport:transport-broadcast"))

    // Project modules - plugins
    implementation(project(":plugins:generic:plugin-generic-lib"))
    // The `demo` interface and its two synthetic providers exist to exercise the interface layer
    // without hardware, so they belong to the development build only — a stable APK must not
    // advertise `demo.echo`/`ping`/`emit` in describe or list the interface in the Dashboard. The
    // real definers stay in plugin-generic-lib, which every build needs.
    "developmentImplementation"(project(":plugins:generic:plugin-generic-demo-lib"))
    // Camera barcode scanners for any device with a camera, built into every flavour (also as bundle APKs:
    // :plugins:mlkit:plugin-mlkit-bundle, :plugins:zxingcpp:plugin-zxingcpp-bundle). On Sunmi devices they rank
    // below the Sunmi camera scanner, which shares their camera code (:plugins:common:camera-scanner-lib).
    implementation(project(":plugins:mlkit:plugin-mlkit-scanner-camera-lib"))
    implementation(project(":plugins:zxingcpp:plugin-zxingcpp-scanner-camera-lib"))
    // MSR605X USB magnetic card reader/writer: built in only in the sunmi flavour. Every other build
    // gets it from the standalone bundle APK (:plugins:msr605x:plugin-msr605x-bundle), which also
    // overrides the built-in copy when installed.
    add("sunmiImplementation", project(":plugins:msr605x:plugin-msr605x-lib"))
    // Dymo M10 USB postal scale: same arrangement — built in only in the sunmi flavour, elsewhere from
    // the standalone bundle APK (:plugins:dymo:plugin-dymo-bundle).
    add("sunmiImplementation", project(":plugins:dymo:plugin-dymo-m10-lib"))
    // Newland CEM200 USB scanner (Sunmi's "CPad Price Checker"): same arrangement — built in only in the sunmi
    // flavour, elsewhere from the standalone bundle APK (:plugins:newland:plugin-newland-bundle).
    add("sunmiImplementation", project(":plugins:newland:plugin-newland-scanner-cem200-lib"))
    // Sunmi plugins shared by both sunmi builds (production subset). Added to the `sunmi` device
    // flavour, so they land in both sunmiStable and sunmiDevelopment; AGP matches each plugin's
    // `stability` variant to the app's (stable → experimental compiled out, development → kept).
    val sunmiCommonPlugins = listOf(
        ":plugins:sunmi:plugin-sunmi-scanner-ss2222-lib",
        ":plugins:sunmi:sunmiperipher:plugin-sunmi-statuslight-lib",
        ":plugins:sunmi:sunmiperipher:plugin-sunmi-nfc-lib",
        ":plugins:sunmi:sunmiperipher:plugin-sunmi-screen-lib",
        ":plugins:sunmi:tms:plugin-sunmi-device-lib",
        ":plugins:sunmi:tms:plugin-sunmi-led-lib",
        ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-rfid-lib",
        ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-inner-lib",
        ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-camera-lib",
        ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-legacycamera-lib",
        ":plugins:sunmi:printerx:plugin-sunmi-manager-lib",
        ":plugins:sunmi:printerx:plugin-sunmi-printer-lib",
        ":plugins:sunmi:printerx:plugin-sunmi-drawer-lib",
        ":plugins:sunmi:printerx:plugin-sunmi-lcd-lib",
    )
    // Sunmi plugins only in the full development build — experimental at the whole-plugin level.
    // Added to the sunmi+development flavour combination only (via `sunmiDevelopmentOnly`, wired
    // below), so they never reach a stable APK.
    val sunmiDevelopmentOnlyPlugins = listOf(
        ":plugins:sunmi:plugin-sunmi-scanner-lib",
        ":plugins:sunmi:sunmiperipher:plugin-sunmi-card-lib",
        ":plugins:sunmi:sunmiperipher:plugin-sunmi-docker-lib",
        ":plugins:sunmi:tms:plugin-sunmi-software-lib",
        ":plugins:sunmi:tms:plugin-sunmi-system-lib",
        ":plugins:sunmi:tms:plugin-sunmi-network-lib",
        ":plugins:sunmi:tms:plugin-sunmi-kiosk-lib",
        ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-external-lib",
    )
    sunmiCommonPlugins.forEach {
        add("sunmiImplementation", project(it))
    }
    sunmiDevelopmentOnlyPlugins.forEach {
        add("sunmiDevelopmentOnly", project(it))
    }

    // AndroidX
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)

    // Compose + Material 3 (new UI; the BOM pins every androidx.compose artefact)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.material.kolor)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Home-screen widget (improvement #13): Glance renders Compose-like code to RemoteViews
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Kotlinx Serialization
    implementation(libs.kotlinx.serialization.json)

    // Kotlinx Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Nimbus JOSE+JWT
    implementation(libs.nimbus.jose.jwt)

    // Test
    // Smoke test: a real hosted PluginServiceWrapper from the provider SDK served as an APP_EMBEDDED candidate.
    testImplementation(project(":clients:android:hal-client-provider"))
    // End-to-end scenario (plan 18.4, src/test/.../e2e): the public client SDK and the demo plugins run in-process against
    // HAL's own graph. The demo library is `developmentImplementation` only, so the stable test variants need it here.
    testImplementation(project(":clients:android:hal-client"))
    testImplementation(project(":plugins:generic:plugin-generic-demo-lib"))
    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // ComposeTestRule hosts content in ComponentActivity, which must be declared in a manifest.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.glance.appwidget.testing)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

// Screenshot tests (Roborazzi) are opt-in: `-Phal.screenshots=true` (see SCREENSHOTS.md). They
// render to build/outputs/roborazzi by default; `-Phal.screenshots.dir=<abs path>` overrides it.
val screenshotsEnabled = providers.gradleProperty("hal.screenshots").orElse("false").map { it.toBoolean() }
val screenshotsDir = providers.gradleProperty("hal.screenshots.dir")
    .orElse(layout.buildDirectory.dir("outputs/roborazzi").map { it.asFile.absolutePath })

tasks.withType<Test> {
    useJUnitPlatform()
    // Screenshot harness: always write PNGs, never compare.
    systemProperty("roborazzi.test.record", "true")
    systemProperty("hal.screenshots", screenshotsEnabled.get().toString())
    systemProperty("hal.screenshots.dir", screenshotsDir.get())
    maxHeapSize = "3g"
}
