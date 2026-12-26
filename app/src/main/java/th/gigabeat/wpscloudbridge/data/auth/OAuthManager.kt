package th.gigabeat.wpscloudbridge.data.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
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

    @Volatile
    private var pendingProvider: CloudProviderType? = null

    suspend fun buildAuthIntent(provider: CloudProviderType): Intent {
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

        when (provider) {
            CloudProviderType.GOOGLE_DRIVE -> {
                requestBuilder
                    .setPromptValues("select_account", "consent")
                    .setAdditionalParameters(mapOf("access_type" to "offline"))
            }
            CloudProviderType.ONEDRIVE -> {
                requestBuilder.setPromptValues("select_account")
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
        authState.update(tokenResponse, null)

        val tempAccountKey = "pending_${provider.name}_${System.currentTimeMillis()}"
        tokenStore.saveAuthStateJson(tempAccountKey, authState.jsonSerializeString())
        return provider to tempAccountKey
    }

    fun promoteAccountToken(tempAccountKey: String, finalAccountId: String) {
        val json = tokenStore.readAuthStateJson(tempAccountKey) ?: return
        tokenStore.saveAuthStateJson(finalAccountId, json)
        tokenStore.deleteAuthState(tempAccountKey)
    }

    fun removeAccountToken(accountId: String) {
        tokenStore.deleteAuthState(accountId)
        refreshMutexes.remove(accountId)
    }

    suspend fun getValidAccessToken(accountId: String): String {
        val mutex = refreshMutexes.getOrPut(accountId) { Mutex() }
        return mutex.withLock {
            val raw = tokenStore.readAuthStateJson(accountId)
                ?: throw IOException(appContext.appString(R.string.missing_token))
            val authState = AuthState.jsonDeserialize(raw)
            val login = authState.lastAuthorizationResponse?.request
            if (login != null && login.configuration.tokenEndpoint.host == "login.microsoftonline.com") {
                val refreshRequired = OneDriveScopes.needsRefresh(
                    expiring = authState.needsTokenRefresh,
                    login = login.scopeSet,
                    tokenRequest = authState.lastTokenResponse?.request?.scopeSet
                )
                if (refreshRequired) {
                    val refresh = authState.refreshToken ?: throw IOException(appContext.appString(R.string.missing_token))
                    val request = TokenRequest.Builder(login.configuration, login.clientId)
                        .setRefreshToken(refresh)
                        .setScopes(OneDriveScopes.requested)
                        .build()
                    val response = requestToken(request, R.string.refresh_token_error)
                    authState.update(response, null)
                    tokenStore.saveAuthStateJson(accountId, authState.jsonSerializeString())
                }
                return@withLock authState.accessToken?.takeIf { it.isNotBlank() }
                    ?: throw IOException(appContext.appString(R.string.no_access_token))
            }
            val token = suspendCancellableCoroutine<String> { cont ->
                authState.performActionWithFreshTokens(authService) { accessToken, _, ex ->
                    if (!cont.isActive) return@performActionWithFreshTokens
                    if (ex != null) {
                        cont.resumeWithException(IOException(appContext.appString(R.string.refresh_token_error, (ex.errorDescription ?: ex.message).orEmpty()), ex))
                    } else if (accessToken.isNullOrBlank()) {
                        cont.resumeWithException(IOException(appContext.appString(R.string.no_access_token)))
                    } else {
                        tokenStore.saveAuthStateJson(accountId, authState.jsonSerializeString())
                        cont.resume(accessToken)
                    }
                }
            }
            token
        }
    }

    private suspend fun requestToken(request: TokenRequest, errorId: Int): TokenResponse =
        suspendCancellableCoroutine { cont ->
            authService.performTokenRequest(request) { tokenResp, ex ->
                if (!cont.isActive) return@performTokenRequest
                if (ex != null) {
                    cont.resumeWithException(IOException(appContext.appString(errorId, (ex.errorDescription ?: ex.message).orEmpty()), ex))
                } else if (tokenResp == null) {
                    cont.resumeWithException(IOException(appContext.appString(R.string.empty_token)))
                } else {
                    cont.resume(tokenResp)
                }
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
