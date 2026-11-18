package com.personal.edgeagent.domain.security

import java.time.Instant

/** How much harm a tool call could do; policy decisions are made on this. Ordered from least to most. */
enum class RiskLevel { LOW, MEDIUM, HIGH, CRITICAL }

/** What a tool changes in the world; the risk classifier raises the risk floor from this. */
enum class SideEffect { NONE, LOCAL_UI, EXTERNAL_APP, COMMUNICATION, DESTRUCTIVE, FINANCIAL }

@JvmInline
value class ApprovalId(val value: String)

enum class ApprovalStatus { PENDING, APPROVED, DENIED, EXPIRED, CONSUMED }

enum class ApprovalDecision { APPROVE, DENY }

/** What a tool call needs approved. The digest binds the approval to the exact arguments. */
data class ApprovalDraft(
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val displaySummary: String,
    val argsJson: String,
    val risk: RiskLevel,
)

/**
 * A request as the Approval Centre sees it. [nonce] is shown only there and is required to resolve the request,
 * so an agent that learns an [ApprovalId] still cannot approve it.
 */
data class ApprovalRequest(
    val id: ApprovalId,
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val displaySummary: String,
    val argsJson: String,
    val risk: RiskLevel,
    val createdAt: Instant,
    val expiresAt: Instant,
    val status: ApprovalStatus,
    val nonce: String,
)
