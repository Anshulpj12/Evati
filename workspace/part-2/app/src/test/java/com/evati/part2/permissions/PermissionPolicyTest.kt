package com.evati.part2.permissions

import org.junit.Assert.assertEquals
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
                notificationsGranted = false
            )
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, decision.step)
        assertEquals(emptyList<String>(), decision.permissionsToRequest)
    }

    @Test
    fun api30_requestsForegroundThenBackground() {
        val step1 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(false, false, false, false)
        )
        assertEquals(PermissionPolicy.Step.REQUEST_FOREGROUND_LOCATION, step1.step)

        val step2 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(true, true, false, false)
        )
        assertEquals(PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION, step2.step)
        assertEquals(listOf(PermissionPolicy.ACCESS_BACKGROUND_LOCATION), step2.permissionsToRequest)

        val step3 = PermissionPolicy.evaluate(
            sdkInt = 30,
            status = PermissionPolicy.Status(true, true, true, false)
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, step3.step)
    }

    @Test
    fun api34_requestsNotificationsAfterLocationPermissions() {
        val step3 = PermissionPolicy.evaluate(
            sdkInt = 34,
            status = PermissionPolicy.Status(true, true, true, false)
        )
        assertEquals(PermissionPolicy.Step.REQUEST_NOTIFICATIONS, step3.step)
        assertEquals(listOf(PermissionPolicy.POST_NOTIFICATIONS), step3.permissionsToRequest)

        val done = PermissionPolicy.evaluate(
            sdkInt = 34,
            status = PermissionPolicy.Status(true, true, true, true)
        )
        assertEquals(PermissionPolicy.Step.ALL_GRANTED, done.step)
    }
}
