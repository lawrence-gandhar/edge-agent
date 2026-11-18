// Convention plugin: Android application configuration. Compose/Hilt are separate conventions.
plugins {
    id("com.android.application")
    id("edgeagent.detekt")
}

extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
    compileSdk = COMPILE_SDK
    defaultConfig {
        minSdk = MIN_SDK
        targetSdk = TARGET_SDK
        testInstrumentationRunner = INSTRUMENTATION_RUNNER
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}
