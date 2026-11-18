plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.ai.gemini"
}

dependencies {
    api(project(":ai:runtime"))
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.kotlinx.coroutines.android)
}
