package com.huqp.read.update

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** 更新流程对外暴露的 UI 状态 */
sealed interface UpdateState {
    data object Idle : UpdateState

    /** 正在请求清单；[userInitiated] = 用户在设置页手动点的（需要给反馈），false = 启动静默检查 */
    data class Checking(val userInitiated: Boolean) : UpdateState

    /** 已是最新（只在手动检查时展示） */
    data class Latest(val versionName: String) : UpdateState

    data class Available(val manifest: UpdateManifest) : UpdateState

    data class Downloading(
        val manifest: UpdateManifest,
        val downloaded: Long,
        val total: Long,
    ) : UpdateState

    /** 包已下好、校验通过，但还没拿到「安装未知应用」权限 */
    data class NeedInstallPermission(val manifest: UpdateManifest, val apk: File) : UpdateState

    /** [retry] 非空时对话框给「重试」按钮 */
    data class Failed(val message: String, val retry: RetryAction? = null) : UpdateState
}

enum class RetryAction { CHECK, DOWNLOAD, INSTALL }

/**
 * 应用内更新控制器：查清单 → 比 versionCode → 下载 → 校验 → 拉起系统安装器。
 *
 * 状态放在 [StateFlow] 里（下载进度来自 IO 线程，StateFlow 天然线程安全）。
 */
class UpdateController(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val prefs = UpdatePrefs(context)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null

    /** 更新功能是否可用（清单地址在构建期注入，空 = 该包不带更新能力） */
    val enabled: Boolean get() = UpdateConfig.manifestUrl.isNotEmpty()

    val currentVersionName: String get() = UpdateChecker.currentVersionName(context)

    /** 冷启动静默检查：24 小时内只查一次；用户「稍后」过的版本不弹窗 */
    fun autoCheck() {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastCheckAt < UpdateConfig.AUTO_CHECK_INTERVAL_MS) return
        if (_state.value != UpdateState.Idle) return
        startCheck(userInitiated = false)
    }

    /** 设置页「检查更新」 */
    fun checkByUser() {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        startCheck(userInitiated = true)
    }

    private fun startCheck(userInitiated: Boolean) {
        if (!enabled) {
            _state.value = UpdateState.Failed("当前安装包未配置更新源（myread.updateManifestUrl 为空）")
            return
        }
        job?.cancel()
        _state.value = UpdateState.Checking(userInitiated)
        job = scope.launch {
            val result = runCatching { UpdateChecker.fetchManifest(UpdateConfig.manifestUrl) }
            prefs.lastCheckAt = System.currentTimeMillis()
            result.fold(
                onSuccess = { manifest ->
                    val current = UpdateChecker.currentVersionCode(context)
                    val newer = manifest.versionCode > current ||
                        (manifest.minSupportedVersionCode > 0 && current < manifest.minSupportedVersionCode)
                    when {
                        !newer -> {
                            _state.value = if (userInitiated) {
                                UpdateState.Latest(UpdateChecker.currentVersionName(context))
                            } else {
                                UpdateState.Idle
                            }
                        }
                        !userInitiated && manifest.versionCode <= prefs.skippedVersionCode -> {
                            _state.value = UpdateState.Idle
                        }
                        else -> _state.value = UpdateState.Available(manifest)
                    }
                },
                onFailure = { error ->
                    _state.value = if (userInitiated) {
                        UpdateState.Failed(error.localizedMessage ?: "检查更新失败", RetryAction.CHECK)
                    } else {
                        // 静默检查失败不打扰用户
                        UpdateState.Idle
                    }
                },
            )
        }
    }

    /** 用户点「立即更新」：开始下载 */
    fun download() {
        val manifest = (_state.value as? UpdateState.Available)?.manifest ?: return
        job?.cancel()
        _state.value = UpdateState.Downloading(manifest, 0L, manifest.sizeBytes)
        job = scope.launch {
            val result = runCatching {
                UpdateChecker.downloadApk(context, manifest) { downloaded, total ->
                    _state.value = UpdateState.Downloading(manifest, downloaded, total)
                }
            }
            result.fold(
                onSuccess = { apk -> installOrAskPermission(manifest, apk) },
                onFailure = { error ->
                    _state.value = UpdateState.Failed(
                        error.localizedMessage ?: "安装包下载失败",
                        RetryAction.DOWNLOAD,
                    )
                },
            )
        }
    }

    /** 已授权就直接拉安装器，没授权先要权限 */
    private fun installOrAskPermission(manifest: UpdateManifest, apk: File) {
        if (!ApkInstaller.canInstall(context)) {
            _state.value = UpdateState.NeedInstallPermission(manifest, apk)
            return
        }
        ApkInstaller.install(context, apk).fold(
            onSuccess = { _state.value = UpdateState.Idle },
            onFailure = { error ->
                _state.value = UpdateState.Failed(
                    "无法启动安装器：${error.localizedMessage}",
                    RetryAction.INSTALL,
                )
            },
        )
    }

    /** 权限页回来后点「继续安装」 */
    fun retryInstall() {
        val pending = _state.value as? UpdateState.NeedInstallPermission ?: return
        installOrAskPermission(pending.manifest, pending.apk)
    }

    /** 跳系统「安装未知应用」授权页 */
    fun openInstallPermission() {
        ApkInstaller.openInstallPermissionSettings(context)
    }

    fun retry() {
        when ((_state.value as? UpdateState.Failed)?.retry) {
            RetryAction.CHECK -> checkByUser()
            RetryAction.DOWNLOAD -> {
                _state.value = UpdateState.Idle
                download()
            }
            RetryAction.INSTALL -> retryInstall()
            null -> _state.value = UpdateState.Idle
        }
    }

    /** 关闭对话框：新版本记录「稍后」（避免每次启动都弹），进行中的请求一并取消 */
    fun dismiss() {
        when (val state = _state.value) {
            is UpdateState.Available -> prefs.skippedVersionCode = state.manifest.versionCode
            is UpdateState.Checking, is UpdateState.Downloading -> job?.cancel()
            else -> Unit
        }
        _state.value = UpdateState.Idle
    }
}
