package com.deletehorizon.homewidget.data

import com.deletehorizon.homewidget.pure.ChecksumParser
import com.deletehorizon.homewidget.pure.ReleaseCandidate
import java.io.File

enum class DownloadFailure {
    CHECKSUM_UNAVAILABLE,
    CHECKSUM_INVALID,
    DOWNLOAD_FAILED,
    TOO_LARGE,
    HASH_MISMATCH,
    CANCELLED,
}

sealed class UpdateDownloadOutcome {
    data class Success(val file: File, val sha256Hex: String) : UpdateDownloadOutcome()
    data class Failed(val reason: DownloadFailure) : UpdateDownloadOutcome()
}

/**
 * Downloads a candidate APK into app-private cache under a temp name,
 * hashing while writing, then compares the hash against the `.sha256` file
 * and, when present, the API `digest` field. Any failure or cancellation
 * deletes the temp file; leftovers are cleaned on the next run.
 */
class UpdateDownloader(private val client: GithubUpdateClient) {

    fun downloadAndVerify(
        candidate: ReleaseCandidate,
        cacheDir: File,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): UpdateDownloadOutcome {
        cleanLeftovers(cacheDir)
        val temp = tempFile(cacheDir)

        val checksumOutcome = client.fetchText(
            url = candidate.checksumAsset.browserDownloadUrl,
            maxBytes = GithubUpdateClient.MAX_CHECKSUM_BYTES,
            accept = "text/plain",
        )
        val checksumText = when (checksumOutcome) {
            is TextFetchOutcome.Success -> checksumOutcome.text
            else -> return UpdateDownloadOutcome.Failed(DownloadFailure.CHECKSUM_UNAVAILABLE)
        }
        val expectedChecksum = ChecksumParser.parseSha256File(checksumText)
            ?: return UpdateDownloadOutcome.Failed(DownloadFailure.CHECKSUM_INVALID)
        val apiDigest = candidate.apkAsset.digestHex

        val downloaded = client.downloadToFile(
            url = candidate.apkAsset.browserDownloadUrl,
            dest = temp,
            onProgress = onProgress,
            isCancelled = isCancelled,
        )
        return when (downloaded) {
            is ApkDownloadOutcome.Success -> {
                val actual = downloaded.sha256Hex
                if (!actual.equals(expectedChecksum, ignoreCase = true) ||
                    (apiDigest != null && !actual.equals(apiDigest, ignoreCase = true))
                ) {
                    temp.delete()
                    UpdateDownloadOutcome.Failed(DownloadFailure.HASH_MISMATCH)
                } else {
                    UpdateDownloadOutcome.Success(file = temp, sha256Hex = actual)
                }
            }
            is ApkDownloadOutcome.Failed -> {
                temp.delete()
                UpdateDownloadOutcome.Failed(
                    when (downloaded.reason) {
                        UpdateFailureReason.CANCELLED -> DownloadFailure.CANCELLED
                        UpdateFailureReason.TOO_LARGE -> DownloadFailure.TOO_LARGE
                        else -> DownloadFailure.DOWNLOAD_FAILED
                    },
                )
            }
        }
    }

    companion object {
        const val TEMP_PREFIX = "app-update-"
        const val TEMP_NAME = "app-update-download.tmp"

        fun tempFile(cacheDir: File): File = File(cacheDir, TEMP_NAME)

        /**
         * Deletes leftover temp files. With [maxAgeMillis] set, only files
         * older than that are removed (the daily worker uses this so it can
         * never delete a file a running download is using); without it every
         * leftover goes (the downloader calls this before it starts).
         */
        fun cleanLeftovers(
            cacheDir: File,
            maxAgeMillis: Long? = null,
            nowMillis: Long = System.currentTimeMillis(),
        ) {
            val files = runCatching { cacheDir.listFiles() }.getOrNull() ?: return
            for (file in files) {
                if (!file.isFile || !file.name.startsWith(TEMP_PREFIX)) continue
                if (maxAgeMillis != null && nowMillis - file.lastModified() < maxAgeMillis) {
                    continue
                }
                runCatching { file.delete() }
            }
        }

        fun messageFor(failure: DownloadFailure): String = when (failure) {
            DownloadFailure.CHECKSUM_UNAVAILABLE -> "확인 파일을 가져오지 못했습니다."
            DownloadFailure.CHECKSUM_INVALID -> "확인 파일 형식을 확인할 수 없습니다."
            DownloadFailure.DOWNLOAD_FAILED -> "다운로드하지 못했습니다."
            DownloadFailure.TOO_LARGE -> "파일이 너무 커서 다운로드하지 않았습니다."
            DownloadFailure.HASH_MISMATCH -> "다운로드한 파일의 확인값이 달라 설치하지 않았습니다."
            DownloadFailure.CANCELLED -> "다운로드가 취소되었습니다."
        }
    }
}
