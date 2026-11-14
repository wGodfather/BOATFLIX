package com.nuvio.app.core.auth

import kotlinx.coroutines.CancellationException

/** The parts of a failed backend call that the sign-out policy looks at. */
internal data class SessionErrorInfo(
    val statusCode: Int?,
    val errorCode: String?,
    val text: String,
)

internal enum class AccountDataAction { Keep, Claim, WipeThenClaim }

/**
 * Decides when the app may treat the Supabase session as gone.
 *
 * A failed ordinary request (any status, including 401/403) never signs the user out by itself;
 * at most it triggers a refresh of the session. Only the refresh step failing with a definitive
 * auth error rejects the session. Network errors, timeouts and 5xx never do.
 */
internal object SessionInvalidationPolicy {
    private const val REFRESH_TOKEN_ALREADY_USED = "refresh_token_already_used"

    private val definitiveSessionErrorCodes = setOf(
        "refresh_token_not_found",
        REFRESH_TOKEN_ALREADY_USED,
        "session_not_found",
        "session_expired",
        "user_not_found",
        "user_banned",
    )

    /** Whether a failed ordinary request is worth checking the session for. */
    fun shouldVerifySession(error: SessionErrorInfo): Boolean {
        if (error.statusCode == 401 || error.statusCode == 403) return true
        val code = error.errorCode?.lowercase()
        if (code != null && code in definitiveSessionErrorCodes) return true
        val text = error.text.lowercase()
        return (
            "jwt" in text &&
                ("invalid" in text || "expired" in text || "malformed" in text)
            ) || (
            "user" in text &&
                ("does not exist" in text || "not found" in text || "deleted" in text)
            ) || (
            "foreign key" in text &&
                ("auth.users" in text || "user_id" in text)
            )
    }

    /** Whether a failure of the session refresh itself means the session is definitively rejected. */
    fun isDefinitiveRefreshRejection(error: SessionErrorInfo): Boolean {
        val status = error.statusCode ?: return false
        if (status !in 400..499 || status == 408 || status == 429) return false
        val code = error.errorCode?.lowercase() ?: return false
        if (code in definitiveSessionErrorCodes) return true
        return code == "invalid_grant" && "refresh token" in error.text.lowercase()
    }

    /**
     * Refreshes the session and reports whether the server definitively rejected it.
     * [sessionChangedSinceCheckStarted] guards against a parallel refresh having rotated the token first.
     */
    suspend fun isSessionRejected(
        refreshSession: suspend () -> Unit,
        describe: (Throwable) -> SessionErrorInfo,
        sessionChangedSinceCheckStarted: () -> Boolean,
    ): Boolean {
        val failure = try {
            refreshSession()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            error
        } ?: return false
        val info = describe(failure)
        if (!isDefinitiveRefreshRejection(info)) return false
        if (info.errorCode?.lowercase() == REFRESH_TOKEN_ALREADY_USED && sessionChangedSinceCheckStarted()) {
            return false
        }
        return true
    }

    /**
     * Local account data (library, history, profiles) survives a forced sign-out. It is cleared only
     * when a different account signs in on this device.
     */
    fun accountDataActionForSignIn(previousOwnerId: String?, signedInUserId: String): AccountDataAction = when {
        previousOwnerId.isNullOrBlank() -> AccountDataAction.Claim
        previousOwnerId == signedInUserId -> AccountDataAction.Keep
        else -> AccountDataAction.WipeThenClaim
    }

    /**
     * The owner marker only ever holds a real account (anonymous sessions never set it). If one is
     * still stored when a guest session starts, that data was kept by a forced sign-out and belongs
     * to that account, so the guest must not inherit it.
     */
    fun guestMustClearAccountData(previousOwnerId: String?): Boolean = !previousOwnerId.isNullOrBlank()
}
