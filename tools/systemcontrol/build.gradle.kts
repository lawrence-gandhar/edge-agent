plugins {
    id("edgeagent.android.library")
    id("edgeagent.hilt")
}

android {
    namespace = "com.personal.edgeagent.tools.systemcontrol"
}

dependencies {
    api(project(":domain"))
    implementation(project(":tools:registry"))
    implementation(project(":core:platform"))
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}
