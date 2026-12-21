package com.huqp.read.update

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

internal data class ApkIdentity(
    val packageName: String,
    val versionCode: Long,
    val signers: Set<String>,
    val signingHistory: Set<String> = emptySet(),
)

@Suppress("DEPRECATION")
internal fun PackageManager.readUpdateIdentities(packageName: String, path: String): Pair<ApkIdentity, ApkIdentity> {
    val flags = if (Build.VERSION.SDK_INT >= 28) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }
    val installed = getPackageInfo(packageName, flags)
    val archive = getPackageArchiveInfo(path, flags) ?: error("安装包无法解析，请重新下载")
    return installed.identity() to archive.identity()
}

@Suppress("DEPRECATION")
private fun PackageInfo.identity(): ApkIdentity {
    if (Build.VERSION.SDK_INT < 28) {
        return ApkIdentity(packageName, versionCode.toLong(), signatures.orEmpty().map { it.toCharsString() }.toSet())
    }
    val info = signingInfo ?: error("无法读取应用签名")
    val history = if (info.hasMultipleSigners()) emptySet() else {
        info.signingCertificateHistory.orEmpty().map { it.toCharsString() }.toSet()
    }
    return ApkIdentity(packageName, longVersionCode, info.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet(), history)
}

internal fun verifyUpdateIdentity(installed: ApkIdentity, archive: ApkIdentity, expectedCode: Long) {
    require(archive.packageName == installed.packageName) { "安装包与当前应用的包名不一致" }
    require(archive.versionCode == expectedCode) { "安装包版本号与更新清单不符，请重新检查更新" }
    require(archive.versionCode > installed.versionCode) { "安装包版本不高于当前版本，请重新检查更新" }
    require(installed.signers.isNotEmpty() && archive.signers.isNotEmpty()) { "安装包缺少可验证的签名" }
    // 只接受新包向前证明旧签名的轮换链。多个签名者必须完全相同，不能仅有交集。
    val rotated = installed.signers.size == 1 && archive.signers.size == 1 &&
        installed.signers.single() in archive.signingHistory
    require(archive.signers == installed.signers || rotated) {
        "安装包签名与当前应用不符，请确认使用同一签名的正式版本"
    }
}
