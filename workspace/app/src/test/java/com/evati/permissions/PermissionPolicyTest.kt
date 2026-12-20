package com.evati.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionPolicyTest {

    @Test
    fun api28_onlyRequestsForegroundLocation() {
        val decision = PermissionPolicy.evaluate(
            sdkInt = 28,
            status = PermissionPolicy.Status(
                fineLocationGranted = true,
                coarseLocationGranted = true,
                backgroundLocationGranted = false,
                notificationsGranted = false,
            ),
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, decision.step)
        assertEquals(emptyList<String>(), decision.permissionsToRequest)
        assertTrue(decision.canMonitorInForeground)
        assertNull(decision.warningMessage)
    }

    @Test
    fun coarseLocationOnly_satisfiesForegroundLocationWithoutInfiniteLoop() {
        val decision = PermissionPolicy.evaluate(
            sdkInt = 34,
            status = PermissionPolicy.Status(
                fineLocationGranted = false,
                coarseLocationGranted = true,
                backgroundLocationGranted = false,
                notificationsGranted = false,
            ),
        )
        assertEquals(PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION, decision.step)
        assertTrue(decision.canMonitorInForeground)
        assertNotNull(decision.warningMessage)
    }

    @Test
    fun api30_requestsForegroundThenBackground_andWarnsWithoutHardLock() {
        val step1 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(false, false, false, false),
        )
        assertEquals(PermissionPolicy.Step.REQUEST_FOREGROUND_LOCATION, step1.step)
        assertFalse(step1.canMonitorInForeground)

        val step2 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(true, true, false, false),
        )
        assertEquals(PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION, step2.step)
        assertEquals(listOf(PermissionPolicy.ACCESS_BACKGROUND_LOCATION), step2.permissionsToRequest)
        assertTrue(step2.canMonitorInForeground)
        assertNotNull(step2.warningMessage)

        val step3 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(true, true, true, false),
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, step3.step)
        assertTrue(step3.canMonitorInForeground)
        assertNull(step3.warningMessage)
    }

    @Test
    fun api34_requestsNotificationsAfterLocationPermissions() {
        val step3 = PermissionPolicy.evaluate(
            sdkInt = 34,
            status = PermissionPolicy.Status(true, true, true, false),
        )
        assertEquals(PermissionPolicy.Step.REQUEST_NOTIFICATIONS, step3.step)
        assertEquals(listOf(PermissionPolicy.POST_NOTIFICATIONS), step3.permissionsToRequest)
        assertTrue(step3.canMonitorInForeground)

        val done = PermissionPolicy.evaluate(
            sdkInt = 34,
            status = PermissionPolicy.Status(true, true, true, true),
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, done.step)
        assertTrue(done.canMonitorInForeground)
        assertNull(done.warningMessage)
    }
}
