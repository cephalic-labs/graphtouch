package com.cephaliclabs.graphtouch.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraAccessPolicyTest {
    @Test
    fun initialCheckReflectsGrantedPermission() {
        assertEquals(
            CameraAccessState.GRANTED,
            CameraAccessPolicy.afterInitialCheck(granted = true),
        )
        assertEquals(
            CameraAccessState.NOT_REQUESTED,
            CameraAccessPolicy.afterInitialCheck(granted = false),
        )
    }

    @Test
    fun permissionResultDistinguishesRetryableAndPermanentDenial() {
        assertEquals(
            CameraAccessState.GRANTED,
            CameraAccessPolicy.afterPermissionResult(granted = true, canAskAgain = false),
        )
        assertEquals(
            CameraAccessState.DENIED_CAN_ASK_AGAIN,
            CameraAccessPolicy.afterPermissionResult(granted = false, canAskAgain = true),
        )
        assertEquals(
            CameraAccessState.DENIED_PERMANENTLY,
            CameraAccessPolicy.afterPermissionResult(granted = false, canAskAgain = false),
        )
    }

    @Test
    fun resumeKeepsFreshInstallUnrequested() {
        assertEquals(
            CameraAccessState.NOT_REQUESTED,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.NOT_REQUESTED,
                granted = false,
                canAskAgain = false,
            ),
        )
    }

    @Test
    fun resumeHandlesDenialBecomingPermanent() {
        assertEquals(
            CameraAccessState.DENIED_CAN_ASK_AGAIN,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.DENIED_CAN_ASK_AGAIN,
                granted = false,
                canAskAgain = true,
            ),
        )
        assertEquals(
            CameraAccessState.DENIED_PERMANENTLY,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.DENIED_CAN_ASK_AGAIN,
                granted = false,
                canAskAgain = false,
            ),
        )
    }

    @Test
    fun resumeAfterSettingsRecoversGrantedPermission() {
        assertEquals(
            CameraAccessState.GRANTED,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.DENIED_PERMANENTLY,
                granted = true,
                canAskAgain = false,
            ),
        )
    }

    @Test
    fun revokedPermissionReturnsToRequestableState() {
        assertEquals(
            CameraAccessState.NOT_REQUESTED,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.GRANTED,
                granted = false,
                canAskAgain = false,
            ),
        )
    }

    @Test
    fun onlyPermanentDenialRequiresSettingsAction() {
        assertFalse(CameraAccessPolicy.requiresSettingsAction(CameraAccessState.NOT_REQUESTED))
        assertFalse(CameraAccessPolicy.requiresSettingsAction(CameraAccessState.GRANTED))
        assertFalse(
            CameraAccessPolicy.requiresSettingsAction(
                CameraAccessState.DENIED_CAN_ASK_AGAIN,
            ),
        )
        assertTrue(
            CameraAccessPolicy.requiresSettingsAction(
                CameraAccessState.DENIED_PERMANENTLY,
            ),
        )
    }

    @Test
    fun statusMessagesAreVisibleAndDistinct() {
        val messages = CameraAccessState.entries.map(CameraAccessPolicy::statusMessage)
        assertEquals(CameraAccessState.entries.size, messages.toSet().size)
        assertTrue(messages.all { it.isNotBlank() })
    }
}
