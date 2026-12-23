package com.deletehorizon.homewidget.pure

import java.net.URI

object UrlPolicy {

    const val EMPTY_BASE_URL_MESSAGE =
        "서버 주소가 비어 있습니다. https://home-lab.example.com 형식으로 입력해 주세요."
    const val EMPTY_BASE_URL_WITH_TOKEN_MESSAGE =
        "서버 주소가 비어 있습니다. https://home-lab.example.com 형식으로 입력해 주세요. " +
            "캘린더만 사용하려면 저장된 토큰을 삭제하고 토큰 입력란도 비워 주세요."
    const val INVALID_BASE_URL_MESSAGE =
        "서버 주소는 https 주소여야 합니다. 예: https://home-lab.example.com"

    /** Guidance shown by the connection test when the typed address cannot be used. */
    fun baseUrlMessageForTest(input: String?): String? {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) return EMPTY_BASE_URL_MESSAGE
        return if (normalizeBaseUrl(trimmed) == null) INVALID_BASE_URL_MESSAGE else null
    }

    /**
     * Guidance shown when saving. An empty address is allowed only when there
     * is no token at all (calendar-only use); a token without an address is
     * not a usable server setup, so saving is blocked with the guidance above.
     */
    fun baseUrlMessageForSave(input: String?, hasToken: Boolean): String? {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return if (hasToken) EMPTY_BASE_URL_WITH_TOKEN_MESSAGE else null
        }
        return if (normalizeBaseUrl(trimmed) == null) INVALID_BASE_URL_MESSAGE else null
    }

    /** A server is configured only with a usable https address and a token. */
    fun isConfigured(baseUrl: String?, token: String?): Boolean =
        normalizeBaseUrl(baseUrl) != null && !token.isNullOrBlank()

    /** Returns a normalized https base URL, or null when the input is not a usable https URL. */
    fun normalizeBaseUrl(input: String?): String? {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.rawUserInfo != null) return null
        val path = (uri.path ?: "").trimEnd('/')
        return "https://${uri.host}${if (uri.port > 0) ":${uri.port}" else ""}$path"
    }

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

    /** Only open server URLs that are https and on the configured host. */
    fun isAllowedServerUrl(url: String?, baseUrl: String?): Boolean {
        val host = hostOf(url) ?: return false
        val baseHost = hostOf(baseUrl) ?: return false
        val uri = try {
            URI(url!!.trim())
        } catch (_: Exception) {
            return false
        }
        if (uri.rawUserInfo != null) return false
        return host == baseHost
    }

    fun isHttpsUrl(url: String?): Boolean = hostOf(url) != null
}
