package com.nuvio.app.core.auth

import co.touchlab.kermit.Logger
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.network.classifyAuthError
import com.nuvio.app.core.network.messageResource
import com.nuvio.app.core.storage.LocalAccountDataCleaner
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

object AuthRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("AuthRepository")

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var initialized = false
    private var sessionStatusJob: Job? = null
    private var validatedRemoteUserId: String? = null
    private val sessionCheckMutex = Mutex()

    fun initialize() {
        if (initialized) return
        initialized = true

        val savedAnonId = AuthStorage.loadAnonymousUserId()
        if (savedAnonId != null) {
            _state.value = AuthState.Authenticated(
                userId = savedAnonId,
                email = null,
                isAnonymous = true,
            )
        }

        sessionStatusJob = scope.launch {
            SupabaseProvider.client.auth.sessionStatus.collect { status ->
                if (AuthStorage.loadAnonymousUserId() != null) return@collect
                when (status) {
                    is SessionStatus.Authenticated -> {
                        val user = status.session.user
                        val userId = user?.id.orEmpty()
                        if (!validateRemoteSession(userId)) return@collect
                        claimLocalAccountData(userId)
                        _state.value = AuthState.Authenticated(
                            userId = userId,
                            email = user?.email,
                            isAnonymous = false,
                        )
                    }
                    is SessionStatus.NotAuthenticated -> {
                        _state.value = AuthState.Unauthenticated
                    }
                    is SessionStatus.Initializing -> {
                        if (AuthStorage.loadAnonymousUserId() == null) {
                            _state.value = AuthState.Loading
                        }
                    }
                    is SessionStatus.RefreshFailure -> {
                        _state.value = AuthState.Unauthenticated
                    }
                }
            }
        }
    }

    private suspend fun validateRemoteSession(userId: String): Boolean {
        if (userId.isBlank() || validatedRemoteUserId == userId) return true

        return runCatching {
            SupabaseProvider.client.auth.retrieveUserForCurrentSession(false)
            validatedRemoteUserId = userId
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            if (!SessionInvalidationPolicy.shouldVerifySession(sessionErrorInfo(e))) {
                log.w(e) { "Unable to validate stored Supabase session; keeping cached auth state" }
                return true
            }
            if (isCurrentSessionRejected()) {
                log.w(e) { "Stored Supabase session was rejected on refresh; signing out and keeping local data" }
                clearLocalSessionAfterRemoteInvalidation()
                false
            } else {
                // The refresh did not reject the session; do not re-check on every session update.
                validatedRemoteUserId = userId
                log.w(e) { "Supabase session check failed but the session was not rejected; keeping auth state" }
                true
            }
        }
    }

    private suspend fun isCurrentSessionRejected(): Boolean {
        val auth = SupabaseProvider.client.auth
        val refreshTokenAtFailure = auth.currentSessionOrNull()?.refreshToken ?: return false
        return sessionCheckMutex.withLock {
            // Another check already refreshed the session while this one waited.
            if (auth.currentSessionOrNull()?.refreshToken != refreshTokenAtFailure) return@withLock false
            SessionInvalidationPolicy.isSessionRejected(
                refreshSession = { auth.refreshCurrentSession() },
                describe = ::sessionErrorInfo,
                sessionChangedSinceCheckStarted = {
                    auth.currentSessionOrNull()?.refreshToken != refreshTokenAtFailure
                },
            )
        }
    }

    private fun claimLocalAccountData(userId: String) {
        if (userId.isBlank()) return
        val previousOwner = runCatching { AuthStorage.loadAccountDataOwnerId() }.getOrNull()
        when (SessionInvalidationPolicy.accountDataActionForSignIn(previousOwner, userId)) {
            AccountDataAction.Keep -> Unit
            AccountDataAction.Claim -> runCatching { AuthStorage.saveAccountDataOwnerId(userId) }
            AccountDataAction.WipeThenClaim -> {
                log.i { "A different account signed in; clearing the previous account's local data" }
                runCatching { LocalAccountDataCleaner.wipe() }
                    .onSuccess { runCatching { AuthStorage.saveAccountDataOwnerId(userId) } }
                    .onFailure { error -> log.e(error) { "Failed to clear the previous account's local data" } }
            }
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    fun signInAnonymously() {
        _error.value = null
        val previousOwner = runCatching { AuthStorage.loadAccountDataOwnerId() }.getOrNull()
        if (SessionInvalidationPolicy.guestMustClearAccountData(previousOwner)) {
            // Also removes the owner marker, which lives in the account auth store.
            runCatching { LocalAccountDataCleaner.wipe() }
                .onFailure { error -> log.e(error) { "Failed to clear the previous account's local data" } }
        }
        val userId = Uuid.random().toString()
        AuthStorage.saveAnonymousUserId(userId)
        _state.value = AuthState.Authenticated(
            userId = userId,
            email = null,
            isAnonymous = true,
        )
    }

    /** Without an account server the request could only fail with a misleading "no connection" error. */
    private suspend fun accountBackendMissing(): Result<Unit>? {
        if (ServerConfigurationRepository.active.value.hasAccountBackend()) return null
        log.w { "Account sign-in requested, but this build has no account server configured" }
        _error.value = getString(Res.string.auth_account_backend_missing)
        return Result.failure(IllegalStateException("No account server is configured"))
    }

    suspend fun signUpWithEmail(email: String, password: String): Result<Unit> = accountBackendMissing() ?: runCatching {
        _error.value = null
        SupabaseProvider.client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
        }
        Unit
    }.onFailure { e ->
        log.e(e) { "Email sign-up failed" }
        _error.value = e.authErrorMessage(Res.string.auth_sign_up_failed)
    }

    suspend fun signInWithEmail(email: String, password: String): Result<Unit> = accountBackendMissing() ?: runCatching {
        _error.value = null
        SupabaseProvider.client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }.onFailure { e ->
        log.e(e) { "Email sign-in failed" }
        _error.value = e.authErrorMessage(Res.string.auth_sign_in_failed)
    }

    suspend fun signOut(): Result<Unit> {
        _error.value = null
        val anonymousRead = runCatching { AuthStorage.loadAnonymousUserId() }
        val wasAnonymous = anonymousRead.getOrNull() != null
        val anonymousClear = runCatching { AuthStorage.clearAnonymousUserId() }
        validatedRemoteUserId = null
        val remoteSignOut = if (wasAnonymous) {
            Result.success(Unit)
        } else {
            runCatching { SupabaseProvider.client.auth.signOut() }
        }

        val fallbackSessionClear = if (remoteSignOut.isFailure) {
            runCatching { SupabaseProvider.client.auth.clearSession() }
                .onFailure { error -> log.w(error) { "Failed to clear Supabase session after sign-out failure" } }
        } else {
            Result.success(Unit)
        }
        val localCleanup = runCatching { LocalAccountDataCleaner.wipe() }
        _state.value = AuthState.Unauthenticated

        val failure = anonymousRead.exceptionOrNull()
            ?: anonymousClear.exceptionOrNull()
            ?: remoteSignOut.exceptionOrNull()
            ?: fallbackSessionClear.exceptionOrNull()
            ?: localCleanup.exceptionOrNull()
        val cancellation = remoteSignOut.exceptionOrNull() as? CancellationException
            ?: fallbackSessionClear.exceptionOrNull() as? CancellationException
        if (cancellation != null) throw cancellation
        return if (failure == null) {
            Result.success(Unit)
        } else {
            log.e(failure) { "Sign-out did not complete cleanly; all local cleanup steps were attempted" }
            _error.value = runCatching {
                failure.authErrorMessage(Res.string.auth_sign_out_failed)
            }.getOrDefault("Sign out failed")
            Result.failure(failure)
        }
    }

    suspend fun prepareForServerSwitch(): Result<Unit> {
        _error.value = null
        val anonymousClear = runCatching { AuthStorage.clearAnonymousUserId() }
        validatedRemoteUserId = null
        val sessionClear = runCatching { SupabaseProvider.client.auth.clearSession() }
        _state.value = AuthState.Unauthenticated
        val failure = anonymousClear.exceptionOrNull() ?: sessionClear.exceptionOrNull()
        val cancellation = sessionClear.exceptionOrNull() as? CancellationException
        if (cancellation != null) throw cancellation
        return if (failure == null) Result.success(Unit) else Result.failure(failure)
    }

    fun reinitialize() {
        sessionStatusJob?.cancel()
        sessionStatusJob = null
        initialized = false
        validatedRemoteUserId = null
        _state.value = AuthState.Loading
        initialize()
    }

    /**
     * Called when an ordinary request failed. The failure alone never signs out: an auth-looking
     * error only triggers a session refresh, and only a definitive rejection of that refresh does.
     */
    suspend fun signOutIfSessionInvalid(error: Throwable, source: String): Boolean {
        if (error is CancellationException) return false
        if (!SessionInvalidationPolicy.shouldVerifySession(sessionErrorInfo(error))) return false
        if (!isCurrentSessionRejected()) {
            log.w(error) { "$source failed, but the Supabase session was not rejected; staying signed in" }
            return false
        }

        log.w(error) { "$source failed and the Supabase session was rejected on refresh; signing out and keeping local data" }
        clearLocalSessionAfterRemoteInvalidation()
        return true
    }

    /**
     * Forced sign-out: removes only the session credentials. Local library, history and profiles stay,
     * so signing in again with the same account continues where it was. A different account signing in
     * clears them at that moment (see [claimLocalAccountData]).
     */
    private suspend fun clearLocalSessionAfterRemoteInvalidation() {
        _error.value = null
        AuthStorage.clearAnonymousUserId()
        validatedRemoteUserId = null
        runCatching {
            SupabaseProvider.client.auth.clearSession()
        }.onFailure { e ->
            log.w(e) { "Failed to clear Supabase session after remote invalidation; continuing local reset" }
        }
        _state.value = AuthState.Unauthenticated
    }

    suspend fun deleteAccount(): Result<Unit> = runCatching {
        _error.value = null
        SupabaseProvider.client.functions.invoke("delete-account")
        SupabaseProvider.client.auth.signOut()
        validatedRemoteUserId = null
        try {
            LocalAccountDataCleaner.wipe()
        } finally {
            _state.value = AuthState.Unauthenticated
        }
    }.onFailure { e ->
        log.e(e) { "Account deletion failed" }
        _error.value = e.authErrorMessage(Res.string.auth_account_deletion_failed)
    }

    fun clearError() {
        _error.value = null
    }

    private fun sessionErrorInfo(error: Throwable): SessionErrorInfo {
        val restError = error.findCause<RestException>()
        val text = buildString {
            append(error.message.orEmpty())
            if (restError != null) {
                append(' ')
                append(restError.error)
                append(' ')
                append(restError.description)
            }
        }
        return SessionErrorInfo(
            statusCode = restError?.statusCode,
            errorCode = restError?.error,
            text = text,
        )
    }

    private inline fun <reified T : Throwable> Throwable.findCause(): T? {
        var current: Throwable? = this
        while (current != null) {
            if (current is T) return current
            current = current.cause
        }
        return null
    }

    /** Localized text for a failed account request; the server and library text is only logged. */
    private suspend fun Throwable.authErrorMessage(fallback: StringResource): String {
        val restError = findCause<RestException>()
        val category = classifyAuthError(this, restError?.error, restError?.statusCode, restError?.description)
        return getString(category?.messageResource() ?: fallback)
    }
}
