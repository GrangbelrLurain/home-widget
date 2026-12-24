package com.deletehorizon.homewidget.pure

/**
 * Identity of an installed or candidate APK, reduced to plain values so the
 * install policy can be unit tested without Android. Signer certificates are
 * represented as lowercase hex (of the certificate bytes).
 */
data class ApkIdentity(
    val packageName: String?,
    val versionCode: Long,
    val versionName: String?,
    val signerCertHexes: List<String> = emptyList(),
)

enum class ApkRefusal {
    INVALID_APK,
    PACKAGE_MISMATCH,
    VERSION_CODE_NOT_GREATER,
    VERSION_NAME_MISMATCH,
    SIGNER_MISMATCH,
    UNSIGNED,
}

/**
 * Refuses an install unless the candidate is exactly our package, with a
 * strictly greater versionCode, the release versionName, and a signer set
 * equal to the installed app's current signer set. Unsigned or null signer
 * information on either side is a refusal, never a pass.
 */
object ApkVerifier {

    fun verify(
        candidate: ApkIdentity?,
        installed: ApkIdentity,
        expectedVersionName: String,
        expectedPackageName: String,
    ): ApkRefusal? {
        if (candidate == null) return ApkRefusal.INVALID_APK
        if (candidate.packageName.isNullOrBlank() ||
            candidate.packageName != expectedPackageName ||
            installed.packageName != expectedPackageName ||
            candidate.packageName != installed.packageName
        ) {
            return ApkRefusal.PACKAGE_MISMATCH
        }
        if (candidate.versionName != expectedVersionName) {
            return ApkRefusal.VERSION_NAME_MISMATCH
        }
        if (candidate.versionCode <= installed.versionCode) {
            return ApkRefusal.VERSION_CODE_NOT_GREATER
        }
        val candidateSigners = candidate.signerCertHexes.map { it.lowercase() }
        val installedSigners = installed.signerCertHexes.map { it.lowercase() }
        if (candidateSigners.isEmpty() || installedSigners.isEmpty()) {
            return ApkRefusal.UNSIGNED
        }
        if (candidateSigners.toSet() != installedSigners.toSet() ||
            candidateSigners.size != installedSigners.size
        ) {
            return ApkRefusal.SIGNER_MISMATCH
        }
        return null
    }

    const val SIGNER_REFUSAL_MESSAGE = "서명이 달라 설치하지 않았습니다."

    fun messageFor(refusal: ApkRefusal): String = when (refusal) {
        ApkRefusal.SIGNER_MISMATCH, ApkRefusal.UNSIGNED -> SIGNER_REFUSAL_MESSAGE
        ApkRefusal.INVALID_APK -> "설치 파일을 확인할 수 없습니다."
        ApkRefusal.PACKAGE_MISMATCH -> "앱 정보가 달라 설치하지 않았습니다."
        ApkRefusal.VERSION_CODE_NOT_GREATER -> "이미 설치된 버전보다 최신이 아니라 설치하지 않았습니다."
        ApkRefusal.VERSION_NAME_MISMATCH -> "버전 정보가 달라 설치하지 않았습니다."
    }
}
