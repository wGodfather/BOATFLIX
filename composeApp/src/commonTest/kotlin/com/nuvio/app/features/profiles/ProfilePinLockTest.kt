package com.nuvio.app.features.profiles

import com.nuvio.app.opensLockedProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProfilePinLockTest {
    @Test
    fun onlyTheRightPinOfTheSameProfileMatches() {
        val stored = createProfilePinPayload(profileIndex = 1, pin = "1234", profileUpdatedAt = "")
        assertTrue(stored.matchesPin(1, "1234"))
        assertFalse(stored.matchesPin(1, "1235"))
        assertFalse(stored.matchesPin(2, "1234"))
        assertEquals(64, stored.digest.length)
        assertNotEquals(stored.digest, createProfilePinPayload(1, "1234", "").digest, "every profile gets its own salt")
    }

    @Test
    fun aPinStoredBeforeTheHashWasRepeatedStillWorks() {
        val old = CachedProfilePinPayload(salt = "abc", digest = ProfilePinCrypto.sha256Hex("profile:2:abc:0000"))
        assertTrue(old.matchesPin(2, "0000"))
        assertFalse(old.matchesPin(2, "0001"))
    }

    @Test
    fun wrongAttemptsCloseThePinPadForLongerAndLonger() {
        assertEquals(listOf(0L, 0L, 0L, 0L), (1..4).map(::profilePinLockMs))
        assertEquals(listOf(30_000L, 60_000L, 120_000L), (5..7).map(::profilePinLockMs))
        assertEquals(15 * 60_000L, profilePinLockMs(100))

        var stored = CachedProfilePinPayload(salt = "s", digest = "d")
        repeat(5) { stored = stored.afterWrongPin(nowEpochMs = 1_000L) }
        assertEquals(30_000L, stored.remainingLockMs(1_000L))
        assertEquals(1L, stored.remainingLockMs(30_999L))
        assertEquals(0L, stored.remainingLockMs(31_000L))
    }

    @Test
    fun aClockThatWasSetBackDoesNotLockForEver() {
        val stored = CachedProfilePinPayload(salt = "s", digest = "d", lockedUntilEpochMs = 100L * 24 * 60 * 60 * 1000)
        assertEquals(0L, stored.remainingLockMs(nowEpochMs = 0L))
    }

    @Test
    fun aLockedProfileThatTakesOverAfterADeletionStillAsksForItsPin() {
        val locked = NuvioProfile(profileIndex = 1, pinEnabled = true)
        assertTrue(opensLockedProfile(active = locked, activeBeforeEdit = 2))
        assertTrue(opensLockedProfile(active = locked, activeBeforeEdit = null))
        assertFalse(opensLockedProfile(active = locked, activeBeforeEdit = 1), "it is open already")
        assertFalse(opensLockedProfile(active = locked.copy(pinEnabled = false), activeBeforeEdit = 2))
        assertFalse(opensLockedProfile(active = null, activeBeforeEdit = 2))
    }

    @Test
    fun newProfilesGetAColorNobodyHas() {
        assertEquals(PROFILE_COLORS[0], unusedProfileColor(emptyList()))
        val taken = listOf(
            NuvioProfile(profileIndex = 1, avatarColorHex = PROFILE_COLORS[0].lowercase()),
            NuvioProfile(profileIndex = 2, avatarColorHex = PROFILE_COLORS[1]),
        )
        assertEquals(PROFILE_COLORS[2], unusedProfileColor(taken))
        assertTrue(unusedProfileColor(PROFILE_COLORS.map { NuvioProfile(avatarColorHex = it) }) in PROFILE_COLORS)
    }
}
