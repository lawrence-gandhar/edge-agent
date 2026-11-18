plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.ai.adk"

    // ADK logs through android.util.Log; on the JVM there is no Android, so those calls return defaults.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":ai:runtime"))
    implementation(libs.adk.core.android)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":core:testing"))
}
