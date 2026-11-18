package com.personal.edgeagent

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.verify.assertTrue

/** What every architecture rule reads: the production sources, found once, and a few helpers to filter them. */
internal val KoFileDeclaration.normalizedPath: String get() = path.replace('\\', '/')

// Build scripts (build-logic) are tooling, and vendored third-party sources (a folder named vendor with a VENDORED.md,
// pinned and hash-listed) are not ours, so both are outside these rules. The vendored engine is still imported only by
// its provider module (VoiceArchitectureTest).
internal val productionFiles: List<KoFileDeclaration> =
    Konsist.scopeFromProduction().files
        .filterNot { it.normalizedPath.contains("/build-logic/") || it.normalizedPath.contains("/vendor/") }

internal fun filesIn(module: String): List<KoFileDeclaration> =
    productionFiles.filter { it.normalizedPath.contains("/$module/src/main/") }

internal fun List<KoFileDeclaration>.assertNoImportStartingWith(vararg prefixes: String) =
    assertTrue { file -> file.imports.none { import -> prefixes.any(import.name::startsWith) } }
