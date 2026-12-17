package com.huqp.read.update

import com.huqp.read.BuildConfig

/**
 * 应用内更新的编译期配置。
 *
 * 清单地址来自 `gradle.properties` 的 `myread.updateManifestUrl`（构建期注入 BuildConfig），
 * 改地址不用动代码：改 gradle.properties → 重新打包即可。
 */
object UpdateConfig {

    /** 更新清单 URL；为空表示该构建不带更新能力（检查更新入口会提示未配置） */
    val manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL.trim()

    /** 自动检查更新的最小间隔：一天最多打扰一次 */
    const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60 * 60 * 1000

    /** 清单/安装包请求超时 */
    const val CONNECT_TIMEOUT_MS: Int = 10_000
    const val READ_TIMEOUT_MS: Int = 20_000
}
