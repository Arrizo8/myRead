package com.huqp.read.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

internal data class VerifiedApk(val release: UpdateRelease, val file: File)
internal class InvalidUpdateApk(message: String, cause: Throwable? = null) : IOException(message, cause)

internal sealed interface UpdateStep {
    data object Idle : UpdateStep
    data class Checking(val silent: Boolean) : UpdateStep
    data object Current : UpdateStep
    data class CheckFailed(val message: String) : UpdateStep
    data class Offer(val release: UpdateRelease, val error: String? = null) : UpdateStep
    data class Download(val release: UpdateRelease, val bytes: Long, val source: Int) : UpdateStep
    data object Verifying : UpdateStep
    data class Ready(val apk: VerifiedApk, val error: String? = null) : UpdateStep
    data class Permission(val apk: VerifiedApk, val external: Boolean, val error: String? = null) : UpdateStep
    data class Installing(val hidden: Boolean = false) : UpdateStep
}

/** UI 操作在主线程串行处理。失败状态保留本次清单或安装包，重试无需重新检查版本。 */
internal class UpdateSession(
    private val scope: CoroutineScope,
    private val currentCode: Long,
    private val fetch: suspend () -> UpdateRelease,
    private val downloadFile: suspend (UpdateRelease, (Long, Int) -> Unit) -> File,
    private val verify: suspend (File, UpdateRelease) -> Unit,
    private val checked: () -> Unit = {},
) {
    private val mutable = MutableStateFlow<UpdateStep>(UpdateStep.Idle)
    val step = mutable.asStateFlow()
    private var job: Job? = null

    fun check(silent: Boolean = false, skippedVersion: Long = 0) {
        when (val current = step.value) {
            is UpdateStep.Installing -> {
                if (!silent) mutable.value = current.copy(hidden = false)
                return
            }
            is UpdateStep.Checking -> {
                // 用户手动点击时接管正在运行的后台检查。
                if (!silent) mutable.value = UpdateStep.Checking(false)
                return
            }
            UpdateStep.Idle, is UpdateStep.CheckFailed -> Unit
            else -> return
        }
        mutable.value = UpdateStep.Checking(silent)
        job = scope.launch {
            try {
                val release = fetch()
                ensureActive()
                checked()
                val quiet = (step.value as? UpdateStep.Checking)?.silent == true
                mutable.value = when {
                    release.versionCode <= currentCode -> if (quiet) UpdateStep.Idle else UpdateStep.Current
                    quiet && release.versionCode == skippedVersion -> UpdateStep.Idle
                    else -> UpdateStep.Offer(release)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                mutable.value = if ((step.value as? UpdateStep.Checking)?.silent == true) {
                    UpdateStep.Idle
                } else UpdateStep.CheckFailed(e.message ?: "暂时无法检查更新，请稍后重试")
            }
        }
    }

    fun download() {
        val release = (step.value as? UpdateStep.Offer)?.release ?: return
        mutable.value = UpdateStep.Download(release, 0, 0)
        job = scope.launch {
            try {
                val file = downloadFile(release) { bytes, source ->
                    // 进度从 IO 线程回传，不允许已取消的请求重新打开弹窗。
                    mutable.update { old ->
                        if (coroutineContext[Job]?.isActive == true && old is UpdateStep.Download) {
                            UpdateStep.Download(release, bytes, source)
                        } else old
                    }
                }
                ensureActive()
                mutable.value = UpdateStep.Verifying
                verify(file, release)
                ensureActive()
                mutable.value = UpdateStep.Ready(VerifiedApk(release, file))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                mutable.value = UpdateStep.Offer(release, e.message ?: "下载或校验失败，请重试")
            }
        }
    }

    fun install(allowed: Boolean, external: Boolean, submit: suspend (VerifiedApk, Boolean) -> Unit) {
        val apk = when (val previous = step.value) {
            is UpdateStep.Ready -> previous.apk
            is UpdateStep.Permission -> previous.apk
            else -> return
        }
        if (!allowed) {
            mutable.value = UpdateStep.Permission(apk, external)
            return
        }
        mutable.value = UpdateStep.Installing()
        job = scope.launch {
            try {
                submit(apk, external)
                ensureActive()
                mutable.value = UpdateStep.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val message = e.message ?: "无法启动安装器"
                mutable.value = when {
                    e is InvalidUpdateApk -> UpdateStep.Offer(apk.release, message)
                    !apk.file.isFile -> UpdateStep.Offer(apk.release, "安装包已失效，请重新下载")
                    else -> UpdateStep.Ready(apk, message)
                }
            }
        }
    }

    fun settingsFailed(message: String) {
        val pending = step.value as? UpdateStep.Permission ?: return
        mutable.value = pending.copy(error = message)
    }

    fun dismiss() {
        val installing = step.value as? UpdateStep.Installing
        if (installing != null) {
            // 系统可能已经接收安装请求，收起提示不代表取消，也不应再提交一份。
            mutable.value = installing.copy(hidden = true)
            return
        }
        job?.cancel()
        mutable.value = UpdateStep.Idle
    }
}
