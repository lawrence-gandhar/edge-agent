plugins {
    id("edgeagent.jvm.library")
}

dependencies {
    api(project(":domain"))
    api(project(":core:security"))
    api(project(":ai:runtime"))
    api(libs.kotlinx.coroutines.test)
    api(libs.junit)
}
