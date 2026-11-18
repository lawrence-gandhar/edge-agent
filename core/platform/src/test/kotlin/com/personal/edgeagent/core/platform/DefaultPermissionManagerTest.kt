package com.personal.edgeagent.core.platform

import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakePermissionStatusSource
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultPermissionManagerTest {
    private val source = FakePermissionStatusSource()

    @Test
    fun startsWithCurrentSourceState() {
        val manager = DefaultPermissionManager(source)
        assertEquals(PermissionStatus.DENIED, manager.statuses.value[AppPermission.ACCESSIBILITY])
    }

    @Test
    fun refreshPublishesNewState() = runTest {
        val manager = DefaultPermissionManager(source)
        manager.statuses.test {
            assertEquals(PermissionStatus.DENIED, awaitItem()[AppPermission.POST_NOTIFICATIONS])
            source.statuses = AppPermission.entries.associateWith { PermissionStatus.GRANTED }
            manager.refresh()
            assertEquals(PermissionStatus.GRANTED, awaitItem()[AppPermission.POST_NOTIFICATIONS])
        }
    }
}
