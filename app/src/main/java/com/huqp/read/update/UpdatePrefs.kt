package com.huqp.read.update

import android.content.Context

/**
 * 更新检查的本地状态（独立 SharedPreferences，不掺进阅读偏好的 DataStore）。
 */
internal class UpdatePrefs(context: Context) {

    private val sp = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    /** 上次完成检查的时间戳（自动检查节流用） */
    var lastCheckAt: Long
        get() = sp.getLong(KEY_LAST_CHECK_AT, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_CHECK_AT, value).apply()

    /** 用户点过「稍后」的版本：自动检查不再为这个版本弹窗（手动检查仍然弹） */
    var skippedVersionCode: Int
        get() = sp.getInt(KEY_SKIPPED_VERSION_CODE, 0)
        set(value) = sp.edit().putInt(KEY_SKIPPED_VERSION_CODE, value).apply()

    private companion object {
        const val KEY_LAST_CHECK_AT = "last_check_at"
        const val KEY_SKIPPED_VERSION_CODE = "skipped_version_code"
    }
}
