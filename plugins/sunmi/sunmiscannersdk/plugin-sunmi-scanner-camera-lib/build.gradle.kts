plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.duma.android.hal.plugins.sunmi.scanner.camera"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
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

    buildFeatures {
        buildConfig = true
    }

    // Experimental methods are compiled in only for the `development` variant.
    flavorDimensions += "stability"
    productFlavors {
        create("development") {
            dimension = "stability"
            buildConfigField("boolean", "WITH_EXPERIMENTAL", "true")
        }
        create("stable") {
            dimension = "stability"
            buildConfigField("boolean", "WITH_EXPERIMENTAL", "false")
        }
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":shared:hal-descriptors"))
    testRuntimeOnly(libs.junit.platform.launcher)
    implementation(project(":service:hal-contract"))
    // api: the plugin class extends CameraScannerPlugin.
    api(project(":plugins:common:camera-scanner-lib"))
    implementation(project(":plugins:common:usb-scanner-lib"))
    implementation(project(":plugins:common:scan-feedback-lib"))
    // Sunmi's Camera-Based Barcode Scanner SDK ("Method 2"), from docs.sunmi.com: the Java side; libsunmiscan.so
    // (arm64-v8a, armeabi-v7a) is in src/main/jniLibs.
    implementation(files("libs/sunmiscan-1.5.8.jar"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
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
    useJUnitPlatform()
    val descriptor = layout.buildDirectory.file("exports/$name/contract.json")
    outputs.file(descriptor)
    systemProperty("hal.export.file", descriptor.get().asFile.absolutePath)
}
