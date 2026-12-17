plugins {
    alias(libs.plugins.android.library)
}

// What every camera scanner plugin shares: the camera (Camera2), camera access in the background (an invisible window
// and a `camera` foreground service), the preview overlay, scan sessions and the barcodeScanner plugin itself. The
// decoder plugins (Sunmi, ML Kit, zxing-cpp) add only a BarcodeDecoder and its symbology table.
android {
    namespace = "dev.duma.android.hal.plugins.common.camerascanner"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":shared:hal-interfaces"))
    api(project(":service:hal-contract"))
    api(project(":plugins:common:usb-scanner-lib"))
    api(project(":plugins:common:scan-feedback-lib"))
    implementation(libs.androidx.core.ktx)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.robolectric)
    testImplementation(libs.mockk)
    testImplementation(libs.androidx.test.core)
}

tasks.withType<Test> { useJUnitPlatform() }
