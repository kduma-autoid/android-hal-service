plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.duma.android.hal.plugins.mlkit.scanner.camera"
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
    implementation(project(":shared:hal-descriptors"))
    testRuntimeOnly(libs.junit.platform.launcher)
    implementation(project(":service:hal-contract"))
    // api: the plugin class extends CameraScannerPlugin.
    api(project(":plugins:common:camera-scanner-lib"))
    // Google ML Kit barcode scanning with the model bundled in the APK: no Google Play services needed.
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.core.ktx)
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

tasks.withType<Test>().configureEach {
    val descriptor = layout.buildDirectory.file("exports/$name/mlkit.scanner.camera.json")
    outputs.file(descriptor)
    systemProperty("hal.baseline.file", descriptor.get().asFile.absolutePath)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    val descriptor = layout.buildDirectory.file("exports/$name/contract.json")
    outputs.file(descriptor)
    systemProperty("hal.export.file", descriptor.get().asFile.absolutePath)
}
