package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubReleaseParserTest {

    private val digest = "a".repeat(64)

    private fun releaseJson(
        tag: String = "v1.2.0",
        version: String = "1.2.0",
        draft: Boolean = false,
        prerelease: Boolean = false,
        apkName: String = "home-widget-$version.apk",
        checksumName: String = "home-widget-$version.apk.sha256",
        apkState: String = "uploaded",
        checksumState: String = "uploaded",
        apkUrl: String = "https://github.com/GrangbelrLurain/home-widget/releases/download/v$version/home-widget-$version.apk",
        checksumUrl: String = "https://github.com/GrangbelrLurain/home-widget/releases/download/v$version/home-widget-$version.apk.sha256",
        apkDigest: String? = "sha256:$digest",
        includeChecksum: Boolean = true,
    ): String {
        val digestField = if (apkDigest == null) "" else ""","digest":"$apkDigest""""
        val checksumAsset =
            if (!includeChecksum) "" else """
            ,{
              "id": 2,
              "name": "$checksumName",
              "state": "$checksumState",
              "content_type": "text/plain",
              "size": 84,
              "browser_download_url": "$checksumUrl"
            }"""
        return """
        {
          "url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/918273645",
          "assets_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/918273645/assets",
          "upload_url": "https://uploads.github.com/repos/GrangbelrLurain/home-widget/releases/918273645/assets{?name,label}",
          "html_url": "https://github.com/GrangbelrLurain/home-widget/releases/tag/$tag",
          "id": 918273645,
          "node_id": "RE_kwDOExample",
          "tag_name": "$tag",
          "target_commitish": "main",
          "name": "home-widget $version",
          "draft": $draft,
          "prerelease": $prerelease,
          "created_at": "2026-12-20T00:00:00Z",
          "published_at": "2026-12-20T01:00:00Z",
          "assets": [
            {
              "url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/assets/111",
              "id": 111,
              "name": "$apkName",
              "label": "",
              "state": "$apkState",
              "content_type": "application/vnd.android.package-archive",
              "size": 1234567,
              "download_count": 42,
              "created_at": "2026-12-20T01:00:00Z",
              "browser_download_url": "$apkUrl"$digestField
            }$checksumAsset
          ],
          "tarball_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/918273645/tarball/$tag",
          "zipball_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/918273645/zipball/$tag",
          "body": "릴리스 메모"
        }
        """.trimIndent()
    }

    @Test
    fun parsesRealisticLatestRelease() {
        val parsed = GithubReleaseParser.parse(releaseJson())
        assertTrue(parsed != null)
        parsed!!
        assertEquals("1.2.0", parsed.version)
        assertEquals("v1.2.0", parsed.tagName)
        assertEquals("home-widget-1.2.0.apk", parsed.apkAsset.name)
        assertEquals(
            "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
            parsed.apkAsset.browserDownloadUrl,
        )
        assertEquals(digest, parsed.apkAsset.digestHex)
        assertEquals("home-widget-1.2.0.apk.sha256", parsed.checksumAsset.name)
        assertEquals(null, parsed.checksumAsset.digestHex)
    }

    @Test
    fun parseWithoutDigestFieldIsAccepted() {
        val parsed = GithubReleaseParser.parse(releaseJson(apkDigest = null))
        assertEquals(null, parsed!!.apkAsset.digestHex)
    }

    @Test
    fun ignoresDraftsAndPrereleases() {
        assertNull(GithubReleaseParser.parse(releaseJson(draft = true)))
        assertNull(GithubReleaseParser.parse(releaseJson(prerelease = true)))
    }

    @Test
    fun rejectsBadTags() {
        for (tag in listOf("1.2.0", "v1.2", "v1.2.3.4", "v1.2.3-beta", "release-1.2.0", "v99999999999999999999999.0.0")) {
            assertNull("tag=$tag", GithubReleaseParser.parse(releaseJson(tag = tag)))
        }
    }

    @Test
    fun rejectsWrongAssetNamesStatesAndUrls() {
        assertNull(GithubReleaseParser.parse(releaseJson(apkName = "other.apk")))
        assertNull(GithubReleaseParser.parse(releaseJson(checksumName = "home-widget-1.2.0.sha256")))
        assertNull(GithubReleaseParser.parse(releaseJson(apkState = "pending")))
        assertNull(GithubReleaseParser.parse(releaseJson(checksumState = "new")))
        assertNull(GithubReleaseParser.parse(releaseJson(includeChecksum = false)))
        assertNull(
            GithubReleaseParser.parse(
                releaseJson(
                    apkUrl = "https://github.com/evil-team/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
                ),
            ),
        )
        assertNull(
            GithubReleaseParser.parse(
                releaseJson(
                    apkUrl = "http://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
                ),
            ),
        )
        assertNull(
            GithubReleaseParser.parse(
                releaseJson(
                    apkUrl = "https://github.com/GrangbelrLurain/home-widget/releases/download/v9.9.9/home-widget-1.2.0.apk",
                ),
            ),
        )
        assertNull(
            GithubReleaseParser.parse(
                releaseJson(
                    apkUrl = "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk?token=x",
                ),
            ),
        )
    }

    @Test
    fun rejectsMalformedDigestButAcceptsUppercaseHex() {
        assertNull(GithubReleaseParser.parse(releaseJson(apkDigest = "sha256:not-hex")))
        assertNull(GithubReleaseParser.parse(releaseJson(apkDigest = "md5:${"a".repeat(32)}")))
        assertNull(GithubReleaseParser.parse(releaseJson(apkDigest = "sha256:${"a".repeat(63)}")))
        val upper = GithubReleaseParser.parse(releaseJson(apkDigest = "sha256:${"A".repeat(64)}"))
        assertEquals("a".repeat(64), upper!!.apkAsset.digestHex)
    }

    @Test
    fun rejectsGarbageJson() {
        assertNull(GithubReleaseParser.parse("not json"))
        assertNull(GithubReleaseParser.parse("{}"))
        assertNull(GithubReleaseParser.parse(""))
    }

    @Test
    fun parsesRealApiShapeWithUploaderAndUnknownFields() {
        // Fictitious v1.2.0 in the exact shape the GitHub API returns:
        // uploaded state, sha256 digest, content_type, size, an uploader
        // object, and extra fields this client does not know about.
        val json = """
        {
          "url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/210000001",
          "assets_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/210000001/assets",
          "upload_url": "https://uploads.github.com/repos/GrangbelrLurain/home-widget/releases/210000001/assets{?name,label}",
          "html_url": "https://github.com/GrangbelrLurain/home-widget/releases/tag/v1.2.0",
          "id": 210000001,
          "author": {"login": "someone", "id": 4242, "type": "User",
                     "avatar_url": "https://avatars.githubusercontent.com/u/4242?v=4"},
          "node_id": "RE_kwDOExampleNode",
          "tag_name": "v1.2.0",
          "target_commitish": "main",
          "name": "1.2.0",
          "draft": false,
          "prerelease": false,
          "created_at": "2026-12-21T09:00:00Z",
          "published_at": "2026-12-21T09:05:00Z",
          "assets": [
            {
              "url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/assets/310000001",
              "id": 310000001,
              "node_id": "RA_kwDOExampleAsset",
              "name": "home-widget-1.2.0.apk",
              "label": "",
              "uploader": {"login": "someone", "id": 4242,
                           "avatar_url": "https://avatars.githubusercontent.com/u/4242?v=4",
                           "type": "User"},
              "content_type": "application/vnd.android.package-archive",
              "state": "uploaded",
              "size": 2876543,
              "digest": "sha256:9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
              "download_count": 17,
              "created_at": "2026-12-21T09:04:12Z",
              "updated_at": "2026-12-21T09:04:15Z",
              "browser_download_url": "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
              "some_future_field": {"nested": [1, 2, 3]}
            },
            {
              "url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/assets/310000002",
              "id": 310000002,
              "node_id": "RA_kwDOExampleAsset2",
              "name": "home-widget-1.2.0.apk.sha256",
              "label": "",
              "uploader": {"login": "someone", "id": 4242, "type": "User"},
              "content_type": "text/plain; charset=utf-8",
              "state": "uploaded",
              "size": 86,
              "digest": "sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
              "download_count": 17,
              "created_at": "2026-12-21T09:04:16Z",
              "updated_at": "2026-12-21T09:04:16Z",
              "browser_download_url": "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk.sha256"
            }
          ],
          "tarball_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/210000001/tarball/v1.2.0",
          "zipball_url": "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/210000001/zipball/v1.2.0",
          "body": "릴리스 메모",
          "reactions": {"url": "https://api.github.com/x", "total_count": 3}
        }
        """.trimIndent()
        val parsed = GithubReleaseParser.parse(json)
        assertTrue(parsed != null)
        parsed!!
        assertEquals("1.2.0", parsed.version)
        assertEquals("v1.2.0", parsed.tagName)
        assertEquals(
            "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
            parsed.apkAsset.digestHex,
        )
        assertEquals(
            "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
            parsed.apkAsset.browserDownloadUrl,
        )
        assertEquals(
            "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk.sha256",
            parsed.checksumAsset.browserDownloadUrl,
        )
    }

    @Test
    fun configUrlsMatchExpectedReleaseLayout() {
        assertEquals(
            "https://api.github.com/repos/GrangbelrLurain/home-widget/releases/latest",
            GithubUpdateConfig.API_LATEST_URL,
        )
        assertEquals(
            "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk",
            GithubUpdateConfig.apkDownloadUrl("1.2.0"),
        )
        assertEquals(
            "https://github.com/GrangbelrLurain/home-widget/releases/download/v1.2.0/home-widget-1.2.0.apk.sha256",
            GithubUpdateConfig.checksumDownloadUrl("1.2.0"),
        )
    }
}
