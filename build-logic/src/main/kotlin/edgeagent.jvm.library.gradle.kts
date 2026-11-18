// Convention plugin: pure Kotlin/JVM module (no Android dependencies) with static analysis and test dependencies.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("edgeagent.detekt")
}

kotlin {
    jvmToolchain(17)
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add("testImplementation", libs.findLibrary("junit").get())
    add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
    add("testImplementation", libs.findLibrary("turbine").get())
}
