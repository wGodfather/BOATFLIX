package com.nuvio.app.core.auth

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionInvalidationPolicyTest {
    private class FakeFailure(val info: SessionErrorInfo) : Exception(info.text)

    private fun describe(error: Throwable): SessionErrorInfo =
        (error as? FakeFailure)?.info ?: SessionErrorInfo(statusCode = null, errorCode = null, text = error.message.orEmpty())

    private fun rest(status: Int, code: String, text: String = "") = SessionErrorInfo(status, code, text)

    @Test
    fun ordinaryRequestAuthErrorsOnlyTriggerASessionCheck() {
        assertTrue(SessionInvalidationPolicy.shouldVerifySession(rest(401, "PGRST301", "JWT expired")))
        assertTrue(SessionInvalidationPolicy.shouldVerifySession(rest(403, "42501", "permission denied for table")))
        assertFalse(SessionInvalidationPolicy.shouldVerifySession(rest(500, "XX000", "internal error")))
        assertFalse(SessionInvalidationPolicy.shouldVerifySession(rest(503, "", "service unavailable")))
        assertFalse(SessionInvalidationPolicy.shouldVerifySession(SessionErrorInfo(null, null, "Connection timed out")))
    }

    @Test
    fun requestWith401DoesNotSignOutWhenRefreshSucceeds() = runTest {
        var refreshes = 0
        val rejected = SessionInvalidationPolicy.isSessionRejected(
            refreshSession = { refreshes++ },
            describe = ::describe,
            sessionChangedSinceCheckStarted = { false },
        )
        assertFalse(rejected)
        assertEquals(1, refreshes)
    }

    @Test
    fun networkErrorsTimeoutsAndServerErrorsDuringRefreshNeverSignOut() = runTest {
        val failures = listOf<Throwable>(
            Exception("Unable to resolve host"),
            Exception("Request timeout has expired"),
            FakeFailure(rest(500, "unexpected_failure")),
            FakeFailure(rest(503, "")),
            FakeFailure(rest(429, "over_request_rate_limit")),
            FakeFailure(rest(401, "bad_jwt", "invalid JWT")),
            FakeFailure(rest(403, "", "forbidden")),
        )
        failures.forEach { failure ->
            val rejected = SessionInvalidationPolicy.isSessionRejected(
                refreshSession = { throw failure },
                describe = ::describe,
                sessionChangedSinceCheckStarted = { false },
            )
            assertFalse(rejected, "Should not sign out for ${failure.message}")
        }
    }

    @Test
    fun definitiveRefreshRejectionSignsOut() = runTest {
        listOf(
            rest(400, "refresh_token_not_found", "Invalid Refresh Token: Refresh Token Not Found"),
            rest(403, "user_not_found", "User from sub claim in JWT does not exist"),
            rest(404, "session_not_found", "Session not found"),
            rest(400, "invalid_grant", "Invalid Refresh Token: Revoked"),
        ).forEach { info ->
            val rejected = SessionInvalidationPolicy.isSessionRejected(
                refreshSession = { throw FakeFailure(info) },
                describe = ::describe,
                sessionChangedSinceCheckStarted = { false },
            )
            assertTrue(rejected, "Should sign out for ${info.errorCode}")
        }
    }

    @Test
    fun alreadyUsedRefreshTokenIsIgnoredWhenAParallelRefreshRotatedIt() = runTest {
        val alreadyUsed = FakeFailure(rest(400, "refresh_token_already_used"))
        assertFalse(
            SessionInvalidationPolicy.isSessionRejected(
                refreshSession = { throw alreadyUsed },
                describe = ::describe,
                sessionChangedSinceCheckStarted = { true },
            ),
        )
        assertTrue(
            SessionInvalidationPolicy.isSessionRejected(
                refreshSession = { throw alreadyUsed },
                describe = ::describe,
                sessionChangedSinceCheckStarted = { false },
            ),
        )
    }

    @Test
    fun localAccountDataIsClearedOnlyWhenADifferentAccountSignsIn() {
        assertEquals(AccountDataAction.Claim, SessionInvalidationPolicy.accountDataActionForSignIn(null, "user-a"))
        assertEquals(AccountDataAction.Keep, SessionInvalidationPolicy.accountDataActionForSignIn("user-a", "user-a"))
        assertEquals(
            AccountDataAction.WipeThenClaim,
            SessionInvalidationPolicy.accountDataActionForSignIn("user-a", "user-b"),
        )
    }

    @Test
    fun upgradedUserWithoutOwnerMarkerIsClaimedNeverWiped() {
        // A 1.43 install has no marker; the already signed-in account simply claims the local data.
        assertEquals(AccountDataAction.Claim, SessionInvalidationPolicy.accountDataActionForSignIn(null, "user-a"))
        assertEquals(AccountDataAction.Claim, SessionInvalidationPolicy.accountDataActionForSignIn("", "user-a"))
    }

    @Test
    fun guestInheritsNothingFromAForcedOutAccountButKeepsItsOwnData() {
        assertFalse(SessionInvalidationPolicy.guestMustClearAccountData(null))
        assertFalse(SessionInvalidationPolicy.guestMustClearAccountData(""))
        assertTrue(SessionInvalidationPolicy.guestMustClearAccountData("user-a"))
    }
}
