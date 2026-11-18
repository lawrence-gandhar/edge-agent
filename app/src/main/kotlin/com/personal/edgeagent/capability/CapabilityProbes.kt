package com.personal.edgeagent.capability

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.AppPermission

/** Probe for anything answerable with a yes/no check (hardware feature, API level, handler app, free space). */
class PredicateProbe(
    override val capability: Capability,
    private val unavailableReason: String,
    private val check: () -> Boolean,
) : CapabilityProbe {
    override suspend fun probe(): CapabilityState =
        if (check()) CapabilityState.Available else CapabilityState.Unavailable(unavailableReason)
}

/** Probe for user-granted permissions/accesses; when missing, tells the UI where the user must enable it. */
class PermissionProbe(
    override val capability: Capability,
    private val permission: AppPermission,
    private val source: PermissionStatusSource,
) : CapabilityProbe {
    override suspend fun probe(): CapabilityState =
        if (source.read()[permission] == PermissionStatus.GRANTED) {
            CapabilityState.Available
        } else {
            CapabilityState.NeedsUserAction(permission.settingsTarget)
        }
}
