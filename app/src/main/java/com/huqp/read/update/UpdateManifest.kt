package com.huqp.read.update

import org.json.JSONObject

/**
 * 应用更新清单（远端 `update.json`）。
 *
 * 最小可用示例（放在任意能直链访问的地方：Gitee/GitHub 仓库文件、对象存储、自己的 VPS）：
 * ```json
 * {
 *   "versionCode": 2,
 *   "versionName": "1.1",
 *   "apkUrl": "https://example.com/myread/myread-1.1.apk",
 *   "changelog": "1. 修复卷页残影\n2. 书架支持按作者排序",
 *   "size": 36700160,
 *   "sha256": "可留空，填了就强制校验"
 * }
 * ```
 *
 * 字段名同时接受 camelCase 与 snake_case（见 [KEY_*] 常量），方便直接对接
 * GitHub Actions / 自建脚本生成的清单。
 */
data class UpdateManifest(
    /** 新包的 versionCode，必须大于本机已安装值才提示更新 */
    val versionCode: Int,
    val versionName: String,
    /** APK 直链（必须是能直接下到文件的 URL，不能是网页/网盘预览页） */
    val apkUrl: String,
    /** 更新说明，按行展示 */
    val changelog: String = "",
    /** true = 强制更新（对话框不提供「稍后」） */
    val force: Boolean = false,
    /** APK 字节数，仅用于展示与下载进度兜底；0 = 未知 */
    val sizeBytes: Long = 0L,
    /** APK 的 sha256（小写/大写都行）；空 = 不校验 */
    val sha256: String = "",
    /** 低于此 versionCode 的用户即使 versionCode 已是最新也被要求更新（灰名单场景，可忽略） */
    val minSupportedVersionCode: Int = 0,
) {
    companion object {
        private val KEY_VERSION_CODE = arrayOf("versionCode", "version_code", "versioncode")
        private val KEY_VERSION_NAME = arrayOf("versionName", "version_name")
        private val KEY_APK_URL = arrayOf("apkUrl", "apk_url", "url", "downloadUrl", "download_url")
        private val KEY_CHANGELOG =
            arrayOf("changelog", "changeLog", "notes", "releaseNotes", "release_notes", "description", "log")
        private val KEY_FORCE = arrayOf("force", "forceUpdate", "force_update", "mandatory")
        private val KEY_SIZE = arrayOf("size", "sizeBytes", "size_bytes", "length")
        private val KEY_SHA256 = arrayOf("sha256", "checksum", "hash")
        private val KEY_MIN_VERSION = arrayOf("minSupportedVersionCode", "min_version_code", "minVersionCode")

        /**
         * 解析清单文本。
         * @throws IllegalArgumentException 缺字段 / 不是合法 JSON —— 调用方应转成可读错误提示
         */
        fun parse(raw: String): UpdateManifest {
            val text = raw.trim().removePrefix("\uFEFF")
            require(text.isNotEmpty()) { "更新清单为空" }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw IllegalArgumentException("更新清单不是合法 JSON：${e.message}")
            }
            val code = json.longOf(*KEY_VERSION_CODE)
                ?: throw IllegalArgumentException("更新清单缺少 versionCode")
            val apkUrl = json.stringOf(*KEY_APK_URL)
                ?: throw IllegalArgumentException("更新清单缺少 apkUrl")
            return UpdateManifest(
                versionCode = code.toInt(),
                versionName = json.stringOf(*KEY_VERSION_NAME) ?: code.toString(),
                apkUrl = apkUrl,
                changelog = json.stringOf(*KEY_CHANGELOG).orEmpty(),
                force = json.boolOf(*KEY_FORCE) ?: false,
                sizeBytes = json.longOf(*KEY_SIZE) ?: 0L,
                sha256 = json.stringOf(*KEY_SHA256).orEmpty(),
                minSupportedVersionCode = (json.longOf(*KEY_MIN_VERSION) ?: 0L).toInt(),
            )
        }

        private fun JSONObject.stringOf(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
            if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
        }

        private fun JSONObject.longOf(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
            if (!has(key) || isNull(key)) return@firstNotNullOfOrNull null
            val direct = optLong(key, Long.MIN_VALUE)
            if (direct != Long.MIN_VALUE) direct
            else optString(key).trim().toLongOrNull()
        }

        private fun JSONObject.boolOf(vararg keys: String): Boolean? = keys.firstNotNullOfOrNull { key ->
            if (!has(key) || isNull(key)) null else optBoolean(key)
        }
    }
}
