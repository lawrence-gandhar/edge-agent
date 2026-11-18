package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentSetting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.repository(configs: List<AgentConfig> = emptyList()) =
    testSettings(backgroundScope, configs).also { runCurrent() }

class SettingsTest {
    @Test
    fun aSettingCanNarrowTheToolsOfAnAgentButNeverWidenThem() {
        val descriptor = AgentDescriptors.device
        val narrowed = AgentSetting(descriptor, AgentConfig("device", true, toolNames = setOf("device.status")))
        assertEquals(setOf("device.status"), narrowed.tools)
        val widened = AgentSetting(
            descriptor, AgentConfig("device", true, toolNames = setOf("device.status", "sms.draft", "ui.click")),
        )
        assertEquals(setOf("device.status"), widened.tools)
        assertEquals(descriptor.allowedTools, AgentSetting(descriptor, AgentConfig("device", true)).tools)
    }

    @Test
    fun aChangeIsVisibleToTheNextRequestTheMomentItIsSaved() = runTest {
        val settings = repository()
        settings.setEnabled("device", false)
        assertFalse("no waiting for the store to echo it back", settings.settingFor("device").config.enabled)
        settings.setEnabled("device", true)
        assertTrue(settings.settingFor("device").config.enabled)
    }

    @Test
    fun theRepositoryAppliesTheSameRuleWhenSavingTools() = runTest {
        val settings = repository()
        settings.setTools("device", setOf("device.status", "ui.click"))
        runCurrent()
        assertEquals(setOf("device.status"), settings.settingFor("device").tools)
    }

    @Test
    fun aBlankPromptFallsBackToTheDefaultAndACustomOneIsUsed() = runTest {
        val settings = repository()
        settings.setPrompt("notifications", "   ")
        runCurrent()
        assertEquals(AgentDescriptors.notifications.defaultPrompt, settings.settingFor("notifications").prompt)
        settings.setPrompt("notifications", "Be terse.")
        runCurrent()
        assertEquals("Be terse.", settings.settingFor("notifications").prompt)
    }

    @Test
    fun concurrencyIsKeptBetweenOneAndFour() = runTest {
        val settings = repository()
        settings.setConcurrency("device", 99)
        runCurrent()
        assertEquals(4, settings.settingFor("device").config.maxConcurrency)
        settings.setConcurrency("device", 0)
        runCurrent()
        assertEquals(1, settings.settingFor("device").config.maxConcurrency)
    }

    @Test
    fun anAdapterThatCannotBeUsedIsNotSavedAndNullMeansTheDefault() = runTest {
        val settings = repository()
        settings.setAdapter("device", "off")
        runCurrent()
        assertNull(settings.settingFor("device").config.adapterId)
        settings.setAdapter("device", "native")
        runCurrent()
        assertEquals("native", settings.settingFor("device").config.adapterId)
        settings.setAdapter("device", null)
        runCurrent()
        assertNull(settings.settingFor("device").config.adapterId)
    }

    @Test
    fun aDisabledAgentIsNotInTheCatalogAndIsBackWhenSwitchedOn() = runTest {
        val settings = repository()
        val catalog = SpecialistCatalog(listOf(WorkflowAgentForTest), settings)
        runCurrent()
        assertEquals("on by default", "workflow", catalog.find("workflow")?.id)
        settings.setEnabled("workflow", false)
        runCurrent()
        assertNull(catalog.find("workflow"))
        settings.setEnabled("workflow", true)
        runCurrent()
        assertEquals("workflow", catalog.find("workflow")?.id)
    }

    @Test
    fun theListShowsEveryAgentWithItsEffectiveSettings() = runTest {
        val settings = repository(listOf(AgentConfig("apps", enabled = false)))
        val all = settings.agents.first()
        assertEquals(AgentDescriptors.all.map { it.id }, all.map { it.descriptor.id })
        assertFalse(all.first { it.descriptor.id == "apps" }.config.enabled)
        assertTrue(all.first { it.descriptor.id == "device" }.config.enabled)
    }

    @Test
    fun theCompositeCatalogAsksEachCatalogInOrder() = runTest {
        val settings = repository()
        val first = SpecialistCatalog(emptyList(), settings)
        val second = SpecialistCatalog(listOf(WorkflowAgentForTest), settings)
        settings.setEnabled("workflow", true)
        runCurrent()
        assertEquals("workflow", CompositeCatalog(listOf(first, second)).find("workflow")?.id)
        assertNull(CompositeCatalog(listOf(first, second)).find("nothing"))
    }
}

/** A bare agent with the workflow id, so catalog rules are tested without building a whole kit. */
private object WorkflowAgentForTest : com.personal.edgeagent.domain.agent.Agent {
    override val id = "workflow"
    override suspend fun run(
        input: com.personal.edgeagent.domain.agent.AgentInput,
        context: com.personal.edgeagent.domain.agent.AgentRunContext,
    ) = com.personal.edgeagent.domain.agent.AgentOutcome.Failure("n/a")
}
