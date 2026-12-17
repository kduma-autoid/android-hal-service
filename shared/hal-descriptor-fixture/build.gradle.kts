plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
}

dependencies {
    implementation(project(":shared:hal-descriptors"))
    ksp(project(":shared:hal-descriptor-ksp"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> { useJUnitPlatform() }
if (providers.gradleProperty("negativeHalFixture").isPresent) {
    kotlin.sourceSets.named("main") { kotlin.srcDir("src/negative/kotlin") }
}
