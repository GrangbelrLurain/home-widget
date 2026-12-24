package com.deletehorizon.homewidget.pure

import com.deletehorizon.homewidget.data.ApkDownloadOutcome
import com.deletehorizon.homewidget.data.GithubUpdateClient
import com.deletehorizon.homewidget.data.RawHttpResponse
import com.deletehorizon.homewidget.data.TextFetchOutcome
import com.deletehorizon.homewidget.data.UpdateCheckResult
import com.deletehorizon.homewidget.data.UpdateDownloader
import com.deletehorizon.homewidget.data.UpdateDownloadOutcome
import com.deletehorizon.homewidget.data.UpdateFailureReason
import com.deletehorizon.homewidget.data.UpdateTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files

class GithubUpdateClientTest {

    private data class RecordedRequest(val url: String, val accept: String, val userAgent: String)

    private class FakeTransport(
        private val handler: (String) -> RawHttpResponse,
    ) : UpdateTransport {
        val requests = mutableListOf<RecordedRequest>()
        override fun open(url: URL, accept: String, userAgent: String): RawHttpResponse {
            requests += RecordedRequest(url.toString(), accept, userAgent)
            return handler(url.toString())
        }
    }

    private fun bytesResponse(
        body: ByteArray,
        status: Int = 200,
        headers: Map<String, String> = emptyMap(),
    ): RawHttpResponse = RawHttpResponse(
        status = status,
        headers = headers + ("content-length" to body.size.toString()),
        body = ByteArrayInputStream(body),
    )

    private fun zeroStream(total: Long): InputStream = object : InputStream() {
        private var remaining = total
        override fun read(): Int {
            if (remaining <= 0) return -1
            remaining--
            return 0
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = minOf(len.toLong(), remaining).toInt()
            for (i in 0 until n) b[off + i] = 0
            remaining -= n
            return n
        }
    }

    private fun releaseJson(version: String = "1.2.0"): String {
        val digest = "a".repeat(64)
        return """
        {"tag_name":"v$version","draft":false,"prerelease":false,"name":"x","assets":[
          {"name":"home-widget-$version.apk","state":"uploaded",
           "browser_download_url":"https://github.com/GrangbelrLurain/home-widget/releases/download/v$version/home-widget-$version.apk",
           "digest":"sha256:$digest"},
          {"name":"home-widget-$version.apk.sha256","state":"uploaded",
           "browser_download_url":"https://github.com/GrangbelrLurain/home-widget/releases/download/v$version/home-widget-$version.apk.sha256"}
        ]}
        """.trimIndent()
    }

    private val clientUa = "home-widget/1.1.0"

    @Test
    fun capsHaveRequiredValues() {
        assertEquals(512 * 1024, GithubUpdateClient.MAX_JSON_BYTES)
        assertEquals(1024, GithubUpdateClient.MAX_CHECKSUM_BYTES)
        assertEquals(50 * 1024 * 1024, GithubUpdateClient.MAX_APK_BYTES)
        assertEquals(5, GithubUpdateClient.MAX_REDIRECTS)
    }

    @Test
    fun fetchLatestSendsOnlySafeHeaders() {
        val transport = FakeTransport { url ->
            assertEquals(GithubUpdateConfig.API_LATEST_URL, url)
            bytesResponse(releaseJson().toByteArray())
        }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val result = client.fetchLatestRelease("1.1.0")
        assertTrue(result is UpdateCheckResult.Available)
        assertEquals("1.2.0", (result as UpdateCheckResult.Available).release.version)
        assertEquals(1, transport.requests.size)
        val req = transport.requests.single()
        assertEquals(clientUa, req.userAgent)
        assertTrue(req.accept.contains("json"))
    }

    @Test
    fun olderOrSameLatestIsUpToDate() {
        val transport = FakeTransport { bytesResponse(releaseJson("1.1.0").toByteArray()) }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        assertTrue(client.fetchLatestRelease("1.1.0") is UpdateCheckResult.UpToDate)

        val oldTransport = FakeTransport { bytesResponse(releaseJson("1.0.0").toByteArray()) }
        val oldClient = GithubUpdateClient(oldTransport, userAgent = clientUa)
        assertTrue(oldClient.fetchLatestRelease("1.1.0") is UpdateCheckResult.UpToDate)
    }

    @Test
    fun notFound404MeansNoRelease() {
        val transport = FakeTransport { RawHttpResponse(404, body = ByteArrayInputStream(ByteArray(0))) }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        assertTrue(client.fetchLatestRelease("1.0.0") is UpdateCheckResult.NoRelease)
    }

    @Test
    fun rateLimitedAndOfflineAreQuietFailures() {
        val limited = GithubUpdateClient(
            FakeTransport { RawHttpResponse(429, body = ByteArrayInputStream(ByteArray(0))) },
            userAgent = clientUa,
        )
        val r1 = limited.fetchLatestRelease("1.1.0")
        assertTrue(r1 is UpdateCheckResult.Failed)
        assertEquals(UpdateFailureReason.RATE_LIMITED, (r1 as UpdateCheckResult.Failed).reason)

        val limited403 = GithubUpdateClient(
            FakeTransport {
                RawHttpResponse(
                    403,
                    headers = mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "123"),
                    body = ByteArrayInputStream(ByteArray(0)),
                )
            },
            userAgent = clientUa,
        )
        val r2 = limited403.fetchLatestRelease("1.1.0")
        assertEquals(UpdateFailureReason.RATE_LIMITED, (r2 as UpdateCheckResult.Failed).reason)

        val broken = GithubUpdateClient(
            object : UpdateTransport {
                override fun open(url: URL, accept: String, userAgent: String): RawHttpResponse =
                    throw java.io.IOException("offline")
            },
            userAgent = clientUa,
        )
        val r3 = broken.fetchLatestRelease("1.1.0")
        assertEquals(UpdateFailureReason.NETWORK, (r3 as UpdateCheckResult.Failed).reason)
    }

    @Test
    fun followsRedirectsOnlyToAllowedHosts() {
        val redirectTarget =
            "https://objects.githubusercontent.com/github-production-release-asset-2e65be/123?sig=abc"
        val transport = FakeTransport { url ->
            when (url) {
                GithubUpdateConfig.API_LATEST_URL -> RawHttpResponse(
                    302,
                    headers = mapOf("location" to redirectTarget),
                    body = ByteArrayInputStream(ByteArray(0)),
                )
                redirectTarget -> bytesResponse(releaseJson().toByteArray())
                else -> RawHttpResponse(500, body = ByteArrayInputStream(ByteArray(0)))
            }
        }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val result = client.fetchLatestRelease("1.1.0")
        assertTrue(result is UpdateCheckResult.Available)
        assertEquals(2, transport.requests.size)
        // Every hop carried the same safe headers.
        assertTrue(transport.requests.all { it.userAgent == clientUa })
    }

    @Test
    fun redirectToEvilHostOrHttpIsRefused() {
        for (location in listOf(
            "https://evil.example/steal",
            "http://api.github.com/repos/x/y/releases/latest",
            "https://github.com.evil.example/x",
            "https://user@github.com/x",
        )) {
            val transport = FakeTransport {
                RawHttpResponse(
                    302,
                    headers = mapOf("location" to location),
                    body = ByteArrayInputStream(ByteArray(0)),
                )
            }
            val client = GithubUpdateClient(transport, userAgent = clientUa)
            val result = client.fetchLatestRelease("1.1.0")
            assertTrue("location=$location", result is UpdateCheckResult.Failed)
            assertEquals(
                UpdateFailureReason.DISALLOWED_URL,
                (result as UpdateCheckResult.Failed).reason,
            )
            // Never actually requested the banned URL.
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun tooManyRedirectsFails() {
        var counter = 0
        val transport = FakeTransport {
            counter++
            RawHttpResponse(
                302,
                headers = mapOf("location" to "https://github.com/loop/$counter"),
                body = ByteArrayInputStream(ByteArray(0)),
            )
        }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val result = client.fetchLatestRelease("1.1.0")
        assertTrue(result is UpdateCheckResult.Failed)
        assertEquals(UpdateFailureReason.TOO_MANY_REDIRECTS, (result as UpdateCheckResult.Failed).reason)
        // Initial request + at most 5 followed redirects.
        assertTrue(transport.requests.size <= 6)
    }

    @Test
    fun jsonOverCapFails() {
        val big = ByteArray(GithubUpdateClient.MAX_JSON_BYTES + 1) { 'x'.code.toByte() }
        val transport = FakeTransport { bytesResponse(big) }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val result = client.fetchLatestRelease("1.1.0")
        assertTrue(result is UpdateCheckResult.Failed)
        assertEquals(UpdateFailureReason.TOO_LARGE, (result as UpdateCheckResult.Failed).reason)
    }

    @Test
    fun checksumOverCapFails() {
        val transport = FakeTransport {
            bytesResponse(ByteArray(GithubUpdateClient.MAX_CHECKSUM_BYTES + 1) { 'a'.code.toByte() })
        }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val outcome = client.fetchText(
            GithubUpdateConfig.checksumDownloadUrl("1.2.0"),
            GithubUpdateClient.MAX_CHECKSUM_BYTES,
            "text/plain",
        )
        assertTrue(outcome is TextFetchOutcome.Failed)
        assertEquals(UpdateFailureReason.TOO_LARGE, (outcome as TextFetchOutcome.Failed).reason)
    }

    @Test
    fun apkDownloadHashesAndReportsProgress() {
        val apkBytes = "fake-apk-bytes".toByteArray()
        val transport = FakeTransport { bytesResponse(apkBytes) }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val dir = Files.createTempDirectory("hw-update-test").toFile()
        try {
            val dest = File(dir, "app-update-download.tmp")
            var lastProgress = -1L
            val outcome = client.downloadToFile(
                GithubUpdateConfig.apkDownloadUrl("1.2.0"),
                dest,
                onProgress = { done, _ -> lastProgress = done },
            )
            assertTrue(outcome is ApkDownloadOutcome.Success)
            outcome as ApkDownloadOutcome.Success
            assertEquals(ChecksumParser.sha256Hex(apkBytes), outcome.sha256Hex)
            assertEquals(apkBytes.size.toLong(), outcome.bytesDownloaded)
            assertEquals(apkBytes.size.toLong(), lastProgress)
            assertTrue(dest.readBytes().contentEquals(apkBytes))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun apkOverCapFailsAndDeletesFile() {
        val transport = FakeTransport {
            RawHttpResponse(
                200,
                headers = mapOf("content-length" to (GithubUpdateClient.MAX_APK_BYTES + 1).toString()),
                body = zeroStream(GithubUpdateClient.MAX_APK_BYTES + 100L),
            )
        }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val dir = Files.createTempDirectory("hw-update-test").toFile()
        try {
            val dest = File(dir, "app-update-download.tmp")
            val outcome = client.downloadToFile(GithubUpdateConfig.apkDownloadUrl("1.2.0"), dest)
            assertTrue(outcome is ApkDownloadOutcome.Failed)
            assertEquals(UpdateFailureReason.TOO_LARGE, (outcome as ApkDownloadOutcome.Failed).reason)
            assertFalse(dest.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun downloadCancelledDeletesFile() {
        val apkBytes = ByteArray(100_000) { 1 }
        val transport = FakeTransport { bytesResponse(apkBytes) }
        val client = GithubUpdateClient(transport, userAgent = clientUa)
        val dir = Files.createTempDirectory("hw-update-test").toFile()
        try {
            val dest = File(dir, "app-update-download.tmp")
            var cancelled = false
            val outcome = client.downloadToFile(
                GithubUpdateConfig.apkDownloadUrl("1.2.0"),
                dest,
                onProgress = { _, _ -> cancelled = true },
                isCancelled = { cancelled },
            )
            assertTrue(outcome is ApkDownloadOutcome.Failed)
            assertEquals(UpdateFailureReason.CANCELLED, (outcome as ApkDownloadOutcome.Failed).reason)
            assertFalse(dest.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun candidateFor(apkBytes: ByteArray, checksumHex: String, apiDigestHex: String?): ReleaseCandidate {
        val version = "1.2.0"
        return ReleaseCandidate(
            version = version,
            tagName = "v$version",
            apkAsset = ReleaseAsset(
                name = GithubUpdateConfig.apkAssetName(version),
                browserDownloadUrl = GithubUpdateConfig.apkDownloadUrl(version),
                digestHex = apiDigestHex,
            ),
            checksumAsset = ReleaseAsset(
                name = GithubUpdateConfig.checksumAssetName(version),
                browserDownloadUrl = GithubUpdateConfig.checksumDownloadUrl(version),
            ),
        )
    }

    @Test
    fun downloaderVerifiesChecksumFileAndApiDigest() {
        val apkBytes = "signed-apk-content".toByteArray()
        val sha = ChecksumParser.sha256Hex(apkBytes)
        fun downloaderWith(checksumHex: String, apiDigest: String?): Pair<UpdateDownloader, File> {
            val transport = object : UpdateTransport {
                override fun open(url: URL, accept: String, userAgent: String): RawHttpResponse =
                    when (url.toString()) {
                        GithubUpdateConfig.checksumDownloadUrl("1.2.0") ->
                            bytesResponse("$checksumHex  home-widget-1.2.0.apk\n".toByteArray())
                        GithubUpdateConfig.apkDownloadUrl("1.2.0") -> bytesResponse(apkBytes)
                        else -> RawHttpResponse(404, body = ByteArrayInputStream(ByteArray(0)))
                    }
            }
            val dir = Files.createTempDirectory("hw-dl-test").toFile()
            return UpdateDownloader(GithubUpdateClient(transport, userAgent = clientUa)) to dir
        }

        // Both hashes match.
        downloaderWith(sha, sha).let { (downloader, dir) ->
            try {
                val outcome = downloader.downloadAndVerify(candidateFor(apkBytes, sha, sha), dir)
                assertTrue(outcome is UpdateDownloadOutcome.Success)
                assertTrue((outcome as UpdateDownloadOutcome.Success).file.exists())
            } finally {
                dir.deleteRecursively()
            }
        }
        // Checksum file matches but API digest does not.
        downloaderWith(sha, "b".repeat(64)).let { (downloader, dir) ->
            try {
                val outcome = downloader.downloadAndVerify(candidateFor(apkBytes, sha, "b".repeat(64)), dir)
                assertTrue(outcome is UpdateDownloadOutcome.Failed)
                assertEquals(
                    com.deletehorizon.homewidget.data.DownloadFailure.HASH_MISMATCH,
                    (outcome as UpdateDownloadOutcome.Failed).reason,
                )
                assertFalse(File(dir, UpdateDownloader.TEMP_NAME).exists())
            } finally {
                dir.deleteRecursively()
            }
        }
        // Checksum file itself does not match the bytes.
        downloaderWith("c".repeat(64), null).let { (downloader, dir) ->
            try {
                val outcome = downloader.downloadAndVerify(candidateFor(apkBytes, "c".repeat(64), null), dir)
                assertEquals(
                    com.deletehorizon.homewidget.data.DownloadFailure.HASH_MISMATCH,
                    (outcome as UpdateDownloadOutcome.Failed).reason,
                )
                assertFalse(File(dir, UpdateDownloader.TEMP_NAME).exists())
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun cleanLeftoversRemovesOnlyTempUpdateFiles() {
        val dir = Files.createTempDirectory("hw-clean-test").toFile()
        try {
            File(dir, "app-update-download.tmp").writeText("old")
            File(dir, "app-update-other.tmp").writeText("old")
            File(dir, "unrelated.txt").writeText("keep")
            UpdateDownloader.cleanLeftovers(dir)
            assertFalse(File(dir, "app-update-download.tmp").exists())
            assertFalse(File(dir, "app-update-other.tmp").exists())
            assertTrue(File(dir, "unrelated.txt").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cleanLeftoversWithMaxAgeKeepsFreshFiles() {
        val dir = Files.createTempDirectory("hw-clean-age-test").toFile()
        try {
            val now = 1_700_000_000_000L
            val hour = java.util.concurrent.TimeUnit.HOURS.toMillis(1)
            val stale = File(dir, "app-update-download.tmp").apply {
                writeText("old")
                setLastModified(now - 2 * hour)
            }
            val fresh = File(dir, "app-update-fresh.tmp").apply {
                writeText("new")
                setLastModified(now)
            }
            File(dir, "unrelated.txt").writeText("keep")
            UpdateDownloader.cleanLeftovers(dir, maxAgeMillis = hour, nowMillis = now)
            assertFalse("stale leftover removed", stale.exists())
            assertTrue("fresh file (maybe in use) kept", fresh.exists())
            assertTrue(File(dir, "unrelated.txt").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
