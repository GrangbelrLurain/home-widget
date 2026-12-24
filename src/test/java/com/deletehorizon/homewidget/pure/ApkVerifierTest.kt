package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkVerifierTest {

    private val pkg = "com.deletehorizon.homewidget"
    private val certA = "aa".repeat(32)
    private val certB = "bb".repeat(32)

    private fun installed() = ApkIdentity(pkg, 4, "1.0.3", listOf(certA))
    private fun candidate(
        packageName: String? = pkg,
        versionCode: Long = 5,
        versionName: String? = "1.1.0",
        certs: List<String> = listOf(certA),
    ) = ApkIdentity(packageName, versionCode, versionName, certs)

    private fun verify(c: ApkIdentity?) = ApkVerifier.verify(c, installed(), "1.1.0", pkg)

    @Test
    fun acceptsExactNewerSameSignedApk() {
        assertNull(verify(candidate()))
        // Case-insensitive cert hex.
        assertNull(verify(candidate(certs = listOf(certA.uppercase()))))
    }

    @Test
    fun rejectsWrongPackage() {
        assertEquals(ApkRefusal.PACKAGE_MISMATCH, verify(candidate(packageName = "com.example.other")))
        assertEquals(ApkRefusal.PACKAGE_MISMATCH, verify(candidate(packageName = null)))
        assertEquals(ApkRefusal.PACKAGE_MISMATCH, verify(candidate(packageName = "")))
    }

    @Test
    fun rejectsNonGreaterVersionCode() {
        assertEquals(ApkRefusal.VERSION_CODE_NOT_GREATER, verify(candidate(versionCode = 4)))
        assertEquals(ApkRefusal.VERSION_CODE_NOT_GREATER, verify(candidate(versionCode = 3)))
        assertNull(verify(candidate(versionCode = 5)))
        assertNull(verify(candidate(versionCode = 99)))
    }

    @Test
    fun rejectsWrongVersionName() {
        assertEquals(ApkRefusal.VERSION_NAME_MISMATCH, verify(candidate(versionName = "1.2.0")))
        assertEquals(ApkRefusal.VERSION_NAME_MISMATCH, verify(candidate(versionName = "v1.1.0")))
        assertEquals(ApkRefusal.VERSION_NAME_MISMATCH, verify(candidate(versionName = null)))
    }

    @Test
    fun rejectsWrongSignerAndUnsigned() {
        assertEquals(ApkRefusal.SIGNER_MISMATCH, verify(candidate(certs = listOf(certB))))
        assertEquals(ApkRefusal.UNSIGNED, verify(candidate(certs = emptyList())))
        // Extra signer changes the set.
        assertEquals(ApkRefusal.SIGNER_MISMATCH, verify(candidate(certs = listOf(certA, certB))))
        assertEquals(ApkRefusal.SIGNER_MISMATCH, verify(candidate(certs = listOf(certA, certA))))
    }

    @Test
    fun rejectsNullCandidateAndUnsignedInstalled() {
        assertEquals(ApkRefusal.INVALID_APK, verify(null))
        val unsignedInstalled = installed().copy(signerCertHexes = emptyList())
        assertEquals(
            ApkRefusal.UNSIGNED,
            ApkVerifier.verify(candidate(), unsignedInstalled, "1.1.0", pkg),
        )
    }

    @Test
    fun signerRefusalMessageIsExact() {
        assertEquals("서명이 달라 설치하지 않았습니다.", ApkVerifier.messageFor(ApkRefusal.SIGNER_MISMATCH))
        assertEquals("서명이 달라 설치하지 않았습니다.", ApkVerifier.messageFor(ApkRefusal.UNSIGNED))
    }

    @Test
    fun installStatusMessagesAreShortKorean() {
        assertEquals("설치가 취소되었습니다.", InstallStatusMessages.messageFor(InstallStatusMessages.STATUS_FAILURE_ABORTED))
        assertEquals("저장 공간이 부족합니다.", InstallStatusMessages.messageFor(InstallStatusMessages.STATUS_FAILURE_STORAGE))
        assertEquals("이 버전은 설치할 수 없습니다.", InstallStatusMessages.messageFor(InstallStatusMessages.STATUS_FAILURE_INCOMPATIBLE))
        assertEquals("설치에 실패했습니다.", InstallStatusMessages.messageFor(-999))
    }

    @Test
    fun updateStateTextRules() {
        assertEquals(
            "새 버전 1.2.0 사용 가능",
            UpdateStateText.resolve("1.2.0", manualCheckFailed = true, hasCheckedSuccessfully = false),
        )
        assertEquals(
            "확인하지 못했습니다",
            UpdateStateText.resolve(null, manualCheckFailed = true, hasCheckedSuccessfully = false),
        )
        assertEquals(
            "최신 버전을 사용 중입니다",
            UpdateStateText.resolve(null, manualCheckFailed = false, hasCheckedSuccessfully = true),
        )
        assertEquals(
            "아직 확인하지 않았습니다",
            UpdateStateText.resolve(null, manualCheckFailed = false, hasCheckedSuccessfully = false),
        )
    }
}
