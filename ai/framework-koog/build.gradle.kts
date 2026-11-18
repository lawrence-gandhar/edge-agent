plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.ai.koog"
}

dependencies {
    api(project(":ai:runtime"))
    implementation(libs.koog.agents.core)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":core:testing"))
}
