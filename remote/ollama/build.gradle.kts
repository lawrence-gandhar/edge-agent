plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(project(":ai:runtime"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
