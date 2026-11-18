plugins {
    id("edgeagent.jvm.library")
    alias(libs.plugins.kover)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
}
