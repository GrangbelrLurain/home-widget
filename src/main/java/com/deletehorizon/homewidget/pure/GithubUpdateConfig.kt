package com.deletehorizon.homewidget.pure

/**
 * The single place naming the upstream repository. A fork changes only
 * [REPOSITORY] (plus its own applicationId and signing key) and every API,
 * download and asset URL below follows from that one line.
 */
object GithubUpdateConfig {

    const val REPOSITORY: String = "GrangbelrLurain/home-widget"

    const val API_LATEST_URL: String = "https://api.github.com/repos/$REPOSITORY/releases/latest"

    /** `https://github.com/<owner>/<repo>/releases/download/v<version>/` */
    fun downloadPrefix(version: String): String =
        "https://github.com/$REPOSITORY/releases/download/v$version/"

    fun apkAssetName(version: String): String = "home-widget-$version.apk"

    fun checksumAssetName(version: String): String = "home-widget-$version.apk.sha256"

    fun apkDownloadUrl(version: String): String = downloadPrefix(version) + apkAssetName(version)

    fun checksumDownloadUrl(version: String): String =
        downloadPrefix(version) + checksumAssetName(version)
}
