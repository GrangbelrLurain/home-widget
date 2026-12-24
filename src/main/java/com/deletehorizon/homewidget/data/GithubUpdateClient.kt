package com.deletehorizon.homewidget.data

import com.deletehorizon.homewidget.pure.AppVersion
import com.deletehorizon.homewidget.pure.ChecksumParser
import com.deletehorizon.homewidget.pure.GithubReleaseParser
import com.deletehorizon.homewidget.pure.GithubUpdateConfig
import com.deletehorizon.homewidget.pure.GithubUrlPolicy
import com.deletehorizon.homewidget.pure.ReleaseCandidate
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Raw HTTP response behind [UpdateTransport]; header keys are lowercase. */
data class RawHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: InputStream? = null,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/**
 * Transport seam so redirect/cap logic can be tested without a network.
 * The production implementation uses [HttpURLConnection] with redirects
 * disabled; following them manually is the client's job.
 */
interface UpdateTransport {
    fun open(url: URL, accept: String, userAgent: String): RawHttpResponse
}

object HttpURLConnectionTransport : UpdateTransport {

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    override fun open(url: URL, accept: String, userAgent: String): RawHttpResponse {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            // Only these two headers are ever sent to GitHub: no token, no
            // server address, no location, no identifier of any kind.
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", accept)
        }
        val status = connection.responseCode
        val headers = connection.headerFields
            .filterKeys { it != null }
            .mapKeys { it.key!!.lowercase() }
            .mapValues { it.value.firstOrNull().orEmpty() }
        val body = if (status in 200..299) {
            try {
                connection.inputStream
            } catch (_: IOException) {
                connection.errorStream
            }
        } else {
            connection.errorStream
        }
        // The body stream keeps the connection alive for reading; callers
        // close it (and the client disconnects on error paths via close()).
        return RawHttpResponse(status, headers, body)
    }
}

enum class UpdateFailureReason {
    NETWORK,
    HTTP_ERROR,
    RATE_LIMITED,
    TOO_LARGE,
    TOO_MANY_REDIRECTS,
    DISALLOWED_URL,
    INVALID_RESPONSE,
    CANCELLED,
}

sealed class UpdateCheckResult {
    data class Available(val release: ReleaseCandidate) : UpdateCheckResult()
    object UpToDate : UpdateCheckResult()
    object NoRelease : UpdateCheckResult()
    data class Failed(val reason: UpdateFailureReason, val httpCode: Int? = null) : UpdateCheckResult()
}

sealed class TextFetchOutcome {
    data class Success(val text: String) : TextFetchOutcome()
    object NotFound : TextFetchOutcome()
    data class HttpFailure(val code: Int, val headers: Map<String, String>) : TextFetchOutcome()
    data class Failed(val reason: UpdateFailureReason) : TextFetchOutcome()
}

sealed class ApkDownloadOutcome {
    data class Success(val sha256Hex: String, val bytesDownloaded: Long) : ApkDownloadOutcome()
    data class Failed(val reason: UpdateFailureReason, val httpCode: Int? = null) : ApkDownloadOutcome()
}

/**
 * Separate client for GitHub Releases. It never sees the widget token, the
 * server address or the location: the only request headers are
 * `User-Agent: home-widget/<versionName>` and `Accept`. HTTPS only, manual
 * redirects (at most [MAX_REDIRECTS]) to exact GitHub hosts, and byte caps
 * for the JSON, checksum and APK bodies.
 */
class GithubUpdateClient(
    private val transport: UpdateTransport = HttpURLConnectionTransport,
    private val userAgent: String = "home-widget/0.0.0",
    private val maxJsonBytes: Int = MAX_JSON_BYTES,
    private val maxChecksumBytes: Int = MAX_CHECKSUM_BYTES,
    private val maxApkBytes: Int = MAX_APK_BYTES,
    private val maxRedirects: Int = MAX_REDIRECTS,
) {

    fun fetchLatestRelease(installedVersion: String?): UpdateCheckResult {
        val outcome = fetchText(
            GithubUpdateConfig.API_LATEST_URL,
            maxJsonBytes,
            accept = "application/vnd.github+json",
        )
        return when (outcome) {
            is TextFetchOutcome.Success -> {
                if (isDraftOrPrerelease(outcome.text)) {
                    UpdateCheckResult.UpToDate
                } else {
                    val candidate = GithubReleaseParser.parse(outcome.text)
                        ?: return UpdateCheckResult.Failed(UpdateFailureReason.INVALID_RESPONSE)
                    if (AppVersion.isNewer(candidate.version, installedVersion)) {
                        UpdateCheckResult.Available(candidate)
                    } else {
                        UpdateCheckResult.UpToDate
                    }
                }
            }
            TextFetchOutcome.NotFound -> UpdateCheckResult.NoRelease
            is TextFetchOutcome.HttpFailure -> UpdateCheckResult.Failed(
                reason = if (isRateLimited(outcome.code, outcome.headers)) {
                    UpdateFailureReason.RATE_LIMITED
                } else {
                    UpdateFailureReason.HTTP_ERROR
                },
                httpCode = outcome.code,
            )
            is TextFetchOutcome.Failed -> UpdateCheckResult.Failed(outcome.reason)
        }
    }

    fun fetchText(url: String, maxBytes: Int, accept: String): TextFetchOutcome {
        val opened = openFollowingRedirects(url, accept)
        return when (opened) {
            is OpenOutcome.Opened -> {
                val body = opened.response.body
                if (body == null) {
                    TextFetchOutcome.Failed(UpdateFailureReason.NETWORK)
                } else {
                    body.use { stream ->
                        val bytes = readCapped(stream, maxBytes, isCancelled = { false })
                        if (bytes == null) {
                            TextFetchOutcome.Failed(UpdateFailureReason.TOO_LARGE)
                        } else {
                            TextFetchOutcome.Success(bytes.toString(Charsets.UTF_8))
                        }
                    }
                }
            }
            is OpenOutcome.NotFound -> TextFetchOutcome.NotFound
            is OpenOutcome.HttpFailure ->
                TextFetchOutcome.HttpFailure(opened.code, opened.headers)
            is OpenOutcome.Failed -> TextFetchOutcome.Failed(opened.reason)
        }
    }

    /**
     * Streams the APK to [dest] (a temp file in app-private cache), hashing
     * while writing and reporting progress. Any failure or cancellation
     * deletes [dest].
     */
    fun downloadToFile(
        url: String,
        dest: File,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ApkDownloadOutcome {
        dest.parentFile?.mkdirs()
        val opened = openFollowingRedirects(url, accept = "application/octet-stream")
        return when (opened) {
            is OpenOutcome.Opened -> {
                val body = opened.response.body
                if (body == null) {
                    dest.delete()
                    ApkDownloadOutcome.Failed(UpdateFailureReason.NETWORK)
                } else {
                    writeApkBody(body, opened.response, dest, onProgress, isCancelled)
                }
            }
            is OpenOutcome.NotFound -> {
                dest.delete()
                ApkDownloadOutcome.Failed(UpdateFailureReason.HTTP_ERROR, httpCode = 404)
            }
            is OpenOutcome.HttpFailure -> {
                dest.delete()
                ApkDownloadOutcome.Failed(UpdateFailureReason.HTTP_ERROR, httpCode = opened.code)
            }
            is OpenOutcome.Failed -> {
                dest.delete()
                ApkDownloadOutcome.Failed(opened.reason)
            }
        }
    }

    private fun writeApkBody(
        body: InputStream,
        response: RawHttpResponse,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean,
    ): ApkDownloadOutcome {
        val total = response.header("content-length")?.toLongOrNull() ?: -1L
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var failure: ApkDownloadOutcome.Failed? = null
        try {
            body.use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            failure = ApkDownloadOutcome.Failed(UpdateFailureReason.CANCELLED)
                            break
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        downloaded += read
                        if (downloaded > maxApkBytes) {
                            failure = ApkDownloadOutcome.Failed(UpdateFailureReason.TOO_LARGE)
                            break
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        onProgress(downloaded, total)
                    }
                    if (failure == null) {
                        output.flush()
                        runCatching { output.fd.sync() }
                    }
                }
            }
        } catch (_: IOException) {
            failure = ApkDownloadOutcome.Failed(
                if (isCancelled()) UpdateFailureReason.CANCELLED else UpdateFailureReason.NETWORK,
            )
        }
        return if (failure != null) {
            dest.delete()
            failure!!
        } else {
            ApkDownloadOutcome.Success(
                sha256Hex = ChecksumParser.toHex(digest.digest()),
                bytesDownloaded = downloaded,
            )
        }
    }

    private sealed class OpenOutcome {
        data class Opened(val response: RawHttpResponse) : OpenOutcome()
        object NotFound : OpenOutcome()
        data class HttpFailure(val code: Int, val headers: Map<String, String>) : OpenOutcome()
        data class Failed(val reason: UpdateFailureReason) : OpenOutcome()
    }

    private fun openFollowingRedirects(initialUrl: String, accept: String): OpenOutcome {
        var current = initialUrl
        var redirects = 0
        while (true) {
            if (!GithubUrlPolicy.isAllowedUrl(current)) {
                return OpenOutcome.Failed(UpdateFailureReason.DISALLOWED_URL)
            }
            val url = try {
                URL(current)
            } catch (_: Exception) {
                return OpenOutcome.Failed(UpdateFailureReason.DISALLOWED_URL)
            }
            val response = try {
                transport.open(url, accept, userAgent)
            } catch (_: IOException) {
                return OpenOutcome.Failed(UpdateFailureReason.NETWORK)
            } catch (_: Exception) {
                return OpenOutcome.Failed(UpdateFailureReason.NETWORK)
            }
            when (response.status) {
                in 200..299 -> return OpenOutcome.Opened(response)
                301, 302, 303, 307, 308 -> {
                    response.body?.closeQuietly()
                    val location = response.header("location")
                    if (location.isNullOrBlank()) {
                        return OpenOutcome.HttpFailure(response.status, response.headers)
                    }
                    redirects++
                    if (redirects > maxRedirects) {
                        return OpenOutcome.Failed(UpdateFailureReason.TOO_MANY_REDIRECTS)
                    }
                    current = try {
                        URL(url, location).toString()
                    } catch (_: Exception) {
                        return OpenOutcome.Failed(UpdateFailureReason.DISALLOWED_URL)
                    }
                }
                404 -> {
                    response.body?.closeQuietly()
                    return OpenOutcome.NotFound
                }
                else -> {
                    // Keep headers (for rate-limit detection) but drain nothing.
                    val headers = response.headers
                    response.body?.closeQuietly()
                    return OpenOutcome.HttpFailure(response.status, headers)
                }
            }
        }
    }

    private fun readCapped(
        input: InputStream,
        maxBytes: Int,
        isCancelled: () -> Boolean,
    ): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            if (isCancelled()) return null
            val read = try {
                input.read(buffer)
            } catch (_: IOException) {
                return null
            }
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isRateLimited(code: Int, headers: Map<String, String>): Boolean {
        if (code == 429) return true
        if (code == 403) {
            val remaining = headers["x-ratelimit-remaining"]?.trim()
            val reset = headers["x-ratelimit-reset"]?.trim()
            if (remaining == "0" && !reset.isNullOrEmpty()) return true
        }
        return false
    }

    private fun isDraftOrPrerelease(json: String): Boolean {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return false
        }
        return root.optBoolean("draft", false) || root.optBoolean("prerelease", false)
    }

    private fun InputStream.closeQuietly() {
        runCatching { close() }
    }

    companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_JSON_BYTES = 512 * 1024
        const val MAX_CHECKSUM_BYTES = 1024
        const val MAX_APK_BYTES = 50 * 1024 * 1024

        fun userAgentFor(versionName: String?): String = "home-widget/${versionName ?: "0.0.0"}"
    }
}
