package com.personal.edgeagent.core.platform

import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class DefaultPermissionManager(private val source: PermissionStatusSource) : PermissionManager {
    private val state = MutableStateFlow(source.read())

    override val statuses: StateFlow<Map<AppPermission, PermissionStatus>> get() = state

    override fun refresh() {
        state.value = source.read()
    }

    override fun canRequestInApp(permission: AppPermission): Boolean =
        when (permission) {
            AppPermission.POST_NOTIFICATIONS -> Sdk.atLeast(API_POST_NOTIFICATIONS_RUNTIME)
            AppPermission.RECORD_AUDIO, AppPermission.READ_CONTACTS, AppPermission.CALL_PHONE -> true
            else -> false
        }
}
