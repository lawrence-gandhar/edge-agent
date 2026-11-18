package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.isSuccess
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.core.security.Sensitivity
import com.personal.edgeagent.core.security.SensitiveActionLexicon
import com.personal.edgeagent.domain.tools.AccessibilityAutomation
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.domain.tools.UiNode
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Module 1: reads and operates other apps' screens through the accessibility service.
 * Rich results come from the [AccessibilityAutomation] methods; the four spec signatures below are thin wrappers.
 * It never acts on this app's own screens (so an agent cannot approve itself through the UI) and refuses
 * sensitive targets without approval, and financial ones always.
 */
class AccessibilityAutomationTools(
    connection: ConnectedService<AccessibilityGateway>,
    ownPackage: String,
    matcher: NodeMatcher = NodeMatcher(),
) : AccessibilityAutomation {
    private val targets = ScreenTargets(connection, matcher, ownPackage)

    override suspend fun readScreen(): AppResult<String> = targets.withGateway { gateway ->
        targets.snapshot(gateway).map(UiTreeSerializer::serialize)
    }

    override suspend fun click(query: String, approved: Boolean): AppResult<Unit> = targets.withGateway { gateway ->
        targets.find(gateway, query) { it.clickable && it.enabled }.andThen { node ->
            guardSensitivity(node, approved).andThen { gateway.click(node) }
        }
    }

    override suspend fun typeText(query: String, text: String): AppResult<Unit> = targets.withGateway { gateway ->
        targets.find(gateway, query) { it.editable && it.enabled }.andThen { gateway.setText(it, text) }
    }

    override suspend fun globalAction(name: String): AppResult<Unit> = targets.withGateway { gateway ->
        GlobalAction.parse(name)?.let { gateway.perform(it) }
            ?: failure(AppError.InvalidArgument("Unknown action '$name'. Use ${GlobalAction.entries.joinToString()}"))
    }

    // --- Spec signatures (Boolean / String) ---

    suspend fun getScreenContent(): String = readScreen().fold(onSuccess = { it }, onFailure = ::errorJson)

    suspend fun clickElementByTextOrId(query: String): Boolean = click(query).isSuccess

    suspend fun inputText(query: String, text: String): Boolean = typeText(query, text).isSuccess

    suspend fun performGlobalAction(action: String): Boolean = globalAction(action).isSuccess
}

private fun errorJson(error: AppError): String = buildJsonObject { put("error", error.message) }.toString()

private fun guardSensitivity(node: UiNode, approved: Boolean): AppResult<Unit> =
    when (SensitiveActionLexicon.classify(node.label)) {
        Sensitivity.NONE -> AppResult.Success(Unit)
        Sensitivity.SENSITIVE ->
            if (approved) {
                AppResult.Success(Unit)
            } else {
                failure(AppError.ApprovalRequired("'${node.label}' needs approval"))
            }
        Sensitivity.CRITICAL ->
            failure(AppError.Blocked("'${node.label}' looks financial and is never automated"))
    }
