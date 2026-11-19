package com.personal.edgeagent.domain.security

import kotlinx.coroutines.flow.Flow

/**
 * Kinds of action the person chose to stop being asked about ("always allow", ADR-055). Only a tap in the Approval
 * Centre adds one; an agent can ask [covers], never [remember] (Konsist: referenced only from the registry, the
 * Approval Centre and DI). A kind is the tool plus, for tools that act on a named control, that name.
 */
interface StandingApprovals {
    /** The remembered kinds, readable text, for the screen that lets the person take one back. */
    val remembered: Flow<List<String>>

    suspend fun covers(toolName: String, argsJson: String): Boolean

    /** True when saved; false when this kind of action may never be remembered (destructive or financial). */
    suspend fun remember(toolName: String, argsJson: String): Boolean

    suspend fun forget(key: String)
}
