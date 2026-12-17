package com.huqp.read.update

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 版本检查 / APK 下载 / 包校验。
 *
 * 全程只用 [HttpURLConnection]（零新增依赖）：
 * - 清单是几十字节的 JSON，一次 GET 就够；
 * - APK 走流式下载 + 进度回调，落盘到 `cacheDir/update/`。
 */
internal object UpdateChecker {

    /** 本机已安装的 versionCode；读取失败返回 -1 */
    fun currentVersionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }.getOrDefault(-1)

    /** 本机已安装的 versionName；读取失败返回 "—" */
    fun currentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "—"

    /** 拉取并解析更新清单；网络/格式错误抛异常，由调用方转文案 */
    suspend fun fetchManifest(url: String): UpdateManifest = withContext(Dispatchers.IO) {
        if (url.isBlank()) throw IOException("未配置更新清单地址")
        val connection = openConnection(url, accept = "application/json")
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("更新清单请求失败（HTTP $code）")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            UpdateManifest.parse(text)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 下载 APK 到 `cacheDir/update/myread-<versionCode>.apk`。
     * 已存在且校验通过的文件直接复用（重复点「更新」不重复下载）。
     */
    suspend fun downloadApk(
        context: Context,
        manifest: UpdateManifest,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val target = File(dir, "myread-${manifest.versionCode}.apk")
        if (target.isFile && target.length() > 0L && verifyApk(context, target, manifest) == null) {
            onProgress(target.length(), target.length())
            return@withContext target
        }

        val part = File(dir, "myread-${manifest.versionCode}.apk.part")
        if (part.exists()) part.delete()
        val connection = openConnection(manifest.apkUrl, accept = "*/*")
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("安装包下载失败（HTTP $code）")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: manifest.sizeBytes
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var lastReportAt = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportAt >= 100L) {
                            lastReportAt = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(target.length(), if (total > 0) total else target.length())
        } finally {
            connection.disconnect()
            if (part.exists()) part.delete()
        }

        verifyApk(context, target, manifest)?.let { reason ->
            target.delete()
            throw IOException(reason)
        }
        target
    }

    /**
     * 校验下载下来的 APK 是否就是「本 App 的、版本对得上的」那个包。
     * 返回 null 表示通过，否则是可展示的失败原因。
     */
    fun verifyApk(context: Context, apk: File, manifest: UpdateManifest): String? {
        if (!apk.isFile || apk.length() <= 0L) return "安装包下载不完整"
        if (manifest.sha256.isNotBlank()) {
            val actual = runCatching { sha256(apk) }.getOrNull() ?: return "安装包无法读取"
            if (!actual.equals(manifest.sha256.trim(), ignoreCase = true)) {
                return "安装包校验失败（sha256 不匹配）"
            }
        }
        val archive = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        }.getOrNull() ?: return "安装包已损坏或不是 APK"
        if (archive.packageName != context.packageName) {
            return "安装包包名不匹配（${archive.packageName}）"
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode
        }
        if (archiveCode != manifest.versionCode) {
            return "安装包版本号不匹配（清单 ${manifest.versionCode} / 实际 $archiveCode）"
        }
        return null
    }

    private fun openConnection(url: String, accept: String): HttpURLConnection {
        val parsed = try {
            URL(url)
        } catch (e: Exception) {
            throw IOException("下载地址不合法：$url")
        }
        return (parsed.openConnection() as? HttpURLConnection)
            ?.apply {
                connectTimeout = UpdateConfig.CONNECT_TIMEOUT_MS
                readTimeout = UpdateConfig.READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Accept", accept)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "MyRead-Updater")
            }
            ?: throw IOException("仅支持 http/https 下载地址")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
