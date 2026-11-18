// Convention plugin: Android library module with static analysis and the shared test dependencies.
plugins {
    id("com.android.library")
    id("edgeagent.detekt")
}

extensions.configure<com.android.build.api.dsl.LibraryExtension> {
    compileSdk = COMPILE_SDK
    defaultConfig {
        minSdk = MIN_SDK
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

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add("testImplementation", libs.findLibrary("junit").get())
    add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
}
