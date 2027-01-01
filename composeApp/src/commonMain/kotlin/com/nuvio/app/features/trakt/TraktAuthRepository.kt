package com.nuvio.app.features.trakt

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

object TraktAuthRepository : TrackingAuthProvider {
    private const val BASE_URL = "https://api.trakt.tv"
    private const val DEVICE_ACTIVATE_URL = "https://auth.trakt.tv/activate"
    private const val API_VERSION = "2"

    private val log = Logger.withTag("TraktAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val unauthorizedRefreshGate = TraktUnauthorizedRefreshGate(
        currentAccessToken = { authState.accessToken },
        forceRefresh = { refreshTokenIfNeeded(force = true) },
    )

    private val _uiState = MutableStateFlow(TraktAuthUiState())
    val uiState: StateFlow<TraktAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.TRAKT,
        displayName = "Trakt",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.COMMENTS,
            TrackingCapability.RECOMMENDATIONS,
        ),
    )

    init {
        TrackingProviderRegistry.register(this)
    }

    private var hasLoaded = false
    private var currentProfileId: Int = 1
    private var profileGeneration: Long = 0L
    private var authState = TraktAuthState()
    private var devicePollingJob: Job? = null

    override fun ensureLoaded() {
        ensureLoaded(ProfileRepository.activeProfileId)
    }

    override fun onProfileChanged() {
        onProfileChanged(ProfileRepository.activeProfileId)
    }

    fun ensureLoaded(profileId: Int) {
        if (hasLoaded && currentProfileId == profileId) return
        loadFromDisk(profileId)
    }

    fun onProfileChanged(profileId: Int) {
        devicePollingJob?.cancel()
        loadFromDisk(profileId)
    }

    override fun clearLocalState() {
        devicePollingJob?.cancel()
        TraktWatchedShowSnapshotRepository.clear()
        hasLoaded = false
        currentProfileId = 1
        profileGeneration += 1L
        authState = TraktAuthState()
        publish()
    }

    override fun removeStoredProfile(profileId: Int) {
        TraktAuthStorage.removeProfile(profileId)
    }

    fun snapshot(profileId: Int = ProfileRepository.activeProfileId): TraktAuthUiState {
        ensureLoaded(profileId)
        return _uiState.value
    }

    fun hasRequiredCredentials(): Boolean =
        TraktConfig.CLIENT_ID.isNotBlank() && TraktConfig.REDIRECT_URI.isNotBlank()

    fun onConnectRequested(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (!hasRequiredCredentials()) {
            publish(errorMessage = localizedString(Res.string.trakt_missing_credentials))
            return null
        }

        // The media-center device flow works without a bundled client secret
        // or an unverified callback on Windows, Android and TV.
        return startDeviceAuthorization(profileId)
    }

    fun pendingAuthorizationUrl(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        return authState.pendingDeviceVerificationUrl
            ?.takeUnless { isDeviceAuthorizationExpired(authState) }
    }

    fun onCancelAuthorization(profileId: Int = ProfileRepository.activeProfileId) {
        ensureLoaded(profileId)
        devicePollingJob?.cancel()
        clearPendingAuthorization()
        persist(profileId)
        publish(statusMessage = null, errorMessage = null)
    }

    fun onCancelDeviceFlow(profileId: Int = ProfileRepository.activeProfileId) {
        onCancelAuthorization(profileId)
    }

    fun onAuthLaunchFailed(reason: String) {
        publish(errorMessage = reason)
    }

    // Device authorization completes through polling, never a custom-scheme URL.
    override fun handleAuthCallback(url: String): Boolean = false

    suspend fun authorizedHeaders(profileId: Int = currentProfileId): Map<String, String>? {
        ensureLoaded(profileId)
        if (!authState.isAuthenticated) return null

        val hasValidToken = refreshTokenIfNeeded(force = false, profileId = profileId)
        if (!hasValidToken) return null

        val accessToken = authState.accessToken?.trim().orEmpty()
        if (accessToken.isBlank()) return null

        return mapOf(
            "trakt-api-version" to API_VERSION,
            "trakt-api-key" to TraktConfig.CLIENT_ID,
            "Authorization" to "Bearer $accessToken",
        )
    }

    /**
     * Call when an authorised Trakt request sent with [rejectedHeaders] returned HTTP 401.
     * Forces one token refresh (shared by concurrent callers). A rejected refresh token clears
     * the credentials so the UI asks to reconnect; a transient failure keeps them.
     * Returns true when fresh headers from [authorizedHeaders] may be used for one retry.
     */
    suspend fun onUnauthorizedResponse(rejectedHeaders: Map<String, String>): Boolean {
        val rejectedAccessToken = traktBearerToken(rejectedHeaders) ?: return false
        if (!authState.isAuthenticated) return false
        log.w { "Trakt rejected an authorised request with HTTP 401; forcing a token refresh" }
        return unauthorizedRefreshGate.recover(rejectedAccessToken)
    }

    suspend fun refreshUserSettings(profileId: Int = currentProfileId): String? {
        ensureLoaded(profileId)
        val headers = authorizedHeaders(profileId) ?: return null
        val generation = profileGeneration
        val response = runCatching {
            httpGetTextWithHeaders(
                url = "$BASE_URL/users/settings",
                headers = headers,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to fetch Trakt user settings: ${error.message}" }
        }.getOrNull() ?: return null

        if (currentProfileId != profileId || profileGeneration != generation) return null

        val parsed = runCatching {
            json.decodeFromString<TraktUserSettingsResponse>(response)
        }.getOrNull() ?: return null

        authState = authState.copy(
            username = parsed.user?.username,
            userSlug = parsed.user?.ids?.slug,
        )
        persist(profileId)
        publish()
        return authState.username
    }

    fun onDisconnectRequested(profileId: Int = currentProfileId) {
        ensureLoaded(profileId)
        scope.launch {
            disconnect(profileId)
        }
    }

    private fun startDeviceAuthorization(profileId: Int): String? {
        val existingVerificationUrl = authState.pendingDeviceVerificationUrl
            ?.takeIf { authState.hasPendingDeviceAuthorization }
            ?.takeUnless { isDeviceAuthorizationExpired(authState) }
        if (existingVerificationUrl != null) {
            publish(
                isLoading = false,
                statusMessage = localizedString(Res.string.trakt_device_authorization_waiting),
                errorMessage = null,
            )
            startDevicePollingIfNeeded(profileId)
            return existingVerificationUrl
        }

        devicePollingJob?.cancel()
        clearPendingAuthorization()
        persist(profileId)
        publish(
            isLoading = true,
            statusMessage = localizedString(Res.string.trakt_device_authorization_starting),
            errorMessage = null,
        )
        val generation = profileGeneration
        scope.launch {
            requestDeviceAuthorization(profileId, generation)
        }
        return null
    }

    private suspend fun requestDeviceAuthorization(profileId: Int, generation: Long) {
        val body = json.encodeToString(
            TraktDeviceCodeRequest(clientId = TraktConfig.CLIENT_ID),
        )
        val response = runCatching {
            postTraktJson<TraktDeviceCodeResponse>(
                url = "$BASE_URL/oauth/device/code",
                body = body,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to start Trakt device authorization: ${error.message}" }
        }.getOrNull()
        if (currentProfileId != profileId || profileGeneration != generation) return

        val parsed = response?.body
        val deviceCode = parsed?.deviceCode?.takeIf { it.isNotBlank() }
        val userCode = parsed?.userCode?.takeIf { it.isNotBlank() }
        val verificationUrl = parsed?.verificationUrl?.takeIf { it.isNotBlank() }
            ?: parsed?.verificationUri?.takeIf { it.isNotBlank() }
            ?: DEVICE_ACTIVATE_URL
        if (response?.isSuccessful != true || deviceCode == null || userCode == null) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_device_authorization_failed),
            )
            return
        }

        val now = TraktPlatformClock.nowEpochMs()
        val expiresInSeconds = parsed.expiresIn?.coerceAtLeast(1) ?: 600
        authState = authState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = now,
            pendingDeviceCode = deviceCode,
            pendingDeviceUserCode = userCode,
            pendingDeviceVerificationUrl = verificationUrl,
            pendingDeviceIntervalSeconds = parsed.interval?.coerceAtLeast(1) ?: 5,
            pendingDeviceExpiresAtMillis = now + expiresInSeconds * 1_000L,
        )
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_device_authorization_waiting),
            errorMessage = null,
        )
        startDevicePollingIfNeeded(profileId)
    }

    private fun startDevicePollingIfNeeded(profileId: Int = currentProfileId) {
        if (currentProfileId != profileId) return
        if (!authState.hasPendingDeviceAuthorization) return
        if (isDeviceAuthorizationExpired(authState)) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                statusMessage = null,
                errorMessage = localizedString(Res.string.trakt_device_authorization_expired),
            )
            return
        }
        if (devicePollingJob?.isActive == true) return
        val deviceCode = authState.pendingDeviceCode ?: return
        val generation = profileGeneration
        devicePollingJob = scope.launch {
            pollDeviceAuthorization(deviceCode, profileId, generation)
        }
    }

    private suspend fun pollDeviceAuthorization(
        deviceCode: String,
        profileId: Int,
        generation: Long,
    ) {
        var intervalSeconds = authState.pendingDeviceIntervalSeconds?.coerceAtLeast(1) ?: 5
        while (true) {
            if (currentProfileId != profileId ||
                profileGeneration != generation ||
                authState.pendingDeviceCode != deviceCode ||
                authState.isAuthenticated
            ) {
                return
            }
            if (isDeviceAuthorizationExpired(authState)) {
                clearPendingAuthorization()
                persist(profileId)
                publish(
                    isLoading = false,
                    statusMessage = null,
                    errorMessage = localizedString(Res.string.trakt_device_authorization_expired),
                )
                return
            }

            delay(intervalSeconds.coerceAtLeast(1) * 1_000L)

            if (!isCurrentDeviceAuthorization(profileId, generation, deviceCode)) return
            if (isDeviceAuthorizationExpired(authState)) continue

            val result = try {
                redeemDeviceAuthorization(deviceCode)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w { "Failed to poll Trakt device authorization: ${error.message}" }
                // No answer is not a refusal: keep asking until the code expires.
                TraktDeviceTokenResult.Pending
            }

            if (!isCurrentDeviceAuthorization(profileId, generation, deviceCode)) return

            when (result) {
                is TraktDeviceTokenResult.Authorized -> {
                    publish(isLoading = true, errorMessage = null)
                    completeAuthorizationWithToken(result.token, profileId)
                    return
                }

                TraktDeviceTokenResult.Pending -> {
                    publish(
                        isLoading = false,
                        statusMessage = localizedString(Res.string.trakt_device_authorization_waiting),
                        errorMessage = null,
                    )
                }

                TraktDeviceTokenResult.SlowDown -> {
                    intervalSeconds += 5
                    publish(
                        isLoading = false,
                        statusMessage = localizedString(Res.string.trakt_device_authorization_waiting),
                        errorMessage = null,
                    )
                }

                TraktDeviceTokenResult.Expired -> {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        statusMessage = null,
                        errorMessage = localizedString(Res.string.trakt_device_authorization_expired),
                    )
                    return
                }

                TraktDeviceTokenResult.Denied -> {
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        statusMessage = null,
                        errorMessage = localizedString(Res.string.trakt_authorization_denied),
                    )
                    return
                }

                is TraktDeviceTokenResult.Failed -> {
                    result.message?.let { detail -> log.w { "Trakt device authorization failed: $detail" } }
                    clearPendingAuthorization()
                    persist(profileId)
                    publish(
                        isLoading = false,
                        statusMessage = null,
                        errorMessage = localizedString(Res.string.trakt_sign_in_complete_failed),
                    )
                    return
                }
            }
        }
    }

    private suspend fun redeemDeviceAuthorization(deviceCode: String): TraktDeviceTokenResult {
        val body = json.encodeToString(
            TraktDeviceTokenRequest(
                code = deviceCode,
                clientId = TraktConfig.CLIENT_ID,
            ),
        )
        val response = postTraktJson<TraktTokenResponse>(
            url = "$BASE_URL/oauth/device/token",
            body = body,
        )
        response.body?.takeIf { response.isSuccessful }?.let { token ->
            return TraktDeviceTokenResult.Authorized(token)
        }

        val error = decodeTraktBody<TraktOAuthErrorResponse>(response.rawBody)
        return when (traktDeviceResponseAction(response.status, error?.error)) {
            TraktDeviceResponseAction.PENDING -> TraktDeviceTokenResult.Pending
            TraktDeviceResponseAction.SLOW_DOWN -> TraktDeviceTokenResult.SlowDown
            TraktDeviceResponseAction.EXPIRED -> TraktDeviceTokenResult.Expired
            TraktDeviceResponseAction.DENIED -> TraktDeviceTokenResult.Denied
            TraktDeviceResponseAction.FAILED -> TraktDeviceTokenResult.Failed(
                error?.errorDescription?.takeIf { it.isNotBlank() }
                    ?: error?.error?.takeIf { it.isNotBlank() },
            )
        }
    }

    private fun isCurrentDeviceAuthorization(profileId: Int, generation: Long, deviceCode: String): Boolean =
        currentProfileId == profileId && profileGeneration == generation &&
            authState.pendingDeviceCode == deviceCode && !authState.isAuthenticated

    private suspend fun completeAuthorizationWithToken(
        parsed: TraktTokenResponse,
        profileId: Int = currentProfileId,
    ) {
        if (currentProfileId != profileId) return
        clearPendingAuthorization()
        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
        )
        persist(profileId)
        val generation = profileGeneration
        refreshUserSettings(profileId)
        if (currentProfileId != profileId || profileGeneration != generation) return
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_connected_status),
            errorMessage = null,
        )
    }

    private suspend fun disconnect(profileId: Int = currentProfileId) {
        devicePollingJob?.cancel()
        val generation = profileGeneration
        publish(isLoading = true, errorMessage = null)

        val token = authState.accessToken?.takeIf { it.isNotBlank() }
        if (!token.isNullOrBlank() && hasRequiredCredentials()) {
            val body = json.encodeToString(
                TraktRevokeRequest(
                    token = token,
                    clientId = TraktConfig.CLIENT_ID,
                ),
            )
            runCatching {
                httpRequestRaw(
                    method = "POST",
                    url = "$BASE_URL/oauth/revoke",
                    body = body,
                    headers = oauthHeaders(),
                )
            }.onFailure { error ->
                if (error is CancellationException) throw error
                log.w { "Failed to revoke Trakt token: ${error.message}" }
            }
        }

        if (currentProfileId != profileId || profileGeneration != generation) return
        profileGeneration += 1L
        authState = TraktAuthState()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_disconnected_status),
            errorMessage = null,
        )
    }

    private suspend fun refreshTokenIfNeeded(
        force: Boolean,
        profileId: Int = currentProfileId,
    ): Boolean = refreshMutex.withLock {
        if (!hasRequiredCredentials()) return@withLock false
        val generation = profileGeneration
        val refreshToken = authState.refreshToken?.takeIf { it.isNotBlank() }
            ?: return@withLock false

        if (!force && !isTokenExpiredOrExpiring(authState)) {
            return@withLock true
        }

        val body = json.encodeToString(
            TraktRefreshTokenRequest(
                refreshToken = refreshToken,
                clientId = TraktConfig.CLIENT_ID,
                redirectUri = TraktConfig.REDIRECT_URI,
            ),
        )

        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "$BASE_URL/oauth/token",
                body = body,
                headers = oauthHeaders(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Trakt token refresh transport failure: ${error.message}" }
        }.getOrNull() ?: return@withLock false

        if (currentProfileId != profileId || profileGeneration != generation ||
            ProfileRepository.activeProfileId != profileId || authState.refreshToken != refreshToken) {
            return@withLock false
        }

        when (traktTokenRefreshResponseAction(response.status)) {
            TraktTokenRefreshResponseAction.INVALIDATE -> {
                log.w { "Trakt rejected the refresh token with HTTP 400; clearing local credentials" }
                invalidateCredentials(profileId)
                return@withLock false
            }

            TraktTokenRefreshResponseAction.TRANSIENT_FAILURE -> {
                log.w { "Trakt token refresh failed with HTTP ${response.status}" }
                return@withLock false
            }

            TraktTokenRefreshResponseAction.ACCEPT -> Unit
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response.body)
        }.getOrNull() ?: return@withLock false

        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
        )
        persist(profileId)
        publish()
        true
    }

    private fun invalidateCredentials(profileId: Int) {
        authState = TraktAuthState()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = null,
            errorMessage = localizedString(Res.string.trakt_authorization_expired_reconnect),
        )
    }

    private fun loadFromDisk(profileId: Int) {
        devicePollingJob?.cancel()
        currentProfileId = profileId
        profileGeneration += 1L
        hasLoaded = true
        val payload = TraktAuthStorage.loadPayload(profileId).orEmpty().trim()
        authState = if (payload.isBlank()) {
            TraktAuthState()
        } else {
            runCatching { json.decodeFromString<TraktAuthState>(payload) }
                .getOrElse {
                    log.w { "Failed to parse Trakt auth payload: ${it.message}" }
                    TraktAuthState()
                }
        }
        publish(statusMessage = null, errorMessage = null)
        startDevicePollingIfNeeded(profileId)
    }

    private fun clearPendingAuthorization() {
        // Invalidate requests still in flight after cancellation or restart.
        profileGeneration += 1L
        authState = authState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
            pendingDeviceCode = null,
            pendingDeviceUserCode = null,
            pendingDeviceVerificationUrl = null,
            pendingDeviceIntervalSeconds = null,
            pendingDeviceExpiresAtMillis = null,
        )
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        statusMessage: String? = _uiState.value.statusMessage,
        errorMessage: String? = _uiState.value.errorMessage,
    ) {
        val tokenExpiresAtMillis = authState.createdAt
            ?.let { createdAtSeconds ->
                authState.expiresIn?.let { expiresInSeconds ->
                    (createdAtSeconds + expiresInSeconds) * 1_000L
                }
            }

        val mode = when {
            authState.isAuthenticated -> TraktConnectionMode.CONNECTED
            !authState.pendingAuthorizationState.isNullOrBlank() ||
                (authState.hasPendingDeviceAuthorization && !isDeviceAuthorizationExpired(authState)) ->
                TraktConnectionMode.AWAITING_APPROVAL
            else -> TraktConnectionMode.DISCONNECTED
        }

        _isAuthenticated.value = authState.isAuthenticated
        _uiState.value = TraktAuthUiState(
            mode = mode,
            credentialsConfigured = hasRequiredCredentials(),
            isLoading = isLoading,
            username = authState.username,
            tokenExpiresAtMillis = tokenExpiresAtMillis,
            pendingAuthorizationStartedAtMillis = authState.pendingAuthorizationStartedAtMillis,
            usesDeviceCodeFlow = true,
            pendingDeviceUserCode = authState.pendingDeviceUserCode,
            pendingDeviceVerificationUrl = authState.pendingDeviceVerificationUrl,
            pendingDeviceExpiresAtMillis = authState.pendingDeviceExpiresAtMillis,
            statusMessage = statusMessage,
            errorMessage = errorMessage,
        )
    }

    private fun persist(profileId: Int = currentProfileId) {
        TraktAuthStorage.savePayload(profileId, json.encodeToString(authState))
    }

    private fun isTokenExpiredOrExpiring(state: TraktAuthState): Boolean {
        val createdAt = state.createdAt ?: return true
        val expiresIn = state.expiresIn ?: return true
        val expiresAtSeconds = createdAt + expiresIn
        val nowSeconds = TraktPlatformClock.nowEpochMs() / 1_000L
        return nowSeconds >= (expiresAtSeconds - 60)
    }

    private fun isDeviceAuthorizationExpired(state: TraktAuthState): Boolean {
        val expiresAt = state.pendingDeviceExpiresAtMillis ?: return false
        return TraktPlatformClock.nowEpochMs() >= expiresAt
    }

    private suspend inline fun <reified T> postTraktJson(
        url: String,
        body: String,
    ): TraktApiResponse<T> {
        val response = httpRequestRaw(
            method = "POST",
            url = url,
            headers = oauthHeaders(),
            body = body,
        )
        return TraktApiResponse(
            status = response.status,
            body = decodeTraktBody<T>(response.body),
            rawBody = response.body,
        )
    }

    private fun oauthHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Content-Type" to "application/json",
        "trakt-api-version" to API_VERSION,
        "trakt-api-key" to TraktConfig.CLIENT_ID,
    )

    private inline fun <reified T> decodeTraktBody(body: String): T? {
        if (body.isBlank()) return null
        return try {
            json.decodeFromString<T>(body)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

}

internal enum class TraktTokenRefreshResponseAction {
    ACCEPT,
    INVALIDATE,
    TRANSIENT_FAILURE,
}

internal fun traktTokenRefreshResponseAction(status: Int): TraktTokenRefreshResponseAction = when {
    status == 400 -> TraktTokenRefreshResponseAction.INVALIDATE
    status in 200..299 -> TraktTokenRefreshResponseAction.ACCEPT
    else -> TraktTokenRefreshResponseAction.TRANSIENT_FAILURE
}

private data class TraktApiResponse<T>(
    val status: Int,
    val body: T?,
    val rawBody: String,
) {
    val isSuccessful: Boolean
        get() = status in 200..299
}

private sealed interface TraktDeviceTokenResult {
    data class Authorized(val token: TraktTokenResponse) : TraktDeviceTokenResult
    data object Pending : TraktDeviceTokenResult
    data object SlowDown : TraktDeviceTokenResult
    data object Expired : TraktDeviceTokenResult
    data object Denied : TraktDeviceTokenResult
    data class Failed(val message: String?) : TraktDeviceTokenResult
}

@Serializable
private data class TraktDeviceCodeRequest(
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktDeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String? = null,
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("verification_url") val verificationUrl: String? = null,
    @SerialName("verification_uri") val verificationUri: String? = null,
    @SerialName("expires_in") val expiresIn: Int? = null,
    val interval: Int? = null,
)

@Serializable
internal data class TraktDeviceTokenRequest(
    val code: String,
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktOAuthErrorResponse(
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)

@Serializable
internal data class TraktRefreshTokenRequest(
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "refresh_token",
)

@Serializable
internal data class TraktRevokeRequest(
    @SerialName("token") val token: String,
    @SerialName("client_id") val clientId: String,
)

@Serializable
private data class TraktTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
private data class TraktUserSettingsResponse(
    val user: TraktUserDto? = null,
)

@Serializable
private data class TraktUserDto(
    val username: String? = null,
    val ids: TraktUserIdsDto? = null,
)

@Serializable
private data class TraktUserIdsDto(
    val slug: String? = null,
)
    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }
