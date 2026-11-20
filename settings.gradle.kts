pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "android-agent"
include(
    ":app",
    ":presentation",
    ":domain",
    ":core:common",
    ":core:platform",
    ":core:database",
    ":core:datastore",
    ":core:security",
    ":core:testing",
    ":execution",
    ":workflow",
    ":agents",
    ":ai:runtime",
    ":voice:runtime",
    ":voice:provider-sherpa",
    ":ai:provider-litert",
    ":ai:provider-gemini",
    ":ai:framework-adk",
    ":ai:framework-koog",
    ":remote:ollama",
    ":update",
    ":tools:registry",
    ":tools:accessibility",
    ":tools:appactions",
    ":tools:notifications",
    ":tools:systemcontrol",
    ":tools:telecom",
)
