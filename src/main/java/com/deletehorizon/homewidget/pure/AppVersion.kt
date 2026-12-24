package com.deletehorizon.homewidget.pure

/**
 * Numeric `major.minor.patch` version. Parsing rejects anything that is not
 * exactly three numeric components; overflow or garbage yields null, which
 * callers treat as "no update" instead of guessing.
 */
data class AppVersion(val major: Long, val minor: Long, val patch: Long) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return if (major < other.major) -1 else 1
        if (minor != other.minor) return if (minor < other.minor) -1 else 1
        return when {
            patch < other.patch -> -1
            patch > other.patch -> 1
            else -> 0
        }
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val VERSION_REGEX = Regex("""^(\d+)\.(\d+)\.(\d+)$""")
        private val TAG_REGEX = Regex("""^v(\d+)\.(\d+)\.(\d+)$""")

        fun parse(versionName: String?): AppVersion? {
            val match = VERSION_REGEX.matchEntire(versionName?.trim().orEmpty()) ?: return null
            return of(match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }

        fun parseTag(tagName: String?): AppVersion? {
            val match = TAG_REGEX.matchEntire(tagName?.trim().orEmpty()) ?: return null
            return of(match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }

        private fun of(a: String, b: String, c: String): AppVersion? {
            val major = a.toLongOrNull() ?: return null
            val minor = b.toLongOrNull() ?: return null
            val patch = c.toLongOrNull() ?: return null
            return AppVersion(major, minor, patch)
        }

        /** Negative/zero/positive, or null when either side cannot be parsed. */
        fun compare(candidate: String?, installed: String?): Int? {
            val c = parse(candidate) ?: return null
            val i = parse(installed) ?: return null
            return c.compareTo(i)
        }

        fun isNewer(candidate: String?, installed: String?): Boolean {
            val cmp = compare(candidate, installed) ?: return false
            return cmp > 0
        }
    }
}
