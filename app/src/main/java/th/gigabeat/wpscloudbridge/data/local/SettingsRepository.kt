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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import th.gigabeat.wpscloudbridge.data.local.SettingsDataStore.settingsDataStore
import th.gigabeat.wpscloudbridge.domain.model.Breadcrumb
import th.gigabeat.wpscloudbridge.domain.model.FileOrder
import th.gigabeat.wpscloudbridge.domain.model.FileSortField
import th.gigabeat.wpscloudbridge.domain.model.PinnedFolder
import th.gigabeat.wpscloudbridge.domain.model.SortRule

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
    val darkTheme: Boolean? = null,
    val groupFolders: Boolean = true,
    val order: FileOrder = FileOrder(),
    val folderOrder: FileOrder = FileOrder(),
    val pinnedFolders: List<PinnedFolder> = emptyList()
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
    private val pinnedFoldersKey = stringPreferencesKey("pinned_folders_json")

    private val groupFoldersKey = booleanPreferencesKey("group_folders")
    private val fileSort = SortKeys("file")
    private val folderSort = SortKeys("folder")

    private class SortKeys(prefix: String) {
        val field = stringPreferencesKey("${prefix}_sort_field")
        val ascending = booleanPreferencesKey("${prefix}_sort_ascending")
        val secondary = stringPreferencesKey("${prefix}_sort_secondary")

        fun read(prefs: Preferences): FileOrder {
            val selected = FileSortField.entries.firstOrNull { it.name == prefs[field] } ?: return FileOrder()
            val primary = SortRule(selected, prefs[ascending] ?: SortRule(selected).ascending)
            return decodeOrder(primary, prefs[secondary].orEmpty())
        }
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            debounceMillis = (prefs[debounceKey] ?: 2500L).coerceIn(1000L, 5000L),
            cacheMaxAgeDays = (prefs[cacheDaysKey] ?: 7).coerceIn(1, 90),
            cacheMaxSizeMb = (prefs[cacheMbKey] ?: 500).coerceIn(100, 5000),
            pillYFraction = (prefs[pillYKey] ?: 45).coerceIn(10, 90),
            pillOnRight = prefs[pillRightKey] ?: true,
            onboardingCompleted = prefs[onboardingKey] ?: false,
            darkTheme = prefs[darkKey],
            groupFolders = prefs[groupFoldersKey] ?: true,
            order = fileSort.read(prefs),
            folderOrder = folderSort.read(prefs),
            fileViewMode = prefs[fileViewModeKey] ?: "DETAILS",
            pinnedFolders = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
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

    suspend fun setGroupFolders(grouped: Boolean) {
        context.settingsDataStore.edit { it[groupFoldersKey] = grouped }
    }

    suspend fun setOrder(order: FileOrder, folders: Boolean) {
        val keys = if (folders) folderSort else fileSort
        context.settingsDataStore.edit { prefs ->
            val first = order.rules.first()
            prefs[keys.field] = first.field.name
            prefs[keys.ascending] = first.ascending
            prefs[keys.secondary] = order.encodeSecondary()
        }
    }

    suspend fun setFileViewMode(mode: String) {
        context.settingsDataStore.edit { it[fileViewModeKey] = mode }
    }

    suspend fun togglePinnedFolder(folder: PinnedFolder): Boolean {
        var nowPinned = false
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            val exists = current.any { it.accountId == folder.accountId && it.folderId == folder.folderId }
            val updated = if (exists) {
                nowPinned = false
                current.filterNot { it.accountId == folder.accountId && it.folderId == folder.folderId }
            } else {
                nowPinned = true
                current + folder
            }
            prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
        }
        return nowPinned
    }

    suspend fun unpinFolder(accountId: String, folderId: String) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            val updated = current.filterNot { it.accountId == accountId && it.folderId == folderId }
            if (updated.size != current.size) {
                prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
            }
        }
    }

    suspend fun renamePinnedFolder(accountId: String, folderId: String, newName: String) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            var changed = false
            val updated = current.map { pf ->
                if (pf.accountId != accountId) return@map pf
                val updatedCrumbs = pf.breadcrumbs.map { crumb ->
                    if (crumb.id == folderId) {
                        changed = true
                        crumb.copy(name = newName)
                    } else crumb
                }
                if (pf.folderId == folderId) {
                    changed = true
                    pf.copy(name = newName, breadcrumbs = updatedCrumbs)
                } else if (updatedCrumbs != pf.breadcrumbs) {
                    pf.copy(breadcrumbs = updatedCrumbs)
                } else pf
            }
            if (changed) {
                prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
            }
        }
    }

    suspend fun removePinnedFoldersForAccount(accountId: String) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            val updated = current.filterNot { it.accountId == accountId }
            if (updated.size != current.size) {
                prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
            }
        }
    }

    suspend fun movePinnedFolder(
        accountId: String,
        folderId: String,
        newName: String,
        newParentBreadcrumbs: List<Breadcrumb>
    ) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            var changed = false
            val newBase = newParentBreadcrumbs + Breadcrumb(folderId, newName)
            val updated = current.map { pf ->
                if (pf.accountId != accountId) return@map pf
                val idx = pf.breadcrumbs.indexOfFirst { it.id == folderId }
                if (pf.folderId == folderId) {
                    changed = true
                    pf.copy(name = newName, breadcrumbs = newBase)
                } else if (idx >= 0) {
                    changed = true
                    val tail = pf.breadcrumbs.drop(idx + 1)
                    pf.copy(breadcrumbs = newBase + tail)
                } else pf
            }
            if (changed) {
                prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
            }
        }
    }
}

private val settingsJson = Json { ignoreUnknownKeys = true }

internal fun encodePinnedFolders(folders: List<PinnedFolder>): String =
    settingsJson.encodeToString(folders)

internal fun decodePinnedFolders(raw: String): List<PinnedFolder> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
        settingsJson.decodeFromString<List<PinnedFolder>>(raw)
    }.getOrDefault(emptyList())
        .distinctBy { it.key }
}

// Keep the original primary keys so existing single-field preferences still work.
internal fun FileOrder.encodeSecondary() = rules.drop(1).joinToString(",") {
    "${it.field.name}:${it.ascending}"
}

internal fun decodeOrder(primary: SortRule, secondary: String): FileOrder {
    val rules = secondary.split(',').mapNotNull { value ->
        val field = FileSortField.entries.firstOrNull { it.name == value.substringBefore(':') }
            ?: return@mapNotNull null
        val ascending = value.substringAfter(':').toBooleanStrictOrNull() ?: return@mapNotNull null
        SortRule(field, ascending)
    }
    return FileOrder((listOf(primary) + rules).distinctBy { it.field })
}
