// Convention plugin: enables Jetpack Compose for an Android module and adds the shared Compose dependencies.
plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

extensions.configure<com.android.build.api.dsl.CommonExtension> {
    buildFeatures.compose = true
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add("implementation", platform(libs.findLibrary("androidx-compose-bom").get()))
    add("implementation", libs.findLibrary("androidx-compose-ui").get())
    add("implementation", libs.findLibrary("androidx-compose-material3").get())
    add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
    add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
    add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
    add("androidTestImplementation", platform(libs.findLibrary("androidx-compose-bom").get()))
    add("androidTestImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
}
