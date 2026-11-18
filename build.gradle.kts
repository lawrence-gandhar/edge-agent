// Root project: plugin versions are declared once in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kover)
}

// Coverage of the code the hardening phase gates on (docs/phases/PHASE_10_HARDENING.md section 9): the unit tests of
// every JVM module are merged, and the report counts only the four modules with a coverage target.
dependencies {
    listOf(":domain", ":execution", ":core:security", ":tools:registry", ":workflow", ":agents", ":ai:runtime", ":core:common", ":voice:runtime")
        .forEach { kover(project(it)) }
}

kover {
    reports {
        filters {
            includes {
                packages(
                    "com.personal.edgeagent.domain",
                    "com.personal.edgeagent.execution",
                    "com.personal.edgeagent.core.security",
                    "com.personal.edgeagent.tools.registry",
                )
            }
        }
        verify {
            rule("Hardening coverage target: 80 percent of lines") { minBound(80) }
        }
    }
}
