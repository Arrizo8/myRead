package com.script.rhino

import android.os.Build

/**
 * android 平台差异点（原 KMP expect/actual 合并为普通声明）:
 * - android.content.Context 的类引用与实例判断(脚本屏蔽列表使用)
 * - Build.VERSION.SDK_INT >= O 判断(保留原语义不做常量折叠)
 */
internal val androidContextClass: Class<*> = android.content.Context::class.java

internal fun isAndroidContext(obj: Any): Boolean = obj is android.content.Context

internal fun isSdkAtLeastO(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
