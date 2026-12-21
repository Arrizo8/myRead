package com.huqp.read.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val MAX_MANIFEST_BYTES = 64L * 1024
private const val MAX_REDIRECTS = 5
private val redirectCodes = setOf(301, 302, 303, 307, 308)

private class UpdateSourceError(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 安装前也要复核缓存，避免仅凭文件名或上一次下载结果信任磁盘内容。 */
internal fun verifyPayload(file: File, release: UpdateRelease) {
    if (!file.isFile || file.length() != release.size) throw UpdateSourceError("安装包大小不符")
    file.inputStream().use { verifyStream(it, release) { _, _, _ -> } }
}

private inline fun verifyStream(
    input: InputStream,
    release: UpdateRelease,
    consume: (buffer: ByteArray, count: Int, total: Long) -> Unit,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > release.size) throw UpdateSourceError("安装包超过声明大小")
        digest.update(buffer, 0, n)
        consume(buffer, n, total)
    }
    if (total != release.size) throw UpdateSourceError("安装包下载不完整")
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (!actual.equals(release.sha256, ignoreCase = true)) {
        throw UpdateSourceError("安装包 SHA-256 校验失败")
    }
}

internal class UpdateClient(client: OkHttpClient = OkHttpClient()) {
    private val http = client.newBuilder()
        .followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun check(manifestUrls: List<String>): UpdateRelease = withContext(Dispatchers.IO) {
        trySources(manifestUrls, "检查更新") { _, url ->
            get(url) { body ->
                val source = body.source()
                if (body.contentLength() > MAX_MANIFEST_BYTES || source.request(MAX_MANIFEST_BYTES + 1)) {
                    throw UpdateSourceError("更新清单过大")
                }
                val text = source.readUtf8()
                try {
                    UpdateRelease.parse(text)
                } catch (e: Exception) {
                    throw UpdateSourceError("更新清单格式无效", e)
                }
            }
        }
    }

    suspend fun download(
        directory: File,
        release: UpdateRelease,
        onProgress: (bytes: Long, sourceIndex: Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("无法创建更新缓存目录")
        }
        val target = File(directory, "myread-${release.versionCode}-${release.sha256.lowercase()}.apk")
        if (target.isFile) {
            try {
                verifyPayload(target, release)
                ensureActive()
                onProgress(release.size, 0)
                return@withContext target
            } catch (_: IOException) {
                // 旧缓存损坏时重新下载，不复用内容。
            }
        }

        val part = try {
            File.createTempFile("download-", ".part", directory)
        } catch (e: IOException) {
            throw IOException("无法创建安装包临时文件，请检查存储空间", e)
        }
        try {
            trySources(listOf(release.apkUrl) + release.mirrors, "下载更新") { index, url ->
                onProgress(0L, index)
                get(url) { body ->
                    val length = body.contentLength()
                    if (length >= 0 && length != release.size) throw UpdateSourceError("安装包大小不符")
                    part.outputStream().use { output ->
                        verifyStream(body.byteStream(), release) { buffer, count, total ->
                            ensureActive()
                            output.write(buffer, 0, count)
                            onProgress(total, index)
                        }
                    }
                }
            }
            ensureActive()
            // 同目录独立临时文件，只有完整且摘要正确的 APK 才会出现在目标路径。
            try {
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                throw IOException("无法保存已验证的安装包，请检查存储空间", e)
            }
            target
        } finally {
            part.delete()
        }
    }

    private suspend fun <T> trySources(
        urls: List<String>,
        action: String,
        fetch: suspend (Int, HttpUrl) -> T,
    ): T {
        var error: IOException? = null
        for ((index, raw) in urls.withIndex()) {
            currentCoroutineContext().ensureActive()
            val url = try {
                updateUrl(raw)
            } catch (e: IllegalArgumentException) {
                error = UpdateSourceError("更新地址无效，请使用 HTTPS 直链", e)
                continue
            }
            try {
                return fetch(index, url)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                error = e
            }
        }
        val reason = when (error) {
            null -> "尚未配置更新地址"
            is UpdateSourceError -> error.message
            else -> "连接中断，请检查网络后重试"
        }
        throw IOException("${action}失败：$reason", error)
    }

    // 调用方已切到 IO 线程。取消处理覆盖整个响应读取期，及时中断阻塞中的网络请求。
    private suspend fun <T : Any> get(start: HttpUrl, read: (ResponseBody) -> T): T {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
            val call = http.newCall(request)
            val result = suspendCancellableCoroutine<T?> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                continuation.resumeWith(runCatching {
                    call.execute().use { response ->
                        when (response.code) {
                            200 -> read(response.body)
                            in redirectCodes -> {
                                val next = response.header("Location")?.let { url.resolve(it) }
                                if (next == null || !next.isHttps || next.username.isNotEmpty() ||
                                    next.password.isNotEmpty() || next.fragment != null
                                ) throw UpdateSourceError("更新地址重定向无效")
                                url = next
                                null
                            }
                            else -> throw UpdateSourceError("服务器返回 HTTP ${response.code}")
                        }
                    }
                })
            }
            if (result != null) return result
        }
        throw UpdateSourceError("更新地址重定向过多")
    }
}
