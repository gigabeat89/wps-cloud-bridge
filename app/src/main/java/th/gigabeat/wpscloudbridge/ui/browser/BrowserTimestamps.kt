package th.gigabeat.wpscloudbridge.ui.browser

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.text.SimpleDateFormat
import java.util.Date
import th.gigabeat.wpscloudbridge.data.local.db.*
import th.gigabeat.wpscloudbridge.domain.model.*
import th.gigabeat.wpscloudbridge.ui.theme.*

@Composable
internal fun formatFullTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(millis, locale) { SimpleDateFormat("dd MMM yyyy, HH:mm:ss", locale).format(Date(millis)) }
}

private val cachedTimestampFormat = ThreadLocal<Pair<java.util.Locale, SimpleDateFormat>>()

@Composable
internal fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(millis, locale) {
        val existing = cachedTimestampFormat.get()
        val fmt = if (existing != null && existing.first == locale) {
            existing.second
        } else {
            SimpleDateFormat("dd MMM HH:mm", locale).also {
                cachedTimestampFormat.set(locale to it)
            }
        }
        fmt.format(Date(millis))
    }
}
