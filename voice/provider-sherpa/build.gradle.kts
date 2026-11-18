plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.voice.sherpa"

    sourceSets {
        // The engine's own Kotlin API, vendored unchanged at a pinned release (vendor/sherpa-onnx/VENDORED.md, ADR-043).
        // It lives outside src/main/kotlin so the architecture and static-analysis rules, which cover the app's own
        // code, do not read someone else's. The native libraries are in the default src/main/jniLibs.
        getByName("main").kotlin.directories.add("vendor/sherpa-onnx/kotlin")
    }
}

dependencies {
    api(project(":voice:runtime"))
    implementation(libs.kotlinx.coroutines.android)
}
