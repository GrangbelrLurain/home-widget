package com.deletehorizon.homewidget.pure

import java.math.BigDecimal
import java.net.URI

enum class MapProvider { NAVER, GOOGLE }

/**
 * One tappable map action. [fallbackUrl] is used when the Naver app scheme
 * cannot be opened (no Naver Map app installed): the caller catches
 * ActivityNotFoundException and opens the web search instead.
 */
data class MapAction(
    val provider: MapProvider,
    val label: String,
    val url: String,
    val fallbackUrl: String? = null,
    val isRoute: Boolean = false,
)

data class MapLinkPlan(
    val naverMap: MapAction? = null,
    val googleMap: MapAction? = null,
    val naverRoute: MapAction? = null,
    val googleRoute: MapAction? = null,
) {
    val isEmpty: Boolean
        get() = naverMap == null && googleMap == null && naverRoute == null && googleRoute == null
}

/**
 * Pure map-link rules (no Android classes, JVM-testable).
 *
 * Provider detection accepts https URLs only:
 * - Google: `maps.app.goo.gl`, or `google.<tld>` and its subdomains where
 *   `google` is the registrable-domain label (so `google.evil.com`,
 *   `evilgoogle.com` and userinfo URLs are rejected).
 * - Naver: `naver.me`, `naver.com` and `*.naver.com`.
 * Any other host is never opened.
 */
object MapLinks {

    const val NAVER_APPNAME = "com.deletehorizon.homewidget"

    // Naver route coordinate window (official URL scheme guide):
    // dlat 31.43~44.35, dlng 122.37~132.00.
    const val NAVER_ROUTE_MIN_LAT = 31.43
    const val NAVER_ROUTE_MAX_LAT = 44.35
    const val NAVER_ROUTE_MIN_LNG = 122.37
    const val NAVER_ROUTE_MAX_LNG = 132.00

    private val secondLevelSuffixes = setOf(
        "ac", "co", "com", "edu", "gov", "mil", "ne", "net", "or", "org",
    )

    fun providerOf(url: String?): MapProvider? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            isGoogleHost(host) -> MapProvider.GOOGLE
            isNaverHost(host) -> MapProvider.NAVER
            else -> null
        }
    }

    private fun isGoogleHost(host: String): Boolean {
        if (host == "maps.app.goo.gl") return true
        val labels = host.split(".")
        if (labels.any { it.isEmpty() }) return false
        // google.<tld> with google as the registrable label, plus subdomains:
        // google.com, www.google.com, maps.google.de, ...
        if (labels.size >= 2 && labels[labels.size - 2] == "google" &&
            labels.last().length >= 2 && labels.last().all { it.isLetter() }
        ) {
            return true
        }
        // google.<sld>.<cc> forms: google.co.kr, www.google.co.jp, ...
        // The final label must be a 2-letter country code and the middle a
        // known second-level suffix, so google.evil.com stays rejected.
        if (labels.size >= 3 && labels[labels.size - 3] == "google" &&
            labels[labels.size - 2] in secondLevelSuffixes &&
            labels.last().length == 2 && labels.last().all { it.isLetter() }
        ) {
            return true
        }
        return false
    }

    private fun isNaverHost(host: String): Boolean = when {
        host == "naver.me" -> true
        host == "naver.com" -> true
        host.endsWith(".naver.com") -> true
        else -> false
    }

    fun isValidCoordinates(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0

    fun isInNaverRouteRange(lat: Double, lng: Double): Boolean =
        lat in NAVER_ROUTE_MIN_LAT..NAVER_ROUTE_MAX_LAT &&
            lng in NAVER_ROUTE_MIN_LNG..NAVER_ROUTE_MAX_LNG

    /**
     * True when the string is, or contains, a link rather than a plain place
     * (e.g. a video-meeting URL in a calendar location, alone or mixed into
     * place text such as "회의실 https://..."). Such text is still shown as
     * the place, but never used as a map search query.
     */
    fun isUrlLike(value: String?): Boolean {
        val t = value?.trim().orEmpty()
        if (t.isEmpty()) return false
        if (t.contains("://")) return true
        return t.split(Regex("\\s+")).any { it.lowercase().startsWith("www.") }
    }

    /** Locale-independent coordinate spelling (always a dot decimal separator). */
    fun formatCoordinate(value: Double): String =
        BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    /** Percent-encodes every byte outside the RFC 3986 unreserved set (space becomes %20). */
    fun encode(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' ||
                c == '-' || c == '.' || c == '_' || c == '~'
            ) {
                out.append(c)
            } else {
                out.append('%')
                out.append("0123456789ABCDEF"[b shr 4])
                out.append("0123456789ABCDEF"[b and 0x0F])
            }
        }
        return out.toString()
    }

    fun naverAppSearchUrl(query: String): String =
        "nmap://search?query=${encode(query)}&appname=$NAVER_APPNAME"

    fun naverWebSearchUrl(query: String): String =
        "https://map.naver.com/p/search/${encode(query)}"

    fun googleSearchUrl(query: String): String =
        "https://www.google.com/maps/search/?api=1&query=${encode(query)}"

    fun naverRouteUrl(lat: Double, lng: Double, destinationName: String): String {
        val dest = destinationName.trim()
        val nameParam = if (dest.isEmpty()) "" else "&dname=${encode(dest)}"
        return "nmap://route/car?dlat=${formatCoordinate(lat)}&dlng=${formatCoordinate(lng)}" +
            "$nameParam&appname=$NAVER_APPNAME"
    }

    fun googleRouteUrl(lat: Double, lng: Double): String =
        "https://www.google.com/maps/dir/?api=1&destination=" +
            encode("${formatCoordinate(lat)},${formatCoordinate(lng)}")

    fun plan(item: UnifiedScheduleItem): MapLinkPlan = plan(
        address = item.address,
        placeName = item.place,
        lat = item.lat,
        lng = item.lng,
        mapUrl = item.mapUrl,
    )

    fun plan(
        address: String?,
        placeName: String?,
        lat: Double?,
        lng: Double?,
        mapUrl: String?,
    ): MapLinkPlan {
        val storedUrl = mapUrl?.trim().orEmpty()
        val storedProvider = providerOf(storedUrl.takeIf { it.isNotEmpty() })
        val stored = if (storedProvider != null) storedUrl else null

        val cleanAddress = address?.trim()?.takeIf { it.isNotEmpty() && !isUrlLike(it) }
        val cleanPlace = placeName?.trim()?.takeIf { it.isNotEmpty() && !isUrlLike(it) }

        val coordsValid = isValidCoordinates(lat, lng)
        val coordString = if (coordsValid) {
            "${formatCoordinate(lat!!)},${formatCoordinate(lng!!)}"
        } else {
            null
        }

        val hasMapMode = stored != null || coordsValid
        // Query used when no stored link exists for a provider: with valid
        // coordinates the map opens at those coordinates; without them it
        // searches by address first, then place name.
        val query = if (coordsValid) coordString else cleanAddress ?: cleanPlace
        val destinationName = cleanPlace ?: cleanAddress ?: ""

        fun mapAction(provider: MapProvider): MapAction? {
            if (stored != null && storedProvider == provider) {
                val label = if (provider == MapProvider.NAVER) "네이버 지도" else "구글 지도"
                return MapAction(provider = provider, label = label, url = stored)
            }
            val q = query ?: return null
            return if (provider == MapProvider.NAVER) {
                MapAction(
                    provider = provider,
                    label = if (hasMapMode) "네이버 지도" else "네이버에서 검색",
                    url = naverAppSearchUrl(q),
                    fallbackUrl = naverWebSearchUrl(q),
                )
            } else {
                MapAction(
                    provider = provider,
                    label = if (hasMapMode) "구글 지도" else "구글에서 검색",
                    url = googleSearchUrl(q),
                )
            }
        }

        var naverRoute: MapAction? = null
        var googleRoute: MapAction? = null
        if (coordsValid) {
            val la = lat!!
            val lo = lng!!
            googleRoute = MapAction(
                provider = MapProvider.GOOGLE,
                label = "구글 길찾기",
                url = googleRouteUrl(la, lo),
                isRoute = true,
            )
            if (isInNaverRouteRange(la, lo)) {
                val fallbackQuery = destinationName.ifBlank { coordString.orEmpty() }
                naverRoute = MapAction(
                    provider = MapProvider.NAVER,
                    label = "네이버 길찾기",
                    url = naverRouteUrl(la, lo, destinationName),
                    fallbackUrl = naverWebSearchUrl(fallbackQuery),
                    isRoute = true,
                )
            }
        }

        return MapLinkPlan(
            naverMap = mapAction(MapProvider.NAVER),
            googleMap = mapAction(MapProvider.GOOGLE),
            naverRoute = naverRoute,
            googleRoute = googleRoute,
        )
    }

    // ---- Server-supplied map searches (mapSearches) ----
    //
    // The widget never builds a search URL for these entries: it opens
    // the server-provided appHref first and the href when there is no
    // appHref or no app can open it. Only https and nmap may be opened,
    // checked again at open time (entries can also be hand-built).

    /** True for a usable https web link (host required, no userinfo trickery). */
    fun isHttpsMapSearchHref(url: String?): Boolean {
        val t = url?.trim().orEmpty()
        if (t.isEmpty()) return false
        val uri = try {
            URI(t)
        } catch (_: Exception) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null
    }

    /** True when [url] may be opened for a map search: https or nmap only. */
    fun isAllowedMapSearchOpenUrl(url: String?): Boolean {
        val t = url?.trim().orEmpty()
        if (t.isEmpty()) return false
        val uri = try {
            URI(t)
        } catch (_: Exception) {
            return false
        }
        return when (uri.scheme?.lowercase()) {
            "https" -> !uri.host.isNullOrBlank() && uri.rawUserInfo == null
            // nmap must be an authority URI (nmap://search?...), never a
            // bare "nmap:" opaque form or an empty "nmap://".
            "nmap" -> t.startsWith("nmap://", ignoreCase = true) &&
                !uri.authority.isNullOrBlank()
            else -> false
        }
    }

    /**
     * Ordered open candidates for [entry], re-checked at open time:
     * appHref first (https or nmap), then href (https only). The caller
     * tries each with startActivity in order and moves to the next when
     * starting fails, mirroring the existing map buttons.
     */
    fun mapSearchOpenTargets(entry: MapSearchEntry): List<String> =
        listOfNotNull(
            entry.appHref?.trim()?.takeIf { isAllowedMapSearchOpenUrl(it) },
            entry.href.trim().takeIf { isHttpsMapSearchHref(it) },
        )

    /** Button text: the label without a trailing " 지도" («네이버 지도» -> «네이버»). */
    fun mapSearchButtonLabel(label: String): String {
        val t = label.trim()
        val stripped = if (t.endsWith(" 지도")) t.removeSuffix(" 지도") else t
        return stripped.trim().ifEmpty { t }
    }

    /** Accessibility text for a search button: «<label>에서 <keyword> 검색». */
    fun mapSearchContentDescription(entry: MapSearchEntry): String =
        "${entry.label.trim()}에서 ${entry.keyword.trim()} 검색"

    /** Entries grouped by keyword, in first-appearance order, entries in server order. */
    fun groupMapSearchesByKeyword(
        entries: List<MapSearchEntry>,
    ): List<Pair<String, List<MapSearchEntry>>> {
        val groups = LinkedHashMap<String, MutableList<MapSearchEntry>>()
        for (entry in entries) {
            groups.getOrPut(entry.keyword) { mutableListOf() } += entry
        }
        return groups.entries.map { (keyword, group) -> keyword to group.toList() }
    }

    /** True when valid coordinates or a trusted stored map link exist. */
    fun hasCoordinatesOrStoredMapLink(item: UnifiedScheduleItem): Boolean =
        providerOf(item.mapUrl) != null || isValidCoordinates(item.lat, item.lng)

    /**
     * Whether the plan's own map buttons stay visible. With coordinates
     * or a stored link they always do; without them they are the
     * name-search buttons, which the server's mapSearches replace when
     * present (non-empty or explicitly empty) and keep only when the
     * field is absent (null: old server/cache, device-calendar items).
     */
    fun shouldShowPlanMapButtons(item: UnifiedScheduleItem): Boolean =
        hasCoordinatesOrStoredMapLink(item) || item.mapSearches == null
}
