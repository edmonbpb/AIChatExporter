package com.example

import com.example.config.CloudFeatures
import com.example.ui.navigation.shouldOfferSecurityEntry
import com.example.ui.navigation.shouldShowAuth
import com.example.ui.navigation.shouldShowVerification
import com.example.ui.navigation.workspaceMayOpen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one switch that decides whether the shipped app asks for an account at all. Both flags are
 * false for this release; these assertions are the witness, and a later re-enable flips them.
 */
class CloudFeaturesTest {

    @Test
    fun accountAndDriveAreDisabledForThisRelease() {
        assertFalse(CloudFeatures.ACCOUNT_ENABLED)
        assertFalse(CloudFeatures.DRIVE_BACKUP_ENABLED)
    }

    @Test
    fun withAccountsDisabledNoFormOrWaitOrOfferEverShows() {
        assertFalse(shouldShowAuth(signedIn = false, manualSignInRequested = true, signInRequiredOnStart = true, accountEnabled = false))
        assertFalse(shouldShowVerification("a@b.com", lockInWay = false, accountEnabled = false))
        assertFalse(
            shouldOfferSecurityEntry(
                signInRequiredOnStart = true,
                manualSignInRequested = true,
                appLockEnabled = true,
                deviceCredentialAvailable = true,
                accountEnabled = false
            )
        )
    }

    @Test
    fun withAccountsDisabledASharedLinkOpensTheWorkspaceWithoutAnAccount() {
        assertTrue(
            workspaceMayOpen(
                signedIn = false,
                manualSignInRequested = false,
                signInRequiredOnStart = true,
                pendingVerificationEmail = "a@b.com",
                lockInWay = false,
                accountEnabled = false
            )
        )
    }

    @Test
    fun withAccountsEnabledTheOldBehaviourIsUnchanged() {
        assertTrue(shouldShowAuth(signedIn = false, manualSignInRequested = false, signInRequiredOnStart = false, accountEnabled = true))
        assertTrue(shouldShowVerification("a@b.com", lockInWay = false, accountEnabled = true))
        assertFalse(
            workspaceMayOpen(
                signedIn = false,
                manualSignInRequested = false,
                signInRequiredOnStart = false,
                pendingVerificationEmail = null,
                lockInWay = false,
                accountEnabled = true
            )
        )
    }

    @Test
    fun withAccountsDisabledTheLockStillBlocksAnIncomingShare() {
        assertFalse(
            workspaceMayOpen(
                signedIn = false,
                manualSignInRequested = false,
                signInRequiredOnStart = false,
                pendingVerificationEmail = null,
                lockInWay = true,
                accountEnabled = false
            )
        )
        assertTrue(
            workspaceMayOpen(
                signedIn = false,
                manualSignInRequested = false,
                signInRequiredOnStart = false,
                pendingVerificationEmail = null,
                lockInWay = false,
                accountEnabled = false
            )
        )
    }
}