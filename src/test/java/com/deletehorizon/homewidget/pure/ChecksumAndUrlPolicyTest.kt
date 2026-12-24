package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumAndUrlPolicyTest {

    private val hex = "0123456789abcdef".repeat(4)

    @Test
    fun parsesPlainAndSha256SumChecksumFiles() {
        assertEquals(hex, ChecksumParser.parseSha256File(hex))
        assertEquals(hex, ChecksumParser.parseSha256File("  $hex  \n"))
        assertEquals(hex, ChecksumParser.parseSha256File("$hex  home-widget-1.2.0.apk\n"))
        assertEquals(hex, ChecksumParser.parseSha256File("${hex.uppercase()} *home-widget-1.2.0.apk"))
        assertEquals(hex, ChecksumParser.parseSha256File("$hex\r\n"))
    }

    @Test
    fun rejectsBadChecksumFiles() {
        assertNull(ChecksumParser.parseSha256File(null))
        assertNull(ChecksumParser.parseSha256File(""))
        assertNull(ChecksumParser.parseSha256File("   "))
        assertNull(ChecksumParser.parseSha256File("not-a-hash"))
        assertNull(ChecksumParser.parseSha256File(hex.dropLast(1)))
        assertNull(ChecksumParser.parseSha256File(hex + "a"))
        assertNull(ChecksumParser.parseSha256File("g".repeat(64)))
    }

    @Test
    fun parsesDigestField() {
        assertEquals(hex, ChecksumParser.parseDigestField("sha256:$hex"))
        assertEquals(hex, ChecksumParser.parseDigestField("sha256:${hex.uppercase()}"))
        assertNull(ChecksumParser.parseDigestField(null))
        assertNull(ChecksumParser.parseDigestField(""))
        assertNull(ChecksumParser.parseDigestField(hex))
        assertNull(ChecksumParser.parseDigestField("md5:$hex"))
        assertNull(ChecksumParser.parseDigestField("sha256:xyz"))
        assertTrue(ChecksumParser.hasValidDigestFormat(null))
        assertTrue(ChecksumParser.hasValidDigestFormat("sha256:$hex"))
        assertFalse(ChecksumParser.hasValidDigestFormat("sha256:xyz"))
    }

    @Test
    fun sha256OfKnownBytes() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ChecksumParser.sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ChecksumParser.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun allowedHostsAreExactGithubHostsOverHttps() {
        for (host in listOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )) {
            assertTrue(host, GithubUrlPolicy.isAllowedUrl("https://$host/some/path"))
        }
        assertFalse(GithubUrlPolicy.isAllowedUrl("http://github.com/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://github.com.evil.example/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://notgithub.com/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://evil.example/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://user@github.com/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://user:pass@github.com/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl("ftp://github.com/some/path"))
        assertFalse(GithubUrlPolicy.isAllowedUrl(""))
        assertFalse(GithubUrlPolicy.isAllowedUrl(null))
        assertFalse(GithubUrlPolicy.isAllowedUrl("not a url"))
        // Dashboards host is never an update host.
        assertFalse(GithubUrlPolicy.isAllowedUrl("https://home-lab.example.com/api"))
    }

    @Test
    fun expectedAssetUrlsAreExact() {
        val apk = GithubUpdateConfig.apkDownloadUrl("1.2.0")
        assertTrue(GithubUrlPolicy.isExpectedAssetUrl(apk, "1.2.0", "home-widget-1.2.0.apk"))
        assertFalse(GithubUrlPolicy.isExpectedAssetUrl(apk, "1.2.0", "home-widget-1.2.0.apk.sha256"))
        assertFalse(GithubUrlPolicy.isExpectedAssetUrl("$apk?x=1", "1.2.0", "home-widget-1.2.0.apk"))
        assertFalse(GithubUrlPolicy.isExpectedAssetUrl(apk, "1.3.0", "home-widget-1.3.0.apk"))
        assertFalse(GithubUrlPolicy.isExpectedAssetUrl(null, "1.2.0", "home-widget-1.2.0.apk"))
    }
}
