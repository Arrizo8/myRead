package com.huqp.read.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * APK 安装（sideload 自更新）。
 *
 * Android 8+ 起安装本地包必须走两步：
 * 1. 文件要通过 FileProvider 暴露成 content:// URI（直接把 file:// 丢给安装器会抛 FileUriExposedException）；
 * 2. 用户要为「本 App」打开「允许安装未知应用」（Android 8 之前是全局开关）。
 */
internal object ApkInstaller {

    private const val APK_MIME = "application/vnd.android.package-archive"

    private fun authority(context: Context) = "${context.packageName}.fileprovider"

    /** 当前是否已获得「安装未知应用」授权 */
    fun canInstall(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    /** 跳到本 App 的「安装未知应用」授权页；老系统回落到安全设置 */
    fun openInstallPermissionSettings(context: Context) {
        val appDetail = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(appDetail) }.isSuccess ||
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
        if (!opened) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    /** 唤起系统安装器。成功只代表「安装界面已拉起」，用户点确认后由系统完成升级。 */
    fun install(context: Context, apk: File): Result<Unit> = runCatching {
        require(apk.isFile) { "安装包不存在" }
        val uri = FileProvider.getUriForFile(context, authority(context), apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // applicationContext 启动 Activity 必须带 NEW_TASK
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
