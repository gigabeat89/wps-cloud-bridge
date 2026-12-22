package th.gigabeat.wpscloudbridge.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import th.gigabeat.wpscloudbridge.data.local.SettingsDataStore.settingsDataStore

object SettingsDataStore {
    val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "wps_bridge_settings")
}

data class AppSettings(
    val debounceMillis: Long = 2500L,
    val cacheMaxAgeDays: Int = 7,
    val cacheMaxSizeMb: Int = 500,
    val pillYFraction: Int = 45, // 0..100 of screen height
    val pillOnRight: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val fileViewMode: String = "DETAILS",
    val darkTheme: Boolean? = null
)

class SettingsRepository(private val context: Context) {
    private val debounceKey = longPreferencesKey("debounce_ms")
    private val cacheDaysKey = intPreferencesKey("cache_max_age_days")
    private val cacheMbKey = intPreferencesKey("cache_max_size_mb")
    private val pillYKey = intPreferencesKey("pill_y_fraction")
    private val pillRightKey = booleanPreferencesKey("pill_on_right")
    private val onboardingKey = booleanPreferencesKey("onboarding_done")
    private val darkKey = booleanPreferencesKey("dark_theme")
    private val fileViewModeKey = stringPreferencesKey("file_view_mode")

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            debounceMillis = (prefs[debounceKey] ?: 2500L).coerceIn(1000L, 5000L),
            cacheMaxAgeDays = (prefs[cacheDaysKey] ?: 7).coerceIn(1, 90),
            cacheMaxSizeMb = (prefs[cacheMbKey] ?: 500).coerceIn(100, 5000),
            pillYFraction = (prefs[pillYKey] ?: 45).coerceIn(10, 90),
            pillOnRight = prefs[pillRightKey] ?: true,
            onboardingCompleted = prefs[onboardingKey] ?: false,
            darkTheme = prefs[darkKey],
            fileViewMode = prefs[fileViewModeKey] ?: "DETAILS"
        )
    }

    suspend fun setDebounceMillis(ms: Long) {
        context.settingsDataStore.edit { it[debounceKey] = ms.coerceIn(1000L, 5000L) }
    }

    suspend fun setCacheMaxAgeDays(days: Int) {
        context.settingsDataStore.edit { it[cacheDaysKey] = days.coerceIn(1, 90) }
    }

    suspend fun setCacheMaxSizeMb(mb: Int) {
        context.settingsDataStore.edit { it[cacheMbKey] = mb.coerceIn(100, 5000) }
    }

    suspend fun setPillPosition(yFraction: Int, onRight: Boolean) {
        context.settingsDataStore.edit {
            it[pillYKey] = yFraction.coerceIn(10, 90)
            it[pillRightKey] = onRight
        }
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.settingsDataStore.edit { it[onboardingKey] = done }
    }

    suspend fun setDarkTheme(dark: Boolean?) {
        context.settingsDataStore.edit { if (dark == null) it.remove(darkKey) else it[darkKey] = dark }
    }

    suspend fun setFileViewMode(mode: String) {
        context.settingsDataStore.edit { it[fileViewModeKey] = mode }
    }
}
