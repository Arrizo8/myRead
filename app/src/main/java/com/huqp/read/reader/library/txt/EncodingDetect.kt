package com.huqp.read.reader.library.txt

import com.huqp.read.reader.library.icu4j.CharsetDetector

/**
 * 编码检测（照搬 legado `utils/EncodingDetect.kt` + `CharsetDetectorPlatform.jvmAndAndroid.kt`）。
 *
 * legado 的 `CharsetDetector` 是 icu4j 的源码级拷贝（本项目同样按源码引入，见
 * `library/icu4j/`），Detect 行为与 legado 一致；检测不出来时按 legado 的约定回退 UTF-8。
 */
object EncodingDetect {

    fun getEncode(bytes: ByteArray): String {
        val match = detectCharsetName(bytes)
        return match ?: "UTF-8"
    }

    private fun detectCharsetName(bytes: ByteArray): String? = runCatching {
        CharsetDetector().setText(bytes).detect()?.name
    }.getOrNull()
}
