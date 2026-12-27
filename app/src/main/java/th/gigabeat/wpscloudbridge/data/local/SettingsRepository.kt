package th.gigabeat.wpscloudbridge.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
    val debounceMillis: Long = 2000L,
    val cacheMaxAgeDays: Int = 7,
    val cacheMaxSizeMb: Int = 500,
    val pillYFraction: Int = 45, // 0..100 of screen height
    val pillOnRight: Boolean = true,
    val floatingPillEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val fileViewMode: String = "DETAILS",
    val darkTheme: Boolean? = null,
    val groupFolders: Boolean = true,
    val order: FileOrder = FileOrder(),
    val folderOrder: FileOrder = FileOrder(),
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    val shortcutsExpanded: Boolean = true,
    val pinnedFoldersExpanded: Boolean = true,
    val localScanPath: String = "",
    val localScanIncludeSubfolders: Boolean = false,
    val knownVaultItemIds: Set<String> = emptySet()
)

class SettingsRepository(private val context: Context) {
    private val debounceKey = longPreferencesKey("debounce_ms")
    private val cacheDaysKey = intPreferencesKey("cache_max_age_days")
    private val cacheMbKey = intPreferencesKey("cache_max_size_mb")
    private val pillYKey = intPreferencesKey("pill_y_fraction")
    private val pillRightKey = booleanPreferencesKey("pill_on_right")
    private val floatingPillEnabledKey = booleanPreferencesKey("floating_pill_enabled")
    private val onboardingKey = booleanPreferencesKey("onboarding_done")
    private val darkKey = booleanPreferencesKey("dark_theme")
    private val fileViewModeKey = stringPreferencesKey("file_view_mode")
    private val pinnedFoldersKey = stringPreferencesKey("pinned_folders_json")
    private val shortcutsExpandedKey = booleanPreferencesKey("sidebar_shortcuts_expanded")
    private val pinnedFoldersExpandedKey = booleanPreferencesKey("sidebar_pinned_expanded")
    private val localScanPathKey = stringPreferencesKey("local_scan_path")
    private val localScanIncludeSubfoldersKey = booleanPreferencesKey("local_scan_include_subfolders")
    private val knownVaultItemIdsKey = stringSetPreferencesKey("known_vault_item_ids")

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
            debounceMillis = 2000L,
            cacheMaxAgeDays = (prefs[cacheDaysKey] ?: 7).coerceIn(1, 90),
            cacheMaxSizeMb = (prefs[cacheMbKey] ?: 500).coerceIn(100, 5000),
            pillYFraction = (prefs[pillYKey] ?: 45).coerceIn(10, 90),
            pillOnRight = prefs[pillRightKey] ?: true,
            floatingPillEnabled = prefs[floatingPillEnabledKey] ?: true,
            onboardingCompleted = prefs[onboardingKey] ?: false,
            darkTheme = prefs[darkKey],
            groupFolders = prefs[groupFoldersKey] ?: true,
            order = fileSort.read(prefs),
            folderOrder = folderSort.read(prefs),
            fileViewMode = prefs[fileViewModeKey] ?: "DETAILS",
            pinnedFolders = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty()),
            shortcutsExpanded = prefs[shortcutsExpandedKey] ?: true,
            pinnedFoldersExpanded = prefs[pinnedFoldersExpandedKey] ?: true,
            localScanPath = prefs[localScanPathKey].orEmpty(),
            localScanIncludeSubfolders = prefs[localScanIncludeSubfoldersKey] ?: false,
            knownVaultItemIds = prefs[knownVaultItemIdsKey].orEmpty()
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

    suspend fun setFloatingPillEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[floatingPillEnabledKey] = enabled }
        th.gigabeat.wpscloudbridge.overlay.FloatingPillTileService.requestUpdate(context)
    }

    suspend fun recordKnownVaultItemId(itemId: String) {
        if (itemId.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = prefs[knownVaultItemIdsKey].orEmpty()
            if (itemId !in current) {
                prefs[knownVaultItemIdsKey] = current + itemId
            }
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

    suspend fun setShortcutsExpanded(expanded: Boolean) {
        context.settingsDataStore.edit { it[shortcutsExpandedKey] = expanded }
    }

    suspend fun setPinnedFoldersExpanded(expanded: Boolean) {
        context.settingsDataStore.edit { it[pinnedFoldersExpandedKey] = expanded }
    }

    suspend fun setLocalScanPath(path: String) {
        val trimmed = path.trim()
        context.settingsDataStore.edit {
            if (trimmed.isEmpty()) it.remove(localScanPathKey) else it[localScanPathKey] = trimmed
        }
    }

    suspend fun setLocalScanIncludeSubfolders(include: Boolean) {
        context.settingsDataStore.edit { it[localScanIncludeSubfoldersKey] = include }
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
            val updated = current.filterNot {
                it.accountId == accountId && (it.folderId == folderId || isPathDescendant(it.folderId, folderId))
            }
            if (updated.size != current.size) {
                prefs[pinnedFoldersKey] = encodePinnedFolders(updated)
            }
        }
    }

    suspend fun renamePinnedFolder(
        accountId: String,
        folderId: String,
        newName: String,
        newFolderId: String = folderId
    ) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            val updated = rewritePinnedFoldersForRename(current, accountId, folderId, newFolderId, newName)
            if (updated != current) {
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
        newParentBreadcrumbs: List<Breadcrumb>,
        newFolderId: String = folderId
    ) {
        context.settingsDataStore.edit { prefs ->
            val current = decodePinnedFolders(prefs[pinnedFoldersKey].orEmpty())
            val updated = rewritePinnedFoldersForMove(current, accountId, folderId, newFolderId, newName, newParentBreadcrumbs)
            if (updated != current) {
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

internal fun rewritePinnedFoldersForRename(
    current: List<PinnedFolder>,
    accountId: String,
    oldFolderId: String,
    newFolderId: String,
    newName: String
): List<PinnedFolder> = current.map { pf ->
    if (pf.accountId != accountId) return@map pf
    val newPfId = rewritePathOrId(pf.folderId, oldFolderId, newFolderId)
    val updatedCrumbs = pf.breadcrumbs.map { crumb ->
        val cid = crumb.id ?: return@map crumb
        when {
            cid == oldFolderId -> crumb.copy(id = newFolderId, name = newName)
            oldFolderId != newFolderId && isPathDescendant(cid, oldFolderId) ->
                crumb.copy(id = rewritePathOrId(cid, oldFolderId, newFolderId))
            else -> crumb
        }
    }
    val updatedName = if (pf.folderId == oldFolderId) newName else pf.name
    if (newPfId != pf.folderId || updatedName != pf.name || updatedCrumbs != pf.breadcrumbs) {
        pf.copy(folderId = newPfId, name = updatedName, breadcrumbs = updatedCrumbs)
    } else pf
}

internal fun rewritePinnedFoldersForMove(
    current: List<PinnedFolder>,
    accountId: String,
    oldFolderId: String,
    newFolderId: String,
    newName: String,
    newParentBreadcrumbs: List<Breadcrumb>
): List<PinnedFolder> {
    val newBase = newParentBreadcrumbs + Breadcrumb(newFolderId, newName)
    return current.map { pf ->
        if (pf.accountId != accountId) return@map pf
        val idx = pf.breadcrumbs.indexOfFirst { it.id == oldFolderId }
        when {
            pf.folderId == oldFolderId -> pf.copy(folderId = newFolderId, name = newName, breadcrumbs = newBase)
            idx >= 0 -> {
                val tail = pf.breadcrumbs.drop(idx + 1).map { crumb ->
                    val cid = crumb.id ?: return@map crumb
                    if (oldFolderId != newFolderId && isPathDescendant(cid, oldFolderId)) {
                        crumb.copy(id = rewritePathOrId(cid, oldFolderId, newFolderId))
                    } else crumb
                }
                val newPfId = rewritePathOrId(pf.folderId, oldFolderId, newFolderId)
                pf.copy(folderId = newPfId, breadcrumbs = newBase + tail)
            }
            oldFolderId != newFolderId && isPathDescendant(pf.folderId, oldFolderId) -> {
                val newPfId = rewritePathOrId(pf.folderId, oldFolderId, newFolderId)
                pf.copy(folderId = newPfId)
            }
            else -> pf
        }
    }
}

private fun isPathDescendant(candidate: String, ancestor: String): Boolean =
    ancestor.startsWith("/") && candidate.startsWith("$ancestor/")

private fun rewritePathOrId(value: String, oldId: String, newId: String): String = when {
    value == oldId -> newId
    oldId != newId && isPathDescendant(value, oldId) -> newId + value.removePrefix(oldId)
    else -> value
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
