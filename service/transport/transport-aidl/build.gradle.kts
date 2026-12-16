plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.duma.android.hal.transport.aidl"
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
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
}

dependencies {
    // IHalService/IHalSession/IHalCallback, HalPayload, HalResponse. `api`: the binder type of AidlTransport
    // is part of this module's surface (tests and BindableTransport consumers see IHalService).
    api(project(":clients:android:hal-client-contract"))
    implementation(project(":service:transport:transport-core"))
    implementation(project(":service:hal-contract"))
    implementation(libs.kotlinx.coroutines.core)
    // @RequiresApi: lint then checks that every caller of an API-28-only helper guards it with SDK_INT.
    implementation(libs.androidx.annotation)

    testImplementation(libs.junit)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}
