plugins {
    id("edgeagent.android.library")
}

android {
    namespace = "com.personal.edgeagent.ai.adk"

    // ADK's libraries each ship the same bookkeeping files; none is read at runtime (same list as the app module).
    packaging {
        resources {
            excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/io.netty.versions.properties")
        }
    }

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
