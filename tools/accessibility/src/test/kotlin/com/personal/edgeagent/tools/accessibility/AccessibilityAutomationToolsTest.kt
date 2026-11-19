package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeAccessibilityGateway
import com.personal.edgeagent.core.testing.aNode
import com.personal.edgeagent.core.testing.aSnapshot
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.GlobalAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityAutomationToolsTest {
    private val gateway = FakeAccessibilityGateway()
    private val connection = ConnectedService<AccessibilityGateway>().apply { connect(gateway) }
    private val tools = AccessibilityAutomationTools(connection, ownPackage = "com.personal.edgeagent")

    private fun screen(vararg nodes: com.personal.edgeagent.domain.tools.UiNode, pkg: String = "com.android.settings") {
        gateway.snapshot = AppResult.Success(aSnapshot(*nodes, pkg = pkg))
    }

    @Test
    fun notConnectedMeansPermissionRequiredForEveryOperation() = runTest {
        val offline = AccessibilityAutomationTools(ConnectedService(), "com.personal.edgeagent")
        assertTrue(offline.readScreen().errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.click("x").errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.typeText("x", "y").errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.globalAction("BACK").errorOrNull() is AppError.PermissionRequired)
        assertFalse(offline.clickElementByTextOrId("x"))
    }

    @Test
    fun readScreenReturnsSerializedSnapshot() = runTest {
        screen(aNode(text = "Network & internet", clickable = true))
        val json = tools.readScreen().getOrNull().orEmpty()
        assertTrue(json.contains("com.android.settings"))
        assertTrue(json.contains("Network & internet"))
    }

    @Test
    fun getScreenContentWrapsFailureAsJsonError() = runTest {
        gateway.snapshot = failure(AppError.Unavailable("No readable window"))
        assertEquals("""{"error":"No readable window"}""", tools.getScreenContent())
    }

    @Test
    fun ownAppScreensAreNeverReadOrOperated() = runTest {
        screen(aNode(text = "Approve", clickable = true), pkg = "com.personal.edgeagent")
        assertTrue(tools.readScreen().errorOrNull() is AppError.Blocked)
        assertTrue(tools.click("Approve").errorOrNull() is AppError.Blocked)
        assertTrue(gateway.clicked.isEmpty())
    }

    @Test
    fun aClickWaitsForTheOtherAppToComeForwardAfterAnApproval() = runTest {
        screen(aNode(text = "Approve", clickable = true), pkg = "com.personal.edgeagent")
        val comesForward = launch {
            delay(2_000)
            screen(aNode(0, text = "Compose", clickable = true), pkg = "com.google.android.apps.messaging")
        }
        assertTrue(tools.click("Compose").getOrNull() != null)
        comesForward.join()
        assertEquals(listOf(0), gateway.clicked.map { it.index })
    }

    @Test
    fun clickPerformsOnUniqueClickableTarget() = runTest {
        screen(aNode(0, text = "Network & internet", clickable = true), aNode(1, text = "Battery", clickable = true))
        assertTrue(tools.click("network").getOrNull() != null)
        assertEquals(listOf(0), gateway.clicked.map { it.index })
    }

    @Test
    fun clickRejectsAmbiguousQueryWithoutActing() = runTest {
        screen(aNode(0, text = "OK", clickable = true), aNode(1, text = "OK", clickable = true))
        val error = tools.click("OK").errorOrNull()
        assertTrue(error is AppError.InvalidArgument)
        assertTrue(error!!.message.contains("ambiguous"))
        assertTrue(gateway.clicked.isEmpty())
    }

    @Test
    fun clickWithFirstTapsTheFirstOfSeveralMatches() = runTest {
        screen(aNode(0, text = "OK", clickable = true), aNode(1, text = "OK", clickable = true))
        assertTrue(tools.click("OK", first = true).getOrNull() != null)
        assertEquals(listOf(0), gateway.clicked.map { it.index })
    }

    @Test
    fun clickWithAvoidSkipsAControlThatMentionsIt() = runTest {
        screen(
            aNode(0, text = "Sponsored - Learn AI - play video", clickable = true),
            aNode(1, text = "Shape of You - play video", clickable = true),
        )
        assertTrue(tools.click("play video", first = true, avoid = "Sponsored").getOrNull() != null)
        assertEquals(listOf(1), gateway.clicked.map { it.index })
    }

    @Test
    fun clickWithWholeWordIgnoresControlsThatOnlyContainTheLetters() = runTest {
        screen(
            aNode(0, desc = "Display settings", clickable = true),
            aNode(1, desc = "Save to playlist", clickable = true),
            aNode(2, desc = "Play KOI FARIYAAD", clickable = true),
        )
        assertTrue(tools.click("Play", first = true, wholeWord = true).getOrNull() != null)
        assertEquals(listOf(2), gateway.clicked.map { it.index })
    }

    @Test
    fun clickIgnoresNonClickableAndDisabledNodes() = runTest {
        screen(aNode(0, text = "Label"), aNode(1, text = "Label2", clickable = true, enabled = false))
        assertTrue(tools.click("Label").errorOrNull() is AppError.Unavailable)
        assertTrue(tools.click("Label2").errorOrNull() is AppError.Unavailable)
    }

    @Test
    fun sensitiveTargetNeedsApprovalAndThenProceeds() = runTest {
        screen(aNode(0, text = "Delete all", clickable = true))
        assertTrue(tools.click("Delete all").errorOrNull() is AppError.ApprovalRequired)
        assertTrue(gateway.clicked.isEmpty())
        assertTrue(tools.click("Delete all", approved = true).getOrNull() != null)
        assertEquals(1, gateway.clicked.size)
    }

    @Test
    fun financialTargetIsBlockedEvenWhenApproved() = runTest {
        screen(aNode(0, text = "Pay now", clickable = true))
        assertTrue(tools.click("Pay now", approved = true).errorOrNull() is AppError.Blocked)
        assertTrue(gateway.clicked.isEmpty())
    }

    @Test
    fun specSignatureCannotBypassApproval() = runTest {
        screen(aNode(0, text = "Send", clickable = true))
        assertFalse(tools.clickElementByTextOrId("Send"))
        assertTrue(gateway.clicked.isEmpty())
    }

    @Test
    fun typeTextOnlyTargetsEditableFieldsAndNeverPasswords() = runTest {
        screen(
            aNode(0, text = "Name", editable = true),
            aNode(1, text = "Password", editable = true, password = true),
        )
        assertTrue(tools.typeText("Name", "Ada").getOrNull() != null)
        assertEquals("Ada", gateway.typed.single().second)
        assertTrue(tools.typeText("Password", "x").errorOrNull() is AppError.Unavailable)
        assertEquals(1, gateway.typed.size)
    }

    @Test
    fun globalActionParsesNamesAndRejectsUnknown() = runTest {
        assertTrue(tools.globalAction("back").getOrNull() != null)
        assertTrue(tools.globalAction("scroll forward").getOrNull() != null)
        assertEquals(listOf(GlobalAction.BACK, GlobalAction.SCROLL_FORWARD), gateway.performed)
        assertTrue(tools.globalAction("explode").errorOrNull() is AppError.InvalidArgument)
    }

    @Test
    fun gatewayFailuresSurfaceThroughTheBooleanWrappers() = runTest {
        screen(aNode(0, text = "Wi-Fi", clickable = true))
        gateway.actionResult = failure(AppError.Unavailable("stale"))
        assertFalse(tools.clickElementByTextOrId("Wi-Fi"))
        assertFalse(tools.performGlobalAction("HOME"))
    }
}
