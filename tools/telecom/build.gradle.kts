plugins {
    id("edgeagent.android.library")
    id("edgeagent.hilt")
}

android {
    namespace = "com.personal.edgeagent.tools.telecom"
}

dependencies {
    api(project(":domain"))
    implementation(project(":core:platform"))
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
}
