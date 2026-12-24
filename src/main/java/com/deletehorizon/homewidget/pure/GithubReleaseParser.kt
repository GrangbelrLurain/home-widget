package com.deletehorizon.homewidget.pure

import org.json.JSONObject

/** One release asset that passed the strict name/state/URL checks. */
data class ReleaseAsset(
    val name: String,
    val browserDownloadUrl: String,
    /** Lowercase SHA-256 hex from the API `digest` field, when present and valid. */
    val digestHex: String? = null,
)

/** A validated, offerable release. [version] never carries the leading `v`. */
data class ReleaseCandidate(
    val version: String,
    val tagName: String,
    val apkAsset: ReleaseAsset,
    val checksumAsset: ReleaseAsset,
)

/**
 * Strict parser for the GitHub `GET /repos/{owner}/{repo}/releases/latest`
 * response. Drafts and prereleases are ignored, the tag must be exactly
 * `vX.Y.Z`, and both assets must be present exactly once under their exact
 * names, uploaded, with download URLs under this repository's release
 * download prefix. Any deviation returns null (no update offered).
 */
object GithubReleaseParser {

    fun parse(json: String): ReleaseCandidate? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        if (root.optBoolean("draft", false)) return null
        if (root.optBoolean("prerelease", false)) return null

        val tagName = root.optStringOrNull("tag_name") ?: return null
        val parsedVersion = AppVersion.parseTag(tagName) ?: return null
        // Canonical form: a tag like v01.02.003 still maps to asset version 1.2.3.
        val version = parsedVersion.toString()

        val assets = root.optJSONArray("assets") ?: return null
        val apkName = GithubUpdateConfig.apkAssetName(version)
        val checksumName = GithubUpdateConfig.checksumAssetName(version)

        var apkAsset: ReleaseAsset? = null
        var checksumAsset: ReleaseAsset? = null
        var apkCount = 0
        var checksumCount = 0

        for (i in 0 until assets.length()) {
            val obj = assets.optJSONObject(i) ?: continue
            val name = obj.optStringOrNull("name") ?: continue
            val asset = when (name) {
                apkName -> {
                    apkCount++
                    parseAsset(obj, name, version) ?: return null
                }
                checksumName -> {
                    checksumCount++
                    parseAsset(obj, name, version) ?: return null
                }
                else -> continue
            }
            if (name == apkName) apkAsset = asset else checksumAsset = asset
        }
        if (apkCount != 1 || checksumCount != 1) return null
        val apk = apkAsset ?: return null
        val checksum = checksumAsset ?: return null
        return ReleaseCandidate(
            version = version,
            tagName = tagName,
            apkAsset = apk,
            checksumAsset = checksum,
        )
    }

    private fun parseAsset(obj: JSONObject, name: String, version: String): ReleaseAsset? {
        if (obj.optStringOrNull("state") != "uploaded") return null
        val url = obj.optStringOrNull("browser_download_url") ?: return null
        if (!GithubUrlPolicy.isExpectedAssetUrl(url, version, name)) return null
        if (!GithubUrlPolicy.isAllowedUrl(url)) return null
        val digestRaw = obj.optStringOrNull("digest")
        if (!digestRaw.isNullOrBlank() && !ChecksumParser.hasValidDigestFormat(digestRaw)) {
            return null
        }
        return ReleaseAsset(
            name = name,
            browserDownloadUrl = url,
            digestHex = ChecksumParser.parseDigestField(digestRaw),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return v.ifEmpty { null }
    }
}
