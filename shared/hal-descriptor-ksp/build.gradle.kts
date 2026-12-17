plugins { alias(libs.plugins.kotlin.jvm) }

dependencies {
    implementation(project(":shared:hal-descriptors"))
    implementation("com.google.devtools.ksp:symbol-processing-api:${libs.versions.ksp.get()}")
}
