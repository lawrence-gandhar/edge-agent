plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.update"
}

dependencies {
    api(project(":domain"))
    implementation(project(":core:common"))
    implementation(libs.okhttp)
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
