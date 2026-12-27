package th.gigabeat.wpscloudbridge.ui.browser

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import th.gigabeat.wpscloudbridge.data.local.db.AccountEntity
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.domain.cloud.CloudProvider
import th.gigabeat.wpscloudbridge.domain.cloud.SearchPage
import th.gigabeat.wpscloudbridge.domain.model.CloudItem

internal data class AccountSearchResults(
    val items: List<CloudItem>,
    val failed: List<AccountEntity>
)

internal suspend fun searchAcrossAccounts(
    accounts: List<AccountEntity>,
    search: suspend (AccountEntity) -> List<CloudItem>
): AccountSearchResults = coroutineScope {
    val results = accounts.map { acct ->
        async {
            try {
                search(acct)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }.awaitAll()
    ensureActive()
    val failed = accounts.filterIndexed { index, _ -> results[index] == null }
    AccountSearchResults(results.filterNotNull().flatten(), failed)
}

internal class BrowserSearch(private val providerFor: (CloudProviderType) -> CloudProvider) {
    suspend fun searchSingleAccount(
        account: AccountEntity,
        query: String,
        folderId: String?
    ): SearchPage {
        val provider = providerFor(account.provider)
        val result = provider.searchWithStatus(account.id, query, folderId)
        val rawResults = result.items.map { it.copy(accountId = account.id) }
        if (account.provider != CloudProviderType.GOOGLE_DRIVE) return result.copy(items = rawResults)
        // Resolve full Drive folder paths by walking parent chains (cached & bounded for responsiveness).
        val folderCache = mutableMapOf<String, Pair<String, String?>>()
        suspend fun resolveDriveFolderPath(startParentId: String?): String {
            if (startParentId.isNullOrBlank()) return ""
            val segments = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            var currentId: String? = startParentId
            while (!currentId.isNullOrBlank() && seen.add(currentId) && segments.size < 12) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val cached = folderCache[currentId]
                val info = if (cached != null) {
                    cached
                } else if (folderCache.size < 25) {
                    val meta = runCatching { provider.getMetadata(account.id, currentId) }.getOrNull()
                    if (meta == null) break
                    val pair = meta.name to meta.parentId
                    folderCache[currentId] = pair
                    pair
                } else {
                    break
                }
                if (info.second == null && info.first.equals("My Drive", ignoreCase = true)) break
                segments.add(info.first)
                currentId = info.second
            }
            return segments.asReversed().joinToString("/")
        }
        val items = rawResults.map { item ->
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (item.pathDisplay.isNotBlank() || item.parentId == null) item
            else {
                val parentPath = resolveDriveFolderPath(item.parentId)
                val full = if (parentPath.isNotEmpty()) "/$parentPath/${item.name}" else "/${item.name}"
                item.copy(pathDisplay = full)
            }
        }
        return result.copy(items = items)
    }
}
