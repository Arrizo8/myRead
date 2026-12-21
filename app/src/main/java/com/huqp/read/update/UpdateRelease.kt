package com.huqp.read.update

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.StringReader

private const val MAX_APK_BYTES = 256L * 1024 * 1024
private const val MAX_MIRRORS = 8
private val SHA256 = Regex("[a-fA-F0-9]{64}")

internal fun updateUrl(value: String): HttpUrl {
    val url = value.toHttpUrlOrNull()
    require(url != null && url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        url.fragment == null && value.none { it.isWhitespace() || it.isISOControl() }
    ) { "更新地址必须是有效的 HTTPS 直链" }
    return url
}

internal data class UpdateRelease(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String,
    val changelog: String = "",
    val mirrors: List<String> = emptyList(),
) {
    init {
        require(versionCode > 0 && versionName.isNotBlank()) { "更新版本信息无效" }
        require(size in 1..MAX_APK_BYTES) { "安装包大小无效或超过 256 MiB" }
        require(SHA256.matches(sha256)) { "安装包 SHA-256 格式无效" }
        require(mirrors.size <= MAX_MIRRORS) { "备用下载地址过多" }
        updateUrl(apkUrl)
        mirrors.forEach { updateUrl(it) }
    }

    companion object {
        // 显式读取字段，不依赖反射或 R8 保留 Kotlin 属性名。
        fun parse(json: String): UpdateRelease = JsonReader(StringReader(json)).use { reader ->
            reader.strictness = Strictness.STRICT
            val keys = mutableSetOf<String>()
            var code = 0L
            var name = ""
            var url = ""
            var size = 0L
            var hash = ""
            var changelog = ""
            val mirrors = mutableListOf<String>()
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                require(keys.add(key)) { "更新清单包含重复字段" }
                when (key) {
                    "versionCode" -> code = reader.integer()
                    "versionName" -> name = reader.text()
                    "apkUrl" -> url = reader.text()
                    "size" -> size = reader.integer()
                    "sha256" -> hash = reader.text()
                    "changelog" -> changelog = reader.text()
                    "mirrors" -> {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            require(mirrors.size < MAX_MIRRORS) { "备用下载地址过多" }
                            mirrors += reader.text()
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            require(reader.peek() == JsonToken.END_DOCUMENT) { "更新清单有多余内容" }
            UpdateRelease(code, name, url, size, hash, changelog, mirrors)
        }

        private fun JsonReader.integer(): Long {
            require(peek() == JsonToken.NUMBER) { "更新清单缺少有效整数" }
            return requireNotNull(nextString().toLongOrNull()) { "更新清单整数无效" }
        }

        private fun JsonReader.text(): String {
            require(peek() == JsonToken.STRING) { "更新清单字段应为文本" }
            return nextString()
        }
    }
}
