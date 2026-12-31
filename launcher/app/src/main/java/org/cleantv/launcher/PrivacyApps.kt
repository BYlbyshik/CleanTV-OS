@file:Suppress("DEPRECATION")

package org.cleantv.launcher

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.Signature
import android.os.Build
import android.os.Process
import java.io.File

private data class VerifiedSigner(val current: Signature, val lineage: Set<Signature>)

private fun PackageInfo.singleSigner(): VerifiedSigner? {
    if (Build.VERSION.SDK_INT >= 28) {
        val signer = signingInfo ?: return null
        if (signer.hasMultipleSigners()) return null
        val current = signer.apkContentsSigners?.singleOrNull() ?: return null
        val chain = signer.signingCertificateHistory?.toSet() ?: return null
        if (current !in chain) return null
        return VerifiedSigner(current, chain)
    }
    // Before Android 9 there was no SigningInfo API. Never pick just the
    // first certificate from a set of multiple signers.
    val current = signatures?.singleOrNull() ?: return null
    return VerifiedSigner(current, setOf(current))
}

private fun PackageManager.ordinaryPermissions(info: PackageInfo): Boolean {
    val permissions = info.requestedPermissions ?: return false
    val flags = info.requestedPermissionsFlags ?: return false
    if (permissions.size != flags.size || Manifest.permission.INTERNET !in permissions ||
        checkPermission(Manifest.permission.INTERNET, info.packageName) != PackageManager.PERMISSION_GRANTED
    ) return false
    for ((index, permission) in permissions.withIndex()) {
        if (flags[index] and PackageInfo.REQUESTED_PERMISSION_GRANTED == 0) continue
        if (!permission.startsWith("android.permission.")) continue
        val declaration = getPermissionInfo(permission, 0)
        val protection = declaration.protectionLevel
        when (protection and PermissionInfo.PROTECTION_MASK_BASE) {
            PermissionInfo.PROTECTION_SIGNATURE, PermissionInfo.PROTECTION_SIGNATURE_OR_SYSTEM -> return false
        }
        if (protection and PermissionInfo.PROTECTION_FLAG_PRIVILEGED != 0) return false
    }
    return true
}

private fun PackageManager.verifiedApp(
    id: String, entry: Entry, flags: Int, platform: VerifiedSigner
): PrivacyApp? {
    val activity = entry.app?.activityInfo ?: return null
    if (!activity.enabled || !activity.exported || activity.packageName != id) return null
    val info = getPackageInfo(id, flags or PackageManager.GET_PERMISSIONS)
    val app = info.applicationInfo ?: return null
    if (info.packageName != id || app.packageName != id || !app.enabled ||
        activity.applicationInfo?.uid != app.uid ||
        app.flags and ApplicationInfo.FLAG_INSTALLED == 0 ||
        app.flags and ApplicationInfo.FLAG_PERSISTENT != 0
    ) return null
    if (Build.VERSION.SDK_INT >= 24 && app.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return null
    if (Build.VERSION.SDK_INT >= 26 && isInstantApp(id)) return null
    if (!IsolationPolicy.ordinaryPath(
            File(app.sourceDir ?: return null).canonicalPath,
            app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        )) return null

    // Package visibility can filter getPackagesForUid. Independently require
    // the canonical UID name and reject even a declared shared identity.
    if (!IsolationPolicy.isolatedUid(
            id, app.uid, Process.myUid(), info.sharedUserId,
            getPackagesForUid(app.uid)?.toList(), getNameForUid(app.uid)
        )) return null
    val signer = info.singleSigner() ?: return null
    if (checkSignatures("android", id) != PackageManager.SIGNATURE_NO_MATCH ||
        signer.lineage.any { it in platform.lineage } || !ordinaryPermissions(info)
    ) return null
    return IsolationPolicy.candidate(id, entry.title, app.uid, info.firstInstallTime, signer.current.toByteArray())
}

/**
 * Fresh, launchable apps only. Use on a worker, before establishing each tunnel.
 * Visibility restrictions, uninstalls and missing metadata remove the exception.
 */
internal fun Context.privacyApps(): List<PrivacyApp> {
    val pm = packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    return try {
        val platform = pm.getPackageInfo("android", flags).singleSigner() ?: return emptyList()
        applications().mapNotNull { (id, entry) ->
            if (id == packageName) return@mapNotNull null
            try {
                pm.verifiedApp(id, entry, flags, platform)
            } catch (_: Exception) {
                null
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
