package com.deletehorizon.homewidget.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.deletehorizon.homewidget.pure.ApkIdentity
import com.deletehorizon.homewidget.pure.ApkRefusal
import com.deletehorizon.homewidget.pure.ApkVerifier
import com.deletehorizon.homewidget.pure.ChecksumParser
import java.io.File

/**
 * Reads package identity (name, versionCode, versionName, current signer
 * certificates) for the installed app and for a downloaded candidate APK
 * via `PackageManager`, reduced to the pure [ApkIdentity] values the
 * verifier compares.
 */
object ApkIdentityReader {

    fun installedIdentity(context: Context): ApkIdentity {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES,
        )
        return identityOf(info)
    }

    fun candidateIdentity(context: Context, file: File): ApkIdentity? {
        val info = context.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: return null
        return identityOf(info)
    }

    /** Null means the candidate may be offered to PackageInstaller. */
    fun verifyCandidate(
        context: Context,
        file: File,
        expectedVersionName: String,
    ): ApkRefusal? {
        val candidate = candidateIdentity(context, file) ?: return ApkRefusal.INVALID_APK
        val installed = installedIdentity(context)
        return ApkVerifier.verify(
            candidate = candidate,
            installed = installed,
            expectedVersionName = expectedVersionName,
            expectedPackageName = context.packageName,
        )
    }

    private fun identityOf(info: PackageInfo): ApkIdentity {
        val signers = info.signingInfo?.apkContentsSigners
        return ApkIdentity(
            packageName = info.packageName,
            versionCode = info.longVersionCode,
            versionName = info.versionName,
            signerCertHexes = signers?.map { ChecksumParser.sha256Hex(it.toByteArray()) }
                ?: emptyList(),
        )
    }
}
