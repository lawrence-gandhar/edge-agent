plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(project(":domain"))

    testImplementation(project(":core:testing"))
}
