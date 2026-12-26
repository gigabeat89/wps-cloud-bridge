package th.gigabeat.wpscloudbridge.data.auth

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import th.gigabeat.wpscloudbridge.BuildConfig
import th.gigabeat.wpscloudbridge.data.local.SettingsDataStore.settingsDataStore
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import java.security.MessageDigest

data class OAuthClientConfig(
    val googleClientId: String,
    val oneDriveClientId: String,
    val isGoogleCustom: Boolean,
    val isOneDriveCustom: Boolean,
    val isOneDriveBuiltIn: Boolean,
    val packageName: String,
    val signingSha1: String,
    val googleRedirectUri: String,
    val oneDriveRedirectUri: String
)

class OAuthConfigRepository(private val context: Context) {

    private val customGoogleKey = stringPreferencesKey("custom_google_client_id")
    private val customOneDriveKey = stringPreferencesKey("custom_onedrive_client_id")

    private val builtInOneDriveClientId: String by lazy {
        BuiltInSecretCipher.decrypt(
            BuildConfig.ONEDRIVE_CLIENT_ENC_DATA,
            BuildConfig.ONEDRIVE_CLIENT_ENC_K1,
            BuildConfig.ONEDRIVE_CLIENT_ENC_K2
        ).trim()
    }

    val hasBuiltInOneDriveClient: Boolean
        get() = builtInOneDriveClientId.isNotBlank()

    val packageName: String = context.packageName

    val signingSha1: String by lazy { readSigningSha1() }

    val configFlow: Flow<OAuthClientConfig> = context.settingsDataStore.data.map { prefs ->
        val customGoogle = prefs[customGoogleKey]?.trim().orEmpty()
        val customOneDrive = prefs[customOneDriveKey]?.trim().orEmpty()
        val oneDriveBuiltIn = builtInOneDriveClientId.isNotBlank()
        OAuthClientConfig(
            googleClientId = customGoogle.ifBlank { BuildConfig.DEFAULT_GOOGLE_CLIENT_ID },
            oneDriveClientId = if (oneDriveBuiltIn) builtInOneDriveClientId else customOneDrive,
            isGoogleCustom = customGoogle.isNotBlank(),
            isOneDriveCustom = !oneDriveBuiltIn && customOneDrive.isNotBlank(),
            isOneDriveBuiltIn = oneDriveBuiltIn,
            packageName = packageName,
            signingSha1 = signingSha1,
            googleRedirectUri = GOOGLE_REDIRECT_URI,
            oneDriveRedirectUri = ONEDRIVE_REDIRECT_URI
        )
    }

    suspend fun getClientId(provider: CloudProviderType): String {
        val cfg = configFlow.first()
        return when (provider) {
            CloudProviderType.GOOGLE_DRIVE -> cfg.googleClientId
            CloudProviderType.ONEDRIVE -> cfg.oneDriveClientId
            CloudProviderType.LOCAL_STORAGE -> ""
        }
    }

    suspend fun setCustomClientId(provider: CloudProviderType, clientId: String) {
        context.settingsDataStore.edit { prefs ->
            val key = when (provider) {
                CloudProviderType.GOOGLE_DRIVE -> customGoogleKey
                CloudProviderType.ONEDRIVE -> {
                    if (hasBuiltInOneDriveClient) {
                        prefs.remove(customOneDriveKey)
                        return@edit
                    }
                    customOneDriveKey
                }
                CloudProviderType.LOCAL_STORAGE -> return@edit
            }
            val trimmed = clientId.trim()
            if (trimmed.isBlank()) prefs.remove(key) else prefs[key] = trimmed
        }
    }

    suspend fun clearLegacyCustomOneDriveIfBuiltIn() {
        if (!hasBuiltInOneDriveClient) return
        context.settingsDataStore.edit { prefs ->
            if (prefs.contains(customOneDriveKey)) {
                prefs.remove(customOneDriveKey)
            }
        }
    }

    suspend fun resetCustomClientIds() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(customGoogleKey)
            prefs.remove(customOneDriveKey)
        }
    }

    @Suppress("DEPRECATION")
    private fun readSigningSha1(): String {
        return try {
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                info.signingInfo?.apkContentsSigners
            } else {
                val info = context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                info.signatures
            }
            val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return "Unavailable"
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        } catch (_: Exception) {
            "Unavailable"
        }
    }

    companion object {
        const val REDIRECT_SCHEME = "th.gigabeat.wpscloudbridge"
        const val GOOGLE_REDIRECT_URI = "$REDIRECT_SCHEME:/oauth2redirect/google"
        const val ONEDRIVE_REDIRECT_URI = "$REDIRECT_SCHEME://oauth2redirect/onedrive"
        private val GOOGLE_CLIENT_ID_REGEX =
            Regex("^[0-9]+-[A-Za-z0-9_\\-]+\\.apps\\.googleusercontent\\.com$")

        fun isValidGoogleClientId(clientId: String?): Boolean {
            val trimmed = clientId?.trim().orEmpty()
            return trimmed.isNotEmpty() && GOOGLE_CLIENT_ID_REGEX.matches(trimmed)
        }
    }
}
