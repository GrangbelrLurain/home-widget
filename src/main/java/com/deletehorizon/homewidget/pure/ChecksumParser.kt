package com.deletehorizon.homewidget.pure

import java.security.MessageDigest

/**
 * SHA-256 hex parsing for the `.sha256` asset file (`<hex>` or the
 * `sha256sum` form `<hex>  <filename>`) and for the GitHub API asset
 * `digest` field (`sha256:<hex>`). Anything else is rejected.
 */
object ChecksumParser {

    private val HEX_REGEX = Regex("""^[0-9a-fA-F]{64}$""")

    fun isSha256Hex(value: String?): Boolean =
        value != null && HEX_REGEX.matches(value.trim())

    fun normalizeHex(value: String?): String? =
        if (isSha256Hex(value)) value!!.trim().lowercase() else null

    /** First whitespace-separated token of a checksum file, as lowercase hex. */
    fun parseSha256File(content: String?): String? {
        val text = content?.trim().orEmpty()
        if (text.isEmpty()) return null
        val first = text.split(Regex("""\s+"""), limit = 2)[0]
        return normalizeHex(first)
    }

    /** Parses `sha256:<hex>`; null input stays null, malformed input also yields null. */
    fun parseDigestField(digest: String?): String? {
        val value = digest?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (!value.startsWith("sha256:")) return null
        return normalizeHex(value.removePrefix("sha256:"))
    }

    fun hasValidDigestFormat(digest: String?): Boolean {
        val value = digest?.trim().orEmpty()
        return value.isEmpty() || parseDigestField(value) != null
    }

    fun sha256Hex(bytes: ByteArray): String = toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_DIGITS[v shr 4]).append(HEX_DIGITS[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX_DIGITS = "0123456789abcdef"
}
