plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(project(":domain"))
    api(project(":ai:runtime"))
    implementation(project(":execution"))

    testImplementation(project(":core:testing"))
}
