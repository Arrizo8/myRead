package splitties.systemservices

import android.app.DownloadManager
import android.hardware.display.DisplayManager
import android.app.UiModeManager
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import splitties.init.appCtx

/**
 * splitties-systemservices 兼容 shim（仅覆盖 engine 拷贝代码用到的服务）。
 */
val displayManager: DisplayManager
    get() = appCtx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

val windowManager: WindowManager
    get() = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

val powerManager: PowerManager
    get() = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager

val downloadManager: DownloadManager
    get() = appCtx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

val inputMethodManager: InputMethodManager
    get() = appCtx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

val clipboardManager: ClipboardManager
    get() = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

val connectivityManager: ConnectivityManager
    get() = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

val uiModeManager: UiModeManager
    get() = appCtx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
