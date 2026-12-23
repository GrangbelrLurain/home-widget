package com.deletehorizon.homewidget.data

import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.UrlPolicy
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

sealed class FetchResult {
    data class Success(val json: String) : FetchResult()
    object Unauthorized : FetchResult()
    object NotConfigured : FetchResult()
    data class HttpError(val code: Int) : FetchResult()
    data class NetworkError(val message: String) : FetchResult()

    fun status(): FetchStatus = when (this) {
        is Success -> FetchStatus.OK
        Unauthorized -> FetchStatus.UNAUTHORIZED
        NotConfigured -> FetchStatus.NOT_CONFIGURED
        is HttpError, is NetworkError -> FetchStatus.OFFLINE
    }
}

/**
 * Plain HttpURLConnection client for the widget dashboard endpoint.
 * Requires https, never follows redirects (the bearer token must not travel),
 * applies connect/read timeouts and a response size cap.
 */
object DashboardClient {

    const val MAX_BODY_BYTES = 256 * 1024
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    fun buildUrl(baseUrl: String, lat: Double, lon: Double): String {
        val base = UrlPolicy.normalizeBaseUrl(baseUrl) ?: baseUrl.trim().trimEnd('/')
        val latStr = String.format(Locale.US, "%.4f", lat)
        val lonStr = String.format(Locale.US, "%.4f", lon)
        return "$base/api/v1/widget/dashboard?lat=$latStr&lon=$lonStr"
    }

    fun fetch(baseUrl: String, token: String?, lat: Double, lon: Double): FetchResult {
        val base = UrlPolicy.normalizeBaseUrl(baseUrl) ?: return FetchResult.NotConfigured
        if (token.isNullOrBlank()) return FetchResult.NotConfigured
        val url = try {
            URL(buildUrl(base, lat, lon))
        } catch (_: Exception) {
            return FetchResult.NotConfigured
        }
        var connection: HttpURLConnection? = null
        return try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "home-widget/1.0")
            }
            when (val code = connection.responseCode) {
                200 -> {
                    val body = connection.inputStream.use { readCapped(it) }
                    if (body == null) FetchResult.NetworkError("response too large")
                    else FetchResult.Success(body)
                }
                401 -> FetchResult.Unauthorized
                else -> FetchResult.HttpError(code)
            }
        } catch (_: IOException) {
            FetchResult.NetworkError("io")
        } catch (_: Exception) {
            FetchResult.NetworkError("unknown")
        } finally {
            connection?.disconnect()
        }
    }

    private fun readCapped(input: java.io.InputStream): String? {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_BODY_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toString("UTF-8")
    }
}
