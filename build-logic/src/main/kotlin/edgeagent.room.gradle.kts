// Convention plugin: Room via KSP with exported schemas (needed for migration tests).
plugins {
    id("com.google.devtools.ksp")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add("api", libs.findLibrary("androidx-room-runtime").get())
    add("implementation", libs.findLibrary("androidx-room-ktx").get())
    add("ksp", libs.findLibrary("androidx-room-compiler").get())
}

extensions.configure<com.google.devtools.ksp.gradle.KspExtension> {
    arg("room.schemaLocation", "$projectDir/schemas")
}
