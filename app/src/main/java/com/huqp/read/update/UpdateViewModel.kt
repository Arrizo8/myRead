package com.huqp.read.update

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.huqp.read.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference

private const val DAY_MS = 24 * 60 * 60 * 1000L

internal fun shouldCheckForUpdates(now: Long, lastCheck: Long): Boolean =
    lastCheck <= 0 || now < lastCheck || now - lastCheck >= DAY_MS

internal class UpdateViewModel(app: Application) : AndroidViewModel(app) {
    private val feeds = (listOf(BuildConfig.UPDATE_MANIFEST_URL) +
        BuildConfig.UPDATE_MANIFEST_MIRRORS.split(',')).filter(String::isNotBlank).distinct()
    val configured = feeds.isNotEmpty()
    private val prefs = app.getSharedPreferences("release_updates", Context.MODE_PRIVATE)
    private val auto = MutableStateFlow(configured && prefs.getBoolean("auto", true))
    val autoCheck = auto.asStateFlow()
    private val directory = File(app.cacheDir, "updates")
    private val installer = ApkInstaller(app)
    private val client by lazy { UpdateClient() }

    val session = UpdateSession(
        scope = viewModelScope,
        currentCode = BuildConfig.VERSION_CODE.toLong(),
        fetch = {
            check(configured) { "此安装包未配置更新源，请向发布者获取新版安装包。" }
            client.check(feeds)
        },
        downloadFile = { release, progress -> client.download(directory, release, progress) },
        verify = { file, release ->
            withContext(Dispatchers.IO) {
                try {
                    installer.verify(file, release)
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
            }
        },
        checked = { prefs.edit().putLong("checked", System.currentTimeMillis()).apply() },
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val stale = System.currentTimeMillis() - 7 * DAY_MS
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < stale &&
                    (file.extension == "part" || file.extension == "apk")
                ) file.delete()
            }
        }
        if (auto.value && shouldCheckForUpdates(System.currentTimeMillis(), prefs.getLong("checked", 0))) {
            session.check(silent = true, skippedVersion = prefs.getLong("skipped", 0))
        }
    }

    fun setAutoCheck(enabled: Boolean) {
        if (!configured) return
        auto.value = enabled
        prefs.edit().putBoolean("auto", enabled).apply()
        if (!enabled && session.step.value == UpdateStep.Checking(true)) session.dismiss()
    }

    fun skipVersion() {
        val release = (session.step.value as? UpdateStep.Offer)?.release ?: return
        prefs.edit().putLong("skipped", release.versionCode).apply()
        session.dismiss()
    }

    fun openSettings(activity: Activity) {
        try {
            installer.openSettings(activity)
        } catch (e: Exception) {
            session.settingsFailed(e.message ?: "无法打开安装权限设置")
        }
    }

    fun install(activity: Activity, external: Boolean) {
        val allowed = installer.canInstall()
        val continuing = session.step.value is UpdateStep.Permission
        val host = WeakReference(activity)
        session.install(allowed, external) { apk, system ->
            installer.install(host, apk.file, apk.release, system)
        }
        if (!allowed && continuing) session.settingsFailed("尚未授权，请先在系统设置中开启「允许来自此来源的应用」。")
    }
}
