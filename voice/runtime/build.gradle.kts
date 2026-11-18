plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(project(":domain"))
    api(project(":core:common"))

    testImplementation(project(":core:testing"))
}
