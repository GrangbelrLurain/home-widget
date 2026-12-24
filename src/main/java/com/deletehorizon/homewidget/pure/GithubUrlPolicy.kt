package com.deletehorizon.homewidget.pure

import java.net.URI

/**
 * Host policy for every update request and redirect hop: https only, exact
 * host match against the known GitHub hosts, and no user-info in the URL.
 */
object GithubUrlPolicy {

    val ALLOWED_HOSTS: Set<String> = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        return uri.host?.lowercase()
    }

    fun isAllowedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        return host in ALLOWED_HOSTS
    }

    /** Exact expected browser download URL for a release asset (no query, no extras). */
    fun isExpectedAssetUrl(url: String?, version: String, assetName: String): Boolean {
        if (url.isNullOrBlank()) return false
        return url.trim() == GithubUpdateConfig.downloadPrefix(version) + assetName
    }
}
