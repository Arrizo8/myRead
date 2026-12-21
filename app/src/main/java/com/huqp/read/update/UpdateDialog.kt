package com.huqp.read.update

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.huqp.read.BuildConfig
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import java.util.Locale

@Composable
internal fun UpdateDialogHost(model: UpdateViewModel) {
    val activity = LocalActivity.current ?: return
    val session = model.session
    val step by session.step.collectAsState()
    val colors = AppTheme.colors
    val state = step
    val title = when (state) {
        UpdateStep.Idle -> return
        is UpdateStep.Checking -> if (state.silent) return else "正在检查更新"
        UpdateStep.Current -> "已是最新版本"
        is UpdateStep.CheckFailed -> if (model.configured) "检查更新失败" else "未配置更新源"
        is UpdateStep.Offer -> if (state.error == null) "发现新版本" else "未能获取安装包"
        is UpdateStep.Download -> "正在下载更新"
        UpdateStep.Verifying -> "正在校验安装包"
        is UpdateStep.Ready -> if (state.error == null) "更新已就绪" else "安装未完成"
        is UpdateStep.Permission -> "允许安装应用"
        is UpdateStep.Installing -> if (state.hidden) return else "正在安装更新"
    }
    val isError = state is UpdateStep.CheckFailed || state is UpdateStep.Ready && state.error != null ||
        state is UpdateStep.Offer && state.error != null
    val symbol = when {
        isError -> Icons.Outlined.ErrorOutline
        state is UpdateStep.Current || state is UpdateStep.Ready -> Icons.Outlined.CheckCircle
        state is UpdateStep.Download -> Icons.Outlined.CloudDownload
        else -> Icons.Outlined.SystemUpdate
    }
    Dialog(onDismissRequest = session::dismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = colors.cardBackground) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(38.dp).background(
                            if (isError) colors.statusError.copy(alpha = 0.09f) else colors.accentSoft,
                            RoundedCornerShape(12.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(symbol, null, tint = if (isError) colors.statusError else colors.accent)
                    }
                    Text(title, Modifier.weight(1f), style = AppType.moduleTitle, color = colors.primaryText)
                    if (state !is UpdateStep.Installing) {
                        IconButton(onClick = session::dismiss, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Close, "关闭", tint = colors.secondaryText)
                        }
                    }
                }
                when (state) {
                    UpdateStep.Idle -> Unit
                    is UpdateStep.Checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Secondary("取消", session::dismiss)
                    }
                    UpdateStep.Current -> {
                        Body("黄金屋  v${BuildConfig.VERSION_NAME}")
                        Primary("知道了", session::dismiss)
                    }
                    is UpdateStep.CheckFailed -> {
                        Body(state.message)
                        if (model.configured) Primary("重新检查") { session.check() }
                        else Primary("知道了", session::dismiss)
                    }
                    is UpdateStep.Offer -> {
                        val release = state.release
                        Body("v${BuildConfig.VERSION_NAME}  →  v${release.versionName}   ·   ${sizeText(release.size)}")
                        if (state.error != null) {
                            Body(state.error)
                        } else if (release.changelog.isNotBlank()) {
                            Text(
                                release.changelog.trim(),
                                Modifier.fillMaxWidth().heightIn(max = 200.dp)
                                    .background(colors.secondaryBackground, RoundedCornerShape(14.dp))
                                    .verticalScroll(rememberScrollState()).padding(14.dp),
                                style = AppType.body.copy(lineHeight = 23.sp), color = colors.primaryText,
                            )
                        }
                        Primary(if (state.error == null) "下载更新" else "重新下载", session::download)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = model::skipVersion) { Text("跳过此版本", color = colors.secondaryText) }
                            TextButton(onClick = session::dismiss) { Text("稍后提醒") }
                        }
                    }
                    is UpdateStep.Download -> {
                        val ratio = (state.bytes.toFloat() / state.release.size).coerceIn(0f, 1f)
                        val source = if (state.source == 0) "主下载源" else "备用镜像 ${state.source}"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Body(source)
                            Text("${(ratio * 100).toInt()}%", style = AppType.bodyEmphasis, color = colors.accent)
                        }
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                            trackColor = colors.accentSoft,
                        )
                        Body("${sizeText(state.bytes)} / ${sizeText(state.release.size)}")
                        Secondary("取消下载", session::dismiss)
                    }
                    UpdateStep.Verifying -> {
                        Body("正在核对文件、应用签名和版本号…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is UpdateStep.Ready -> {
                        Body(state.error ?: "黄金屋 v${state.apk.release.versionName} 已通过校验。安装时应用会关闭，阅读数据将保留。")
                        Primary(if (state.error == null) "立即安装" else "重试安装") { model.install(activity, false) }
                        Secondary("用系统安装器打开") { model.install(activity, true) }
                    }
                    is UpdateStep.Permission -> {
                        Body(state.error ?: "请在系统设置中允许黄金屋安装未知应用，返回后点「继续安装」。")
                        Primary("去设置") { model.openSettings(activity) }
                        Secondary("继续安装") { model.install(activity, state.external) }
                    }
                    is UpdateStep.Installing -> {
                        Body("请在系统弹窗中确认安装。收起此窗口不会中断安装。")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Secondary("收起", session::dismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun Body(message: String) {
    Text(message, style = AppType.body.copy(lineHeight = 22.sp), color = AppTheme.colors.secondaryText)
}

@Composable
private fun Primary(label: String, click: () -> Unit) {
    Button(onClick = click, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
        Text(label, style = AppType.bodyEmphasis)
    }
}

@Composable
private fun Secondary(label: String, click: () -> Unit) {
    TextButton(onClick = click, modifier = Modifier.fillMaxWidth()) { Text(label, style = AppType.body) }
}

private fun sizeText(bytes: Long) = String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
