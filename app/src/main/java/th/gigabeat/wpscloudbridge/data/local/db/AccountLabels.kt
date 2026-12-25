package th.gigabeat.wpscloudbridge.data.local.db

object AccountLabels {

    sealed class RenameValidation {
        data class Valid(val normalizedName: String) : RenameValidation()
        data object Empty : RenameValidation()
        data object Duplicate : RenameValidation()
    }

    /**
     * Generates a default unique display name for a cloud account:
     * - First OneDrive -> "OneDrive"
     * - Second OneDrive -> "OneDrive (1)"
     * - Third OneDrive -> "OneDrive (2)", etc.
     */
    fun defaultUniqueLabel(provider: CloudProviderType, usedLowerNames: Set<String>): String {
        val base = provider.displayName
        if (base.lowercase() !in usedLowerNames) return base
        var index = 1
        while (true) {
            val candidate = "$base ($index)"
            if (candidate.lowercase() !in usedLowerNames) return candidate
            index++
        }
    }

    /**
     * Resolves unique display names for all accounts, respecting any explicit non-blank
     * [AccountEntity.customLabel] and deterministically assigning unique default names
     * for accounts whose [AccountEntity.customLabel] is still blank.
     */
    fun resolveAll(accounts: List<AccountEntity>): Map<String, String> {
        val resolved = LinkedHashMap<String, String>(accounts.size)
        val usedLower = HashSet<String>(accounts.size)

        // First pass: claim explicit non-blank custom labels
        accounts.forEach { account ->
            val explicit = account.customLabel.trim()
            if (explicit.isNotEmpty() && explicit.lowercase() !in usedLower) {
                resolved[account.id] = explicit
                usedLower.add(explicit.lowercase())
            }
        }

        // Second pass: fill defaults for blank (or conflicting legacy) labels in stable order
        accounts
            .sortedWith(compareBy<AccountEntity> { it.addedAt }.thenBy { it.id })
            .forEach { account ->
                if (!resolved.containsKey(account.id)) {
                    val label = defaultUniqueLabel(account.provider, usedLower)
                    resolved[account.id] = label
                    usedLower.add(label.lowercase())
                }
            }

        return resolved
    }

    fun resolveFor(account: AccountEntity, allAccounts: List<AccountEntity>): String {
        return resolveAll(allAccounts)[account.id]
            ?: account.customLabel.trim().ifEmpty { account.provider.displayName }
    }

    fun validateRename(
        accountId: String,
        candidate: String,
        allAccounts: List<AccountEntity>
    ): RenameValidation {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return RenameValidation.Empty

        val resolvedOthers = resolveAll(allAccounts)
            .filterKeys { it != accountId }
            .values
            .map { it.lowercase() }
            .toSet()

        if (trimmed.lowercase() in resolvedOthers) {
            return RenameValidation.Duplicate
        }
        return RenameValidation.Valid(trimmed)
    }
}
