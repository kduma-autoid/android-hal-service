plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.duma.android.hal.plugins.sunmi.nfc"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

dependencies {
    ksp(project(":shared:hal-descriptor-ksp"))
    implementation(project(":shared:hal-descriptors"))
    testRuntimeOnly(libs.junit.platform.launcher)
    implementation(project(":service:hal-contract"))
    implementation(project(":plugins:sunmi:sunmiperipher:plugin-sunmi-sunmiperipher-sdk"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.androidx.test.core)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    val descriptor = layout.buildDirectory.file("exports/$name/contract.json")
    outputs.file(descriptor)
    systemProperty("hal.export.file", descriptor.get().asFile.absolutePath)
}
