plugins {
    id("edgeagent.android.library")
    id("edgeagent.room")
}

android {
    namespace = "com.personal.edgeagent.core.database"

    sourceSets {
        // Exported schemas let MigrationTestHelper open the old database versions in instrumented tests.
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
}

dependencies {
    api(project(":domain"))
    implementation(project(":core:security"))

    androidTestImplementation(project(":execution"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
