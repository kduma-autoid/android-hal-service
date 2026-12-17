plugins {
    application
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    implementation(project(":shared:hal-interfaces"))
    implementation(project(":shared:hal-descriptors"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> { useJUnitPlatform() }
application { mainClass.set("dev.duma.android.hal.export.MainKt") }

// Entries are written by the host tests of migrated plugins. Never scan stale build directories.
val exporters = listOf<String>(
    ":plugins:sunmi:plugin-sunmi-scanner-lib",
    ":plugins:sunmi:tms:plugin-sunmi-system-lib",
    ":plugins:sunmi:tms:plugin-sunmi-software-lib",
    ":plugins:sunmi:tms:plugin-sunmi-network-lib",
    ":plugins:sunmi:tms:plugin-sunmi-kiosk-lib",
    ":plugins:sunmi:tms:plugin-sunmi-device-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-screen-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-rfid-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-card-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-docker-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-printer-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-lcd-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-manager-lib",
    ":plugins:sunmi:plugin-sunmi-scanner-ss2222-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-legacycamera-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-inner-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-external-lib",
    ":plugins:newland:plugin-newland-scanner-cem200-lib",
    ":plugins:generic:plugin-generic-demo-lib",
    ":plugins:msr605x:plugin-msr605x-lib",
    ":plugins:dymo:plugin-dymo-m10-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-nfc-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-camera-lib",
    ":plugins:zxingcpp:plugin-zxingcpp-scanner-camera-lib",
    ":plugins:mlkit:plugin-mlkit-scanner-camera-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-statuslight-lib",
    ":plugins:sunmi:tms:plugin-sunmi-led-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-drawer-lib",
)
val developmentModules = setOf(
    ":plugins:sunmi:plugin-sunmi-scanner-lib",
    ":plugins:dymo:plugin-dymo-m10-lib",
    ":plugins:msr605x:plugin-msr605x-lib",
    ":plugins:newland:plugin-newland-scanner-cem200-lib",
    ":plugins:sunmi:plugin-sunmi-scanner-ss2222-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-lcd-lib",
    ":plugins:sunmi:printerx:plugin-sunmi-printer-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-card-lib",
    ":plugins:sunmi:sunmiperipher:plugin-sunmi-docker-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-camera-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-external-lib",
    ":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-legacycamera-lib",
    ":plugins:sunmi:tms:plugin-sunmi-device-lib",
    ":plugins:sunmi:tms:plugin-sunmi-kiosk-lib",
    ":plugins:sunmi:tms:plugin-sunmi-network-lib",
    ":plugins:sunmi:tms:plugin-sunmi-software-lib",
    ":plugins:sunmi:tms:plugin-sunmi-system-lib",
)
fun testTask(path: String) = if (path in developmentModules) "testDevelopmentDebugUnitTest" else "testDebugUnitTest"
val exported = exporters.map { path ->
    project(path).layout.buildDirectory.file("exports/${testTask(path)}/contract.json")
}
val buildCatalog = tasks.register<JavaExec>("exportContracts") {
    dependsOn(exporters.map { "$it:${testTask(it)}" })
    inputs.files(exported)
    mainClass.set(application.mainClass)
    classpath = sourceSets.main.get().runtimeClasspath
    args(rootProject.file("generated/hal").absolutePath, layout.buildDirectory.dir("variants").get().asFile.absolutePath)
    args(exported.map { it.get().asFile.absolutePath })
}
tasks.register("generateHalCatalog") { dependsOn(buildCatalog) }
tasks.register("generateHalSchemas") { dependsOn(buildCatalog) }
tasks.register("validateHalDescriptors") {
    dependsOn(buildCatalog, "test", ":shared:hal-interfaces:test", ":shared:hal-descriptors:test", ":shared:hal-descriptor-fixture:test")
}
