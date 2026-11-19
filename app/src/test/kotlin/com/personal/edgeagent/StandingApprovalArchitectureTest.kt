package com.personal.edgeagent

import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

private const val ROOT = "com.personal.edgeagent"

/** "Always allow" (ADR-055) is written only by a person's tap in the Approval Centre. */
class StandingApprovalArchitectureTest {
    @Test
    fun standingApprovalsAreHeldOnlyByTheRegistryTheApprovalCentreAndTheBinding() {
        val allowed = listOf(
            "$ROOT.domain.security", "$ROOT.tools.registry", "$ROOT.core.testing",
            "$ROOT.presentation.approvals", "$ROOT.di",
        )
        productionFiles.filter { "StandingApprovals" in it.text }.assertTrue { file ->
            allowed.any { file.packagee?.name?.startsWith(it) == true }
        }
    }
}
