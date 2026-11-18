package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.presentation.components.BACK_LABEL
import com.personal.edgeagent.presentation.dashboard.CapabilityUi
import com.personal.edgeagent.presentation.dashboard.DashboardScreen
import com.personal.edgeagent.presentation.dashboard.DashboardUiState
import com.personal.edgeagent.presentation.dashboard.LOCAL_ONLY_LABEL
import com.personal.edgeagent.presentation.navigation.Destination
import com.personal.edgeagent.presentation.permissions.GRANTED_LABEL
import com.personal.edgeagent.presentation.permissions.GRANT_LABEL
import com.personal.edgeagent.presentation.permissions.NOT_GRANTED_LABEL
import com.personal.edgeagent.presentation.permissions.OPEN_SETTINGS_LABEL
import com.personal.edgeagent.presentation.permissions.PermissionRowUi
import com.personal.edgeagent.presentation.permissions.PermissionsScreen
import com.personal.edgeagent.presentation.settings.SettingsScreen
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private fun permissionRow(permission: AppPermission, granted: Boolean, canRequest: Boolean) =
        PermissionRowUi(permission, "Title ${permission.name}", "Description", granted, canRequest)

    @Test
    fun dashboardShowsLocalOnlyCapabilitiesAndBattery() {
        val state = DashboardUiState(
            capabilities = listOf(
                CapabilityUi("Network available", available = true, detail = "Available"),
                CapabilityUi("Flashlight", available = false, detail = "No flash-capable camera"),
            ),
            battery = BatteryStatus(percent = 64, charging = true),
        )
        rule.setContent { EdgeAgentTheme { DashboardScreen(state, onNavigate = {}) } }
        rule.onNodeWithText(LOCAL_ONLY_LABEL).assertIsDisplayed()
        rule.onNodeWithText("64% (charging)").assertIsDisplayed()
        // The capability list is the last lazy item, so scroll to it first.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("1 of 2 available"))
        rule.onNodeWithText("1 of 2 available").assertIsDisplayed()
        // More screens in the list push this card down; scroll to the row being asserted, not just its header.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("No flash-capable camera"))
        rule.onNodeWithText("No flash-capable camera").assertIsDisplayed()
    }

    @Test
    fun dashboardNavigatesToTheTappedScreen() {
        var opened: Destination? = null
        rule.setContent {
            EdgeAgentTheme { DashboardScreen(DashboardUiState(emptyList(), null), onNavigate = { opened = it }) }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(Destination.Settings.title))
        rule.onNodeWithText(Destination.Settings.title).performClick()
        assertEquals(Destination.Settings, opened)
    }

    @Test
    fun permissionsScreenReflectsGrantedAndMissingState() {
        val rows = listOf(
            permissionRow(AppPermission.POST_NOTIFICATIONS, granted = true, canRequest = false),
            permissionRow(AppPermission.ACCESSIBILITY, granted = false, canRequest = false),
        )
        rule.setContent {
            EdgeAgentTheme { PermissionsScreen(rows, onBack = {}, onGrant = {}, onOpenSettings = {}) }
        }
        rule.onNodeWithText(GRANTED_LABEL).assertIsDisplayed()
        rule.onNodeWithText(NOT_GRANTED_LABEL).assertIsDisplayed()
        rule.onAllNodesWithText(GRANT_LABEL).assertCountEquals(0)
    }

    @Test
    fun permissionsScreenOffersInAppGrantOnlyWhenPossibleAndAlwaysSettings() {
        var granted: AppPermission? = null
        var settings: AppPermission? = null
        val rows = listOf(permissionRow(AppPermission.POST_NOTIFICATIONS, granted = false, canRequest = true))
        rule.setContent {
            EdgeAgentTheme {
                PermissionsScreen(rows, onBack = {}, onGrant = { granted = it }, onOpenSettings = { settings = it })
            }
        }
        rule.onNodeWithText(GRANT_LABEL).performClick()
        rule.onNodeWithText(OPEN_SETTINGS_LABEL).performClick()
        assertEquals(AppPermission.POST_NOTIFICATIONS, granted)
        assertEquals(AppPermission.POST_NOTIFICATIONS, settings)
    }

    @Test
    fun permissionsBackButtonInvokesCallback() {
        var backs = 0
        rule.setContent {
            EdgeAgentTheme { PermissionsScreen(emptyList(), onBack = { backs++ }, onGrant = {}, onOpenSettings = {}) }
        }
        rule.onNodeWithText(BACK_LABEL).performClick()
        assertEquals(1, backs)
    }

    @Test
    fun settingsScreenReportsSelectedNetworkPolicy() {
        var selected: NetworkPolicy? = null
        rule.setContent {
            EdgeAgentTheme { SettingsScreen(AppSettings(), onBack = {}, onNetworkPolicy = { selected = it }) }
        }
        rule.onNode(hasText("Disabled")).performClick()
        assertEquals(NetworkPolicy.DISABLED, selected)
        rule.onNodeWithText("Concurrent agents: 4").assertIsDisplayed()
    }
}
