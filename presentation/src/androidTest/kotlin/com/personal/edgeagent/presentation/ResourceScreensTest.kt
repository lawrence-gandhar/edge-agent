package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ResourceStatus
import com.personal.edgeagent.domain.resource.ThermalLevel
import com.personal.edgeagent.presentation.resources.RESOURCES_TITLE
import com.personal.edgeagent.presentation.resources.ResourceCard
import com.personal.edgeagent.presentation.resources.ResourceText
import com.personal.edgeagent.presentation.settings.BOOT_RECOVERY_LABEL
import com.personal.edgeagent.presentation.settings.SettingsScreen
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ResourceScreensTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theResourceCardShowsTheConditionAndWhatItAllows() {
        val hot = ResourceStatus(
            ResourceSnapshot(thermal = ThermalLevel.SEVERE, batteryPercent = 55),
            ResourceBudget(
                1, 0, allowModelLoad = false, allowBackgroundWork = false, unloadModel = true, reason = "Too hot",
            ),
        )
        rule.setContent { EdgeAgentTheme { ResourceCard(ResourceText.of(hot)) } }
        rule.onNodeWithText(RESOURCES_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Heat: hot").assertIsDisplayed()
        rule.onNodeWithText("Allowed at once: 1 agents, 0 model requests").assertIsDisplayed()
        rule.onNodeWithText("Scheduled work: waits").assertIsDisplayed()
        rule.onNodeWithText("Too hot").assertIsDisplayed()
    }

    @Test
    fun theRestartRecoverySwitchStartsOffAndReportsTheChoice() {
        var chosen: Boolean? = null
        rule.setContent {
            EdgeAgentTheme {
                SettingsScreen(AppSettings(), onBack = {}, onNetworkPolicy = {}, onRecoverOnBoot = { chosen = it })
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(BOOT_RECOVERY_LABEL))
        rule.onNodeWithText(BOOT_RECOVERY_LABEL).assertIsDisplayed()
        rule.onNodeWithText(BOOT_RECOVERY_LABEL).performClick()
        assertEquals(true, chosen)
    }

    @Test
    fun theSwitchShowsTheSavedChoice() {
        var chosen: Boolean? = null
        rule.setContent {
            EdgeAgentTheme {
                val saved = AppSettings(recoverOnBoot = true)
                SettingsScreen(saved, onBack = {}, onNetworkPolicy = {}, onRecoverOnBoot = { chosen = it })
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(BOOT_RECOVERY_LABEL))
        rule.onNodeWithText(BOOT_RECOVERY_LABEL).performClick()
        assertEquals("turning it off is reported as off", false, chosen)
    }
}
