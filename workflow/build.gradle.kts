plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(project(":domain"))
    implementation(project(":execution"))
    implementation(project(":core:security"))

    testImplementation(project(":core:testing"))
}
