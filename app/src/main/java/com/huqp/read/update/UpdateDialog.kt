package com.huqp.read.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import java.util.Locale

/** 建一个跟随组合生命周期（rememberCoroutineScope）的更新控制器 */
@Composable
fun rememberUpdateController(): UpdateController {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context, scope) { UpdateController(context, scope) }
}

/**
 * 更新对话框宿主：挂在根组合里，按 [UpdateController.state] 显示对应内容。
 * 空闲状态不渲染任何东西。
 */
@Composable
fun UpdateDialogHost(controller: UpdateController) {
    val state by controller.state.collectAsState()
    val colors = AppTheme.colors

    when (val s = state) {
        UpdateState.Idle -> Unit

        is UpdateState.Checking -> if (s.userInitiated) {
            AlertDialog(
                onDismissRequest = { controller.dismiss() },
                title = { Text("检查更新") },
                text = { DialogBody("正在检查新版本…") },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { controller.dismiss() }) { Text("取消") }
                },
            )
        }

        is UpdateState.Latest -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("已是最新版本") },
            text = { DialogBody("当前版本 ${s.versionName} 已是最新。") },
            confirmButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("好") }
            },
        )

        is UpdateState.Available -> {
            val manifest = s.manifest
            AlertDialog(
                onDismissRequest = { if (!manifest.force) controller.dismiss() },
                title = { Text("发现新版本 ${manifest.versionName}") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        DialogBody("当前版本 ${controller.currentVersionName} → ${manifest.versionName}")
                        if (manifest.changelog.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = manifest.changelog.trim(),
                                style = AppType.caption,
                                color = colors.secondaryText,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = buildString {
                                if (manifest.sizeBytes > 0) append("安装包 ${formatSize(manifest.sizeBytes)} · ")
                                append("下载后由系统安装器完成升级，书架与阅读进度不受影响")
                            },
                            style = AppType.caption,
                            color = colors.secondaryText,
                        )
                        if (manifest.force) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "该版本为必须更新版本",
                                style = AppType.caption,
                                color = colors.statusError,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { controller.download() }) { Text("立即更新") }
                },
                dismissButton = if (manifest.force) {
                    null
                } else {
                    { TextButton(onClick = { controller.dismiss() }) { Text("稍后") } }
                },
            )
        }

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("正在下载更新") },
            text = {
                Column {
                    val total = s.total
                    if (total > 0) {
                        val fraction = (s.downloaded.toFloat() / total).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        DialogBody(
                            "已下载 ${formatSize(s.downloaded)} / ${formatSize(total)}" +
                                "（${(fraction * 100).toInt()}%）",
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                        DialogBody("已下载 ${formatSize(s.downloaded)}")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("取消") }
            },
        )

        is UpdateState.NeedInstallPermission -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("需要安装权限") },
            text = {
                DialogBody(
                    "新版本已下载完成。Android 要求先允许本应用「安装未知应用」，" +
                        "打开开关后回到这里点「继续安装」即可。",
                )
            },
            confirmButton = {
                TextButton(onClick = { controller.retryInstall() }) { Text("继续安装") }
            },
            dismissButton = {
                TextButton(onClick = { controller.openInstallPermission() }) { Text("去设置") }
            },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("更新失败") },
            text = { DialogBody(s.message) },
            confirmButton = {
                val label = if (s.retry != null) "重试" else "好"
                TextButton(onClick = { controller.retry() }) { Text(label) }
            },
            dismissButton = if (s.retry != null) {
                { TextButton(onClick = { controller.dismiss() }) { Text("关闭") } }
            } else {
                null
            },
        )
    }
}

@Composable
private fun DialogBody(text: String) {
    Text(text = text, style = AppType.body, color = AppTheme.colors.primaryText)
}

/** 字节数转可读文本（B / KB / MB / GB，1 位小数） */
private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.ROOT, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb)
    return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0)
}
