plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.core.datastore"
}

dependencies {
    api(project(":domain"))
    implementation(libs.androidx.datastore.preferences)

    testImplementation(project(":core:testing"))
    testImplementation(libs.turbine)
}
