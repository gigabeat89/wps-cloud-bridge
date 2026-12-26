package th.gigabeat.wpscloudbridge.data.auth

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import java.io.IOException

class MissingOAuthScopeException(
    val provider: CloudProviderType,
    message: String
) : IllegalStateException(message)

object OAuthScopeValidator {
    const val GOOGLE_DRIVE_SCOPE = "https://www.googleapis.com/auth/drive"

    fun hasRequiredDriveScope(grantedScopes: Set<String>?): Boolean =
        grantedScopes?.any { it.equals(GOOGLE_DRIVE_SCOPE, ignoreCase = true) } == true
}

enum class TokenExpirySeverity {
    NORMAL,
    WARNING,
    EXPIRED
}

data class TokenExpiryDisplay(
    val severity: TokenExpirySeverity,
    val days: Long = 0L,
    val hours: Long = 0L,
    val minutes: Long = 0L,
    val compactUnit: CompactUnit = CompactUnit.EXPIRED,
    val compactValue: Long = 0L
) {
    enum class CompactUnit {
        DAYS,
        HOURS,
        MINUTES,
        EXPIRED
    }
}

object TokenExpiryFormatter {
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_DAY = 86_400L

    fun compute(
        expiresAtMillis: Long?,
        isMarkedExpired: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): TokenExpiryDisplay? {
        if (isMarkedExpired) {
            return TokenExpiryDisplay(severity = TokenExpirySeverity.EXPIRED)
        }
        val target = expiresAtMillis ?: return null
        val remainingMs = target - nowMillis
        if (remainingMs <= 0L) {
            return TokenExpiryDisplay(severity = TokenExpirySeverity.EXPIRED)
        }
        val totalSeconds = (remainingMs + 999L) / 1000L
        val totalMinutes = ((totalSeconds + SECONDS_PER_MINUTE - 1L) / SECONDS_PER_MINUTE).coerceAtLeast(1L)
        val fullDays = totalSeconds / SECONDS_PER_DAY
        val remAfterDays = totalSeconds % SECONDS_PER_DAY
        val fullHours = remAfterDays / SECONDS_PER_HOUR
        val remMinutes = ((remAfterDays % SECONDS_PER_HOUR) + SECONDS_PER_MINUTE - 1L) / SECONDS_PER_MINUTE

        return when {
            totalSeconds < SECONDS_PER_HOUR -> TokenExpiryDisplay(
                severity = TokenExpirySeverity.WARNING,
                minutes = totalMinutes,
                compactUnit = TokenExpiryDisplay.CompactUnit.MINUTES,
                compactValue = totalMinutes
            )
            totalSeconds < SECONDS_PER_DAY -> {
                val hours = totalSeconds / SECONDS_PER_HOUR
                val mins = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
                TokenExpiryDisplay(
                    severity = TokenExpirySeverity.WARNING,
                    hours = hours,
                    minutes = mins,
                    compactUnit = TokenExpiryDisplay.CompactUnit.HOURS,
                    compactValue = hours.coerceAtLeast(1L)
                )
            }
            else -> {
                // Google Testing refresh_token_expires_in is 604799s (6d 23h 59m 59s);
                // round up when within 1 hour of the next full day so freshly signed-in accounts show 7d.
                val compactDays = if (remAfterDays >= SECONDS_PER_DAY - SECONDS_PER_HOUR) {
                    fullDays + 1L
                } else {
                    fullDays
                }
                TokenExpiryDisplay(
                    severity = TokenExpirySeverity.NORMAL,
                    days = fullDays,
                    hours = fullHours,
                    minutes = if (fullDays == 0L) remMinutes else 0L,
                    compactUnit = TokenExpiryDisplay.CompactUnit.DAYS,
                    compactValue = compactDays.coerceAtLeast(1L)
                )
            }
        }
    }
}

class TokenExpiredException(
    val accountId: String,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

object OAuthTokenErrorClassifier {

    private val expiredKeywords = listOf(
        "invalid_grant",
        "token has been expired or revoked",
        "refresh token is expired",
        "refresh token has expired",
        "aadsts70008",
        "aadsts70000",
        "aadsts50173"
    )

    fun isRefreshTokenExpired(
        error: String? = null,
        errorDescription: String? = null,
        message: String? = null
    ): Boolean {
        if (error.equals("invalid_grant", ignoreCase = true)) {
            return true
        }
        val combined = listOfNotNull(error, errorDescription, message)
            .joinToString(" ")
            .lowercase()
        if (combined.isBlank()) return false
        return expiredKeywords.any { keyword -> combined.contains(keyword) }
    }
}

class OAuthTokenExpiryTracker {
    private val _expiredAccountIds = MutableStateFlow<Set<String>>(emptySet())
    val expiredAccountIds: StateFlow<Set<String>> = _expiredAccountIds.asStateFlow()

    private val _reauthRequests = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val reauthRequests: SharedFlow<String> = _reauthRequests.asSharedFlow()

    fun markExpired(accountId: String) {
        if (accountId.isBlank()) return
        _expiredAccountIds.update { it + accountId }
        _reauthRequests.tryEmit(accountId)
    }

    fun markValid(accountId: String) {
        if (accountId.isBlank()) return
        _expiredAccountIds.update { it - accountId }
    }

    fun removeAccount(accountId: String) {
        if (accountId.isBlank()) return
        _expiredAccountIds.update { it - accountId }
    }
}
