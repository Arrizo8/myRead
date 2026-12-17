package io.legado.app.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.StringRes

/**
 * engine 版 Toast 工具（classic 完整版含自定义 toast view，此处仅保留拷贝代码用到的
 * toastOnUi/longToastOnUi，系统 Toast 直接展示）。
 */
private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

private fun Context.showToast(message: String?, long: Boolean) {
    if (message.isNullOrBlank()) return
    Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

fun Context.toastOnUi(message: String?) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        showToast(message, false)
    } else {
        mainHandler.post { showToast(message, false) }
    }
}

fun Context.longToastOnUi(message: String?) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        showToast(message, true)
    } else {
        mainHandler.post { showToast(message, true) }
    }
}

fun Context.toastOnUi(@StringRes resId: Int) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    } else {
        mainHandler.post { Toast.makeText(this, resId, Toast.LENGTH_SHORT).show() }
    }
}

fun Context.longToastOnUi(@StringRes resId: Int) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        Toast.makeText(this, resId, Toast.LENGTH_LONG).show()
    } else {
        mainHandler.post { Toast.makeText(this, resId, Toast.LENGTH_LONG).show() }
    }
}
