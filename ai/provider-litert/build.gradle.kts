plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.ai.litert"
}

dependencies {
    api(project(":ai:runtime"))
    implementation(libs.litertlm.android)
    implementation(libs.kotlinx.coroutines.android)
}
