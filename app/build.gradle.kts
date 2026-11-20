import java.util.Properties

plugins {
    id("edgeagent.android.application")
    id("edgeagent.android.compose")
    id("edgeagent.hilt")
}

// The version the person sees ("1.0.7"): major.minor by hand, release raised by scripts/publish-update.ps1.
val releaseVersion: String = providers.fileContents(rootProject.layout.projectDirectory.file("version.properties"))
    .asText.map { text ->
        val values = Properties().apply { load(text.reader()) }
        listOf("major", "minor", "release").joinToString(".") { values.getProperty(it).trim() }
    }.get()

android {
    namespace = "com.personal.edgeagent"

    // The voice model zips in assets/ are already compressed; storing them as they are keeps the APK the same size
    // and lets the first-start copy stream them without unpacking twice.
    androidResources {
        noCompress += "zip"
    }

    // ADK and Koog bring many libraries that each ship the same bookkeeping files; none of them is read at runtime.
    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/io.netty.versions.properties",
                "META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/NOTICE*",
            )
        }
    }

    defaultConfig {
        applicationId = "com.personal.edgeagent"
        // Always rises, so a new APK installs over the old one as an update and keeps every setting and all data.
        // ponytail: minutes since 1970 (fits Int until the year 6000); pass -PversionCode=N to pin one.
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: (System.currentTimeMillis() / 60_000).toInt()
        versionName = releaseVersion
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(project(":presentation"))
    implementation(project(":domain"))
    implementation(project(":core:common"))
    implementation(project(":core:platform"))
    implementation(project(":core:security"))
    implementation(project(":execution"))
    implementation(project(":workflow"))
    implementation(project(":agents"))
    implementation(project(":ai:runtime"))
    implementation(project(":ai:provider-litert"))
    implementation(project(":ai:provider-gemini"))
    implementation(project(":ai:framework-adk"))
    implementation(project(":ai:framework-koog"))
    implementation(project(":remote:ollama"))
    implementation(project(":update"))
    implementation(project(":voice:runtime"))
    implementation(project(":voice:provider-sherpa"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":tools:registry"))
    implementation(project(":tools:accessibility"))
    implementation(project(":tools:appactions"))
    implementation(project(":tools:telecom"))
    implementation(project(":tools:notifications"))
    implementation(project(":tools:systemcontrol"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime)

    testImplementation(project(":core:testing"))
    testImplementation(libs.junit)
    testImplementation(libs.konsist)
    testImplementation(libs.turbine)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.work.testing)
}

// ADK brings kxml2, a copy of the XmlPullParser API that Android already ships. R8 refuses a program class that
// implements a platform interface, so the release build fails with it; the platform's own parser is used instead.
// Only the app's own classpaths: Gradle's lint tooling needs the same classes and runs on a plain JVM.
configurations.matching { it.name.endsWith("RuntimeClasspath") || it.name.endsWith("CompileClasspath") }
    .configureEach { exclude(group = "net.sf.kxml", module = "kxml2") }

// The architecture tests (Konsist) read every module's source files, which Gradle cannot see. Declaring them as
// inputs means a source-only change, such as an unused forbidden import that compiles to identical bytecode, can
// never be answered from the build cache or an up-to-date check.
tasks.withType<Test>().configureEach {
    inputs.files(
        rootProject.fileTree(rootDir) {
            include("**/src/main/**/*.kt", "**/src/main/**/*.kts")
            exclude("**/build/**", "build-logic/**")
        },
    ).withPropertyName("konsistSources").withPathSensitivity(PathSensitivity.RELATIVE)
}
