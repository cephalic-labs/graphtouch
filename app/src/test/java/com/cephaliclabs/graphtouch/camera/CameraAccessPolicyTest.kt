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
    fun permissionResultMapsGrantedAndDenied() {
        assertEquals(
            CameraAccessState.GRANTED,
            CameraAccessPolicy.afterPermissionResult(granted = true),
        )
        assertEquals(
            CameraAccessState.DENIED,
            CameraAccessPolicy.afterPermissionResult(granted = false),
        )
    }

    @Test
    fun dismissedFirstPromptRemainsRetryableAndOffersSettings() {
        val afterDismiss = CameraAccessPolicy.afterPermissionResult(granted = false)
        assertEquals(CameraAccessState.DENIED, afterDismiss)
        assertEquals(
            CameraAccessState.DENIED,
            CameraAccessPolicy.afterResume(
                current = afterDismiss,
                granted = false,
            ),
        )
        assertTrue(CameraAccessPolicy.shouldOfferSettingsRecovery(afterDismiss))
    }

    @Test
    fun returningFromSettingsWithAskEveryTimeDoesNotLockUserOut() {
        val afterAskEveryTime = CameraAccessPolicy.afterResume(
            current = CameraAccessState.DENIED,
            granted = false,
        )
        assertEquals(CameraAccessState.DENIED, afterAskEveryTime)
        assertTrue(CameraAccessPolicy.shouldOfferSettingsRecovery(afterAskEveryTime))
        assertTrue(CameraAccessPolicy.statusMessage(afterAskEveryTime).contains("try again"))
    }

    @Test
    fun resumeKeepsFreshInstallUnrequested() {
        assertEquals(
            CameraAccessState.NOT_REQUESTED,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.NOT_REQUESTED,
                granted = false,
            ),
        )
    }

    @Test
    fun resumeAfterSettingsRecoversGrantedPermission() {
        assertEquals(
            CameraAccessState.GRANTED,
            CameraAccessPolicy.afterResume(
                current = CameraAccessState.DENIED,
                granted = true,
            ),
        )
    }

    @Test
    fun revokedPermissionBecomesDeniedWithRecovery() {
        val revoked = CameraAccessPolicy.afterResume(
            current = CameraAccessState.GRANTED,
            granted = false,
        )
        assertEquals(CameraAccessState.DENIED, revoked)
        assertTrue(CameraAccessPolicy.shouldOfferSettingsRecovery(revoked))
    }

    @Test
    fun settingsRecoveryIsOfferedForDeniedStateOnly() {
        assertFalse(
            CameraAccessPolicy.shouldOfferSettingsRecovery(CameraAccessState.NOT_REQUESTED),
        )
        assertFalse(
            CameraAccessPolicy.shouldOfferSettingsRecovery(CameraAccessState.GRANTED),
        )
        assertTrue(
            CameraAccessPolicy.shouldOfferSettingsRecovery(CameraAccessState.DENIED),
        )
    }

    @Test
    fun statusMessagesAreVisibleAndDistinct() {
        val messages = CameraAccessState.entries.map(CameraAccessPolicy::statusMessage)
        assertEquals(CameraAccessState.entries.size, messages.toSet().size)
        assertTrue(messages.all { it.isNotBlank() })
        assertTrue(
            CameraAccessPolicy.statusMessage(CameraAccessState.DENIED).contains("settings"),
        )
    }
}
