package th.gigabeat.wpscloudbridge.data.auth

internal object OneDriveScopes {
    val requested = setOf("openid", "email", "profile", "offline_access", "Files.ReadWrite", "User.Read")

    // AppAuth previously refreshed without a scope. In that case the original
    // authorization request determines whether the cached token predates this policy.
    fun needsRefresh(expiring: Boolean, login: Set<String>?, tokenRequest: Set<String>?): Boolean =
        expiring || (tokenRequest ?: login) != requested
}
