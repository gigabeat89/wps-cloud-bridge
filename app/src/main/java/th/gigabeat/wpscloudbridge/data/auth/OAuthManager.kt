package th.gigabeat.wpscloudbridge.data.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import th.gigabeat.wpscloudbridge.R
import th.gigabeat.wpscloudbridge.appString
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class InvalidOAuthClientIdException(message: String) : IllegalStateException(message)

class OAuthManager(
    context: Context,
    private val configRepository: OAuthConfigRepository,
    private val tokenStore: EncryptedTokenStore
) {
    private val appContext = context.applicationContext
    private val authService = AuthorizationService(appContext)
    private val refreshMutexes = ConcurrentHashMap<String, Mutex>()
    private val expiryTracker = OAuthTokenExpiryTracker()

    val expiredAccountIds: StateFlow<Set<String>> = expiryTracker.expiredAccountIds
    val reauthRequests: SharedFlow<String> = expiryTracker.reauthRequests

    private val _refreshTokenExpiresAt = MutableStateFlow(tokenStore.readAllRefreshTokenExpiries())
    val refreshTokenExpiresAt: StateFlow<Map<String, Long>> = _refreshTokenExpiresAt.asStateFlow()

    @Volatile
    private var pendingProvider: CloudProviderType? = null

    suspend fun buildAuthIntent(provider: CloudProviderType, loginHint: String? = null): Intent {
        val clientId = configRepository.getClientId(provider).trim()
        if (clientId.isBlank()) {
            val name = provider.displayName
            throw InvalidOAuthClientIdException(
                appContext.appString(R.string.missing_client_id, name)
            )
        }
        if (provider == CloudProviderType.GOOGLE_DRIVE &&
            !OAuthConfigRepository.isValidGoogleClientId(clientId)
        ) {
            throw InvalidOAuthClientIdException(
                appContext.appString(R.string.invalid_google_client_id)
            )
        }
        val serviceConfig = serviceConfigurationFor(provider)
        val redirectUri = Uri.parse(
            when (provider) {
                CloudProviderType.GOOGLE_DRIVE -> OAuthConfigRepository.GOOGLE_REDIRECT_URI
                CloudProviderType.ONEDRIVE -> OAuthConfigRepository.ONEDRIVE_REDIRECT_URI
                CloudProviderType.LOCAL_STORAGE -> throw UnsupportedOperationException("OAuth is not used for local storage")
            }
        )
        val scopes = when (provider) {
            CloudProviderType.GOOGLE_DRIVE -> listOf(
                "openid",
                "email",
                "profile",
                "https://www.googleapis.com/auth/drive"
            )
            CloudProviderType.ONEDRIVE -> OneDriveScopes.requested
            CloudProviderType.LOCAL_STORAGE -> throw UnsupportedOperationException("OAuth is not used for local storage")
        }

        val requestBuilder = AuthorizationRequest.Builder(
            serviceConfig,
            clientId,
            ResponseTypeValues.CODE,
            redirectUri
        )
            .setScopes(scopes)

        val sanitizedHint = loginHint?.trim()?.takeIf { it.isNotEmpty() }
        when (provider) {
            CloudProviderType.GOOGLE_DRIVE -> {
                requestBuilder
                    .setPromptValues("select_account", "consent")
                    .setAdditionalParameters(mapOf("access_type" to "offline"))
                if (sanitizedHint != null) {
                    requestBuilder.setLoginHint(sanitizedHint)
                }
            }
            CloudProviderType.ONEDRIVE -> {
                requestBuilder.setPromptValues("select_account")
                if (sanitizedHint != null) {
                    requestBuilder.setLoginHint(sanitizedHint)
                }
            }
            CloudProviderType.LOCAL_STORAGE -> {
                throw UnsupportedOperationException("OAuth is not used for local storage")
            }
        }

        val request = requestBuilder.build()

        pendingProvider = provider
        return authService.getAuthorizationRequestIntent(request)
    }

    suspend fun handleAuthResult(intent: Intent?): Pair<CloudProviderType, String> {
        val provider = pendingProvider
            ?: throw IllegalStateException(appContext.appString(R.string.missing_login))
        pendingProvider = null

        if (intent == null) {
            throw IllegalStateException(appContext.appString(R.string.login_cancelled))
        }

        val response = AuthorizationResponse.fromIntent(intent)
        val exception = AuthorizationException.fromIntent(intent)
        if (exception != null) {
            throw IOException(appContext.appString(R.string.login_error, provider.displayName, (exception.errorDescription ?: exception.message).orEmpty()), exception)
        }
        if (response == null) {
            throw IllegalStateException(appContext.appString(R.string.missing_auth, provider.displayName))
        }

        val authState = AuthState(response, null)
        val tokenResponse = requestToken(response.createTokenExchangeRequest(), R.string.exchange_token_error)
        val grantedScopes = tokenResponse.scopeSet ?: response.scopeSet
        if (provider == CloudProviderType.GOOGLE_DRIVE &&
            !OAuthScopeValidator.hasRequiredDriveScope(grantedScopes)
        ) {
            throw MissingOAuthScopeException(
                provider = provider,
                message = appContext.appString(R.string.missing_google_drive_scope)
            )
        }
        authState.update(tokenResponse, null)

        val tempAccountKey = "pending_${provider.name}_${System.currentTimeMillis()}"
        tokenStore.saveAuthStateJson(tempAccountKey, authState.jsonSerializeString())
        val refreshExpiresInSec = if (provider == CloudProviderType.GOOGLE_DRIVE) {
            tokenResponse.additionalParameters["refresh_token_expires_in"]?.toLongOrNull()
                ?.takeIf { it > 0L }
        } else {
            null
        }
        val refreshExpiresAt = refreshExpiresInSec?.let { System.currentTimeMillis() + it * 1000L }
        tokenStore.saveRefreshTokenExpiry(tempAccountKey, refreshExpiresAt)
        return provider to tempAccountKey
    }

    fun promoteAccountToken(tempAccountKey: String, finalAccountId: String) {
        val json = tokenStore.readAuthStateJson(tempAccountKey) ?: return
        val pendingExpiry = tokenStore.readRefreshTokenExpiry(tempAccountKey)
        tokenStore.saveAuthStateJson(finalAccountId, json)
        tokenStore.saveRefreshTokenExpiry(finalAccountId, pendingExpiry)
        tokenStore.deleteAuthState(tempAccountKey)
        _refreshTokenExpiresAt.update { current ->
            if (pendingExpiry != null) current + (finalAccountId to pendingExpiry)
            else current - finalAccountId
        }
        expiryTracker.markValid(finalAccountId)
    }

    fun discardTempToken(tempAccountKey: String) {
        tokenStore.deleteAuthState(tempAccountKey)
    }

    fun removeAccountToken(accountId: String) {
        tokenStore.deleteAuthState(accountId)
        refreshMutexes.remove(accountId)
        _refreshTokenExpiresAt.update { it - accountId }
        expiryTracker.removeAccount(accountId)
    }

    suspend fun getValidAccessToken(accountId: String): String {
        val mutex = refreshMutexes.getOrPut(accountId) { Mutex() }
        return mutex.withLock {
            val raw = tokenStore.readAuthStateJson(accountId)
            if (raw == null) {
                expiryTracker.markExpired(accountId)
                throw TokenExpiredException(accountId, appContext.appString(R.string.missing_token))
            }
            val authState = AuthState.jsonDeserialize(raw)
            val login = authState.lastAuthorizationResponse?.request
            if (login != null && login.configuration.tokenEndpoint.host == "login.microsoftonline.com") {
                val refreshRequired = OneDriveScopes.needsRefresh(
                    expiring = authState.needsTokenRefresh,
                    login = login.scopeSet,
                    tokenRequest = authState.lastTokenResponse?.request?.scopeSet
                )
                if (refreshRequired) {
                    val refresh = authState.refreshToken
                    if (refresh == null) {
                        expiryTracker.markExpired(accountId)
                        throw TokenExpiredException(accountId, appContext.appString(R.string.missing_token))
                    }
                    val request = TokenRequest.Builder(login.configuration, login.clientId)
                        .setRefreshToken(refresh)
                        .setScopes(OneDriveScopes.requested)
                        .build()
                    val response = requestToken(request, R.string.refresh_token_error, accountId)
                    authState.update(response, null)
                    tokenStore.saveAuthStateJson(accountId, authState.jsonSerializeString())
                }
                val validAccessToken = authState.accessToken?.takeIf { it.isNotBlank() }
                    ?: throw IOException(appContext.appString(R.string.no_access_token))
                expiryTracker.markValid(accountId)
                return@withLock validAccessToken
            }
            val token = suspendCancellableCoroutine<String> { cont ->
                authState.performActionWithFreshTokens(authService) { accessToken, _, ex ->
                    if (!cont.isActive) return@performActionWithFreshTokens
                    if (ex != null) {
                        cont.resumeWithException(mapTokenRefreshError(accountId, R.string.refresh_token_error, ex))
                    } else if (accessToken.isNullOrBlank()) {
                        cont.resumeWithException(IOException(appContext.appString(R.string.no_access_token)))
                    } else {
                        tokenStore.saveAuthStateJson(accountId, authState.jsonSerializeString())
                        expiryTracker.markValid(accountId)
                        cont.resume(accessToken)
                    }
                }
            }
            token
        }
    }

    /**
     * Called when a cloud API returns HTTP 401 Unauthorized even though the cached access token
     * has not yet passed its local expiration timestamp (for example, right after the user revokes
     * app access in Google Account settings). Forces a refresh-token exchange to either recover a
     * fresh access token or immediately detect a revoked/expired session and trigger re-sign-in.
     */
    suspend fun handleUnauthorized(accountId: String) {
        val mutex = refreshMutexes.getOrPut(accountId) { Mutex() }
        mutex.withLock {
            val raw = tokenStore.readAuthStateJson(accountId)
            if (raw == null) {
                expiryTracker.markExpired(accountId)
                throw TokenExpiredException(accountId, appContext.appString(R.string.missing_token))
            }
            val authState = AuthState.jsonDeserialize(raw)
            val refresh = authState.refreshToken
            if (refresh.isNullOrBlank()) {
                expiryTracker.markExpired(accountId)
                throw TokenExpiredException(accountId, appContext.appString(R.string.missing_token))
            }
            val login = authState.lastAuthorizationResponse?.request
            val request = if (login != null && login.configuration.tokenEndpoint.host == "login.microsoftonline.com") {
                TokenRequest.Builder(login.configuration, login.clientId)
                    .setRefreshToken(refresh)
                    .setScopes(OneDriveScopes.requested)
                    .build()
            } else {
                authState.createTokenRefreshRequest()
            }
            val response = requestToken(request, R.string.refresh_token_error, accountId)
            authState.update(response, null)
            tokenStore.saveAuthStateJson(accountId, authState.jsonSerializeString())
            expiryTracker.markValid(accountId)
        }
    }

    private suspend fun requestToken(
        request: TokenRequest,
        errorId: Int,
        accountId: String? = null
    ): TokenResponse =
        suspendCancellableCoroutine { cont ->
            authService.performTokenRequest(request) { tokenResp, ex ->
                if (!cont.isActive) return@performTokenRequest
                if (ex != null) {
                    cont.resumeWithException(
                        if (accountId != null) {
                            mapTokenRefreshError(accountId, errorId, ex)
                        } else {
                            IOException(appContext.appString(errorId, (ex.errorDescription ?: ex.message).orEmpty()), ex)
                        }
                    )
                } else if (tokenResp == null) {
                    cont.resumeWithException(IOException(appContext.appString(R.string.empty_token)))
                } else {
                    cont.resume(tokenResp)
                }
            }
        }

    private fun mapTokenRefreshError(
        accountId: String,
        errorId: Int,
        ex: AuthorizationException
    ): IOException {
        val detail = (ex.errorDescription ?: ex.message).orEmpty()
        val formatted = appContext.appString(errorId, detail)
        val isExpired = ex == AuthorizationException.TokenRequestErrors.INVALID_GRANT ||
            OAuthTokenErrorClassifier.isRefreshTokenExpired(
                error = ex.error,
                errorDescription = ex.errorDescription,
                message = ex.message
            )
        return if (isExpired) {
            expiryTracker.markExpired(accountId)
            TokenExpiredException(accountId, formatted, ex)
        } else {
            IOException(formatted, ex)
        }
    }

    private fun serviceConfigurationFor(provider: CloudProviderType): AuthorizationServiceConfiguration {
        return when (provider) {
            CloudProviderType.GOOGLE_DRIVE -> AuthorizationServiceConfiguration(
                Uri.parse("https://accounts.google.com/o/oauth2/v2/auth"),
                Uri.parse("https://oauth2.googleapis.com/token")
            )
            CloudProviderType.ONEDRIVE -> AuthorizationServiceConfiguration(
                Uri.parse("https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize"),
                Uri.parse("https://login.microsoftonline.com/consumers/oauth2/v2.0/token")
            )
            CloudProviderType.LOCAL_STORAGE -> throw UnsupportedOperationException("OAuth is not used for local storage")
        }
    }

    fun dispose() {
        authService.dispose()
    }
}
