plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.duma.android.hal.plugins.sunmi.scanner.external"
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
}

dependencies {
    ksp(project(":shared:hal-descriptor-ksp"))
    implementation(project(":shared:hal-descriptors"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    implementation(project(":shared:hal-interfaces"))
    implementation(project(":service:hal-contract"))
    implementation(project(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-sunmiscannersdk-sdk"))
    implementation(project(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-common-lib"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    val descriptor = layout.buildDirectory.file("exports/$name/contract.json")
    outputs.file(descriptor)
    systemProperty("hal.export.file", descriptor.get().asFile.absolutePath)
}
