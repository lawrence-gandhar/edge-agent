plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.core.platform"
}

dependencies {
    api(project(":domain"))
    implementation(project(":core:security"))
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
    testImplementation(libs.turbine)
}
