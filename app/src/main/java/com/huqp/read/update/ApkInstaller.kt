package com.huqp.read.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

private const val INSTALL_TIMEOUT_MS = 5 * 60_000L
private val installLock = Mutex()
private val callbacks = ConcurrentHashMap<Int, Channel<Intent>>()
private fun callbackAction(context: Context, id: Int) = "${context.packageName}.update.STATUS.$id"

/** 仅由本应用创建的显式 PendingIntent 投递，确认界面由前台 Activity 打开。 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0 || intent.action != callbackAction(context, id)) return
        if (callbacks[id]?.trySend(intent)?.isSuccess == true) return
        // 进程在提交后被回收，不能在后台替用户启动确认页或自动重提。
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 0) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        }
    }
}

internal class ApkInstaller(context: Context) {
    private val app = context.applicationContext

    fun verify(file: File, release: UpdateRelease) {
        verifyPayload(file, release)
        val (installed, archive) = app.packageManager.readUpdateIdentities(app.packageName, file.absolutePath)
        verifyUpdateIdentity(installed, archive, release.versionCode)
    }

    fun canInstall(): Boolean = runCatching { app.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun openSettings(activity: Activity) {
        val uri = Uri.fromParts("package", app.packageName, null)
        for (intent in listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        )) {
            if (runCatching { activity.startActivity(intent) }.isSuccess) return
        }
        error("无法打开安装权限设置，请在系统设置中允许本应用安装未知应用")
    }

    suspend fun install(
        host: WeakReference<Activity>,
        file: File,
        release: UpdateRelease,
        useSystemInstaller: Boolean,
    ): Unit = withContext(Dispatchers.IO) {
        check(installLock.tryLock()) { "已有安装请求正在处理" }
        try {
            try {
                verify(file, release)
            } catch (error: Exception) {
                file.delete()
                throw InvalidUpdateApk(error.message ?: "安装包已失效，请重新下载", error)
            }
            ensureActive()
            check(canInstall()) { "请先允许本应用安装未知应用" }
            if (useSystemInstaller) {
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.update.files", file)
                host.launchInstaller(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            } else {
                installSession(host, file, release.size)
            }
        } finally {
            installLock.unlock()
        }
    }

    private suspend fun installSession(host: WeakReference<Activity>, file: File, size: Long) {
        val manager = app.packageManager.packageInstaller
        // 上次进程若在写入时被回收，清理本应用创建、尚未提交的自更新会话。
        manager.mySessions.filter { it.appPackageName == app.packageName && !it.isSealed }
            .forEach { manager.abandonSession(it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(size)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val events = Channel<Intent>(Channel.BUFFERED)
        val id = manager.createSession(params)
        var callback: PendingIntent? = null
        var completed = false
        try {
            callbacks[id] = events
            val statusIntent = Intent(app, UpdateInstallReceiver::class.java).setAction(callbackAction(app, id))
            // Android 12+ 显式声明可变，供系统附加状态及确认 Intent。一个会话可收到多次通知。
            val flags = PendingIntent.FLAG_CANCEL_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(app, id, statusIntent, flags)
            callback = pending
            manager.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, size).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        session.fsync(output)
                    }
                }
                currentCoroutineContext().ensureActive()
                session.commit(pending.intentSender)
            }
            withTimeoutOrNull(INSTALL_TIMEOUT_MS) {
                while (true) {
                    val event = events.receive()
                    when (val status = event.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            val confirmation = IntentCompat.getParcelableExtra(event, Intent.EXTRA_INTENT, Intent::class.java)
                                ?: error("系统未返回安装确认界面，请尝试备用安装方式")
                            host.launchInstaller(confirmation)
                        }
                        PackageInstaller.STATUS_SUCCESS -> {
                            completed = true
                            break
                        }
                        PackageInstaller.STATUS_FAILURE_INVALID -> {
                            file.delete()
                            throw InvalidUpdateApk(installFailureMessage(status, null))
                        }
                        else -> throw IOException(installFailureMessage(status, event.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
                    }
                }
            } ?: error("等待系统安装结果超时，请先核对当前版本再决定是否重试")
        } finally {
            callbacks.remove(id)
            events.close()
            if (!completed) runCatching { manager.abandonSession(id) }
            callback?.cancel()
        }
    }
}

private suspend fun WeakReference<Activity>.launchInstaller(intent: Intent) = withContext(Dispatchers.Main.immediate) {
    val activity = get()
    check(activity != null && !activity.isFinishing && !activity.isDestroyed &&
        (activity !is LifecycleOwner || activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    ) { "当前页面已关闭或退到后台，请回到应用重试安装" }
    try {
        activity.startActivity(intent)
    } catch (e: RuntimeException) {
        throw IOException("系统无法打开安装确认界面", e)
    }
}

internal fun installFailureMessage(status: Int, detail: String?): String = when (status) {
    PackageInstaller.STATUS_FAILURE_ABORTED -> "安装已取消，安装包已保留"
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "系统阻止了安装，请检查安装权限和设备限制"
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "与已安装应用冲突，请检查签名和版本"
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "安装包与当前设备或系统版本不兼容"
    PackageInstaller.STATUS_FAILURE_INVALID -> "系统判定安装包无效，请重新下载"
    PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足，请清理空间后重试"
    PackageInstaller.STATUS_FAILURE_TIMEOUT -> "系统安装超时，请先核对当前版本"
    else -> "系统安装失败" + detail?.takeIf { it.isNotBlank() }?.take(160)?.let { "（$it）" }.orEmpty()
}
