package com.huqp.read.localimport

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.SubPageTopBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.library.BookLibrary
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地导入页（借鉴 legado 的 ImportBookScreen，权限方案改用 SAF 目录树）：
 * - 首次进入只需选择一个文件夹（系统弹「允许访问此文件夹的内容」），
 *   不申请「管理所有文件」等任何存储权限，manifest 零权限
 * - 授权持久化（takePersistableUriPermission），之后进入直接浏览该文件夹
 * - legado 式界面：面包屑 + 文件夹/TXT 列表（复选框、大小、日期、已在书架标记）
 *   + 顶栏排序（名称/大小/时间）与更换文件夹 + 底部「全选 / 加入书架(N)」
 */
@Composable
fun LocalImportScreen(
    onBack: () -> Unit,
    onImported: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val library = remember { BookLibrary.get(appContext) }
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors

    var treeUri by remember { mutableStateOf(loadTreeUri(appContext)) }
    var rootName by remember { mutableStateOf("已选文件夹") }
    // 根目录之下的导航栈：(documentId, 文件夹名)
    var navStack by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var entries by remember { mutableStateOf<List<SafEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<Map<String, SafEntry>>(emptyMap()) }
    var sortMode by remember { mutableStateOf(0) } // 0 名称 / 1 大小 / 2 时间
    var loading by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var unreadable by remember { mutableStateOf(false) }
    var shelfNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    // 选文件夹（一次授权，持久保留）。返回 null = 用户取消，保持原样
    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            saveTreeUri(appContext, uri)
            treeUri = uri
            navStack = emptyList()
            selected = emptyMap()
        }
    }

    // 已在书架的文件名集合（打「已在书架」标记用）
    LaunchedEffect(Unit) { shelfNames = library.importedNames() }

    // 拿所选文件夹的名字（面包屑根节点用）
    LaunchedEffect(treeUri) {
        val tree = treeUri ?: return@LaunchedEffect
        rootName = queryRootName(appContext, tree)
    }

    // 目录 + 排序变化 → 重新列目录（IO 线程，单次查询拿全部字段）
    LaunchedEffect(treeUri, navStack, sortMode) {
        val tree = treeUri ?: return@LaunchedEffect
        loading = true
        val dirId = navStack.lastOrNull()?.first
        val result = withContext(Dispatchers.IO) {
            val list = listDir(appContext, tree, dirId)
            if (list == null) {
                true to emptyList()
            } else {
                val dirs = list.filter { it.isDir }.sortedBy { it.name.lowercase() }
                val txts = when (sortMode) {
                    1 -> list.filter { !it.isDir }.sortedByDescending { it.size }
                    2 -> list.filter { !it.isDir }.sortedByDescending { it.lastModified }
                    else -> list.filter { !it.isDir }.sortedBy { it.name.lowercase() }
                }
                false to (dirs + txts)
            }
        }
        unreadable = result.first
        entries = result.second
        loading = false
    }

    // 子文件夹里按系统返回 = 先回上级，回到所选文件夹根部才退出本页
    BackHandler(enabled = navStack.isNotEmpty()) { navStack = navStack.dropLast(1) }

    val selectable = entries.filter { !it.isDir && it.name !in shelfNames }
    val allSelected = selectable.isNotEmpty() && selectable.all { it.documentId in selected }

    fun importSelected() {
        if (importing || selected.isEmpty()) return
        scope.launch {
            importing = true
            var ok = 0
            var fail = 0
            selected.values.forEach { entry ->
                runCatching { library.import(entry.uri, entry.name) }
                    .onSuccess { ok++ }
                    .onFailure { fail++ }
            }
            importing = false
            selected = emptyMap()
            shelfNames = library.importedNames()
            val message = buildString {
                if (ok > 0) append("已加入书架 $ok 本")
                if (fail > 0) {
                    if (isNotEmpty()) append("，")
                    append("$fail 本导入失败")
                }
            }
            if (message.isNotEmpty()) {
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            }
            if (ok > 0) onImported()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // 顶栏：统一子页顶栏
        SubPageTopBar(
            title = "本地导入",
            onBack = onBack,
            actions = {
                if (treeUri != null) {
                    IconButton(onClick = { treePicker.launch(null) }) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = "更换文件夹",
                            tint = colors.primaryText,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { sortMenuOpen = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                            contentDescription = "排序",
                            tint = colors.primaryText,
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                    ) {
                        SortMenuItem("按名称", sortMode == 0) { sortMode = 0; sortMenuOpen = false }
                        SortMenuItem("按大小", sortMode == 1) { sortMode = 1; sortMenuOpen = false }
                        SortMenuItem("按时间", sortMode == 2) { sortMode = 2; sortMenuOpen = false }
                    }
                }
            },
        )

        if (treeUri != null) {
            // 面包屑 + 操作提示
            val breadcrumb = buildString {
                append(rootName)
                navStack.forEach { append("/").append(it.second) }
            }
            Text(
                text = breadcrumb,
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePadding, vertical = 6.dp),
            )
            if (selected.isEmpty()) {
                Text(
                    text = "点文件夹进入，勾选 TXT 后加入书架",
                    style = AppType.caption,
                    color = colors.secondaryText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PagePadding),
                )
            }
            if (loading || importing) {
                LinearProgressIndicator(
                    color = colors.accent,
                    trackColor = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                Spacer(Modifier.height(2.dp))
            }

            // 文件列表
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn {
                    if (navStack.isNotEmpty()) {
                        item {
                            ImportRow(
                                leading = {
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowUpward,
                                        contentDescription = null,
                                        tint = colors.secondaryText,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                name = "返回上一级",
                                sub = null,
                                trailing = null,
                            ) { navStack = navStack.dropLast(1) }
                        }
                    }
                    items(entries.size) { index ->
                        val entry = entries[index]
                        if (entry.isDir) {
                            ImportRow(
                                leading = {
                                    Icon(
                                        imageVector = Icons.Outlined.Folder,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                name = entry.name,
                                sub = null,
                                trailing = null,
                            ) { navStack = navStack + (entry.documentId to entry.name) }
                        } else {
                            val onShelf = entry.name in shelfNames
                            val checked = entry.documentId in selected
                            ImportRow(
                                leading = {
                                    if (onShelf) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                                            contentDescription = null,
                                            tint = colors.secondaryText,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    } else {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = null,
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = colors.accent,
                                                uncheckedColor = colors.secondaryText,
                                                checkmarkColor = colors.onAccent,
                                            ),
                                        )
                                    }
                                },
                                name = entry.name,
                                sub = "TXT · ${formatSize(entry.size)} · ${formatDate(entry.lastModified)}",
                                trailing = if (onShelf) {
                                    {
                                        Text(
                                            text = "已在书架",
                                            style = AppType.caption,
                                            color = colors.secondaryText,
                                            modifier = Modifier
                                                .clip(AppShapes.Small)
                                                .background(colors.secondaryBackground)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                            ) {
                                if (!onShelf && !importing) {
                                    selected = if (checked) {
                                        selected - entry.documentId
                                    } else {
                                        selected + (entry.documentId to entry)
                                    }
                                }
                            }
                        }
                    }
                }
                // U13 · 空态 / 不可读：图标 + 标题 + 说明（居中）
                if (!loading && entries.isEmpty()) {
                    EmptyState(
                        icon = if (unreadable) {
                            Icons.Outlined.FolderOff
                        } else {
                            Icons.Outlined.FolderOpen
                        },
                        title = if (unreadable) "无法读取此文件夹" else "这里没有 TXT 文件",
                        description = if (unreadable) {
                            "授权可能已失效，点右上角「更换文件夹」重新选择"
                        } else {
                            "进入子文件夹找一找，或点右上角更换授权文件夹"
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                }
            }

            // 底部操作栏：全选 + 加入书架(N)
            Column(modifier = Modifier.background(colors.cardBackground)) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = PagePadding, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Medium)
                            .clickable(enabled = selectable.isNotEmpty() && !importing) {
                                selected = if (allSelected) {
                                    selected - selectable.map { it.documentId }.toSet()
                                } else {
                                    selected + selectable.associateBy { it.documentId }
                                }
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = null,
                            enabled = selectable.isNotEmpty() && !importing,
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.accent,
                                uncheckedColor = colors.secondaryText,
                                checkmarkColor = colors.onAccent,
                            ),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "全选",
                            style = AppType.body,
                            color = colors.primaryText,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val canImport = !importing && selected.isNotEmpty()
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Large)
                            .background(if (canImport) colors.accent else colors.secondaryBackground)
                            .clickable(enabled = canImport) { importSelected() }
                            .padding(horizontal = 22.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                importing -> "导入中…"
                                selected.isEmpty() -> "加入书架"
                                else -> "加入书架 (${selected.size})"
                            },
                            style = AppType.bodyEmphasis,
                            color = if (canImport) colors.onAccent else colors.secondaryText,
                        )
                    }
                }
            }
        } else {
            // 未选文件夹：说明卡片（零存储权限，只授权一个文件夹）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
                    .padding(horizontal = PagePadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "选择小说所在的文件夹",
                    style = AppType.moduleTitle,
                    color = colors.primaryText,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "只需授权这一个文件夹（比如「下载」或存放小说的目录），\n应用无法访问手机里的其他内容。",
                    style = AppType.caption,
                    color = colors.secondaryText,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                Row(
                    modifier = Modifier
                        .clip(AppShapes.Large)
                        .background(colors.accent)
                        .clickable { treePicker.launch(null) }
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "选择文件夹",
                        style = AppType.bodyEmphasis,
                        color = colors.onAccent,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "之后随时可以在右上角更换文件夹",
                    style = AppType.caption,
                    color = colors.secondaryText,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 一行文件/文件夹：左侧 48dp 槽（复选框/图标）+ 名称 + 副信息 + 尾部标记 */
@Composable
private fun ImportRow(
    leading: @Composable () -> Unit,
    name: String,
    sub: String?,
    trailing: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = PagePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) { leading() }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        ) {
            Text(
                text = name,
                style = AppType.body,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sub,
                    style = AppType.caption,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun SortMenuItem(text: String, checked: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    DropdownMenuItem(
        text = { Text(text, style = AppType.body, color = colors.primaryText) },
        onClick = onClick,
        trailingIcon = {
            if (checked) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
    )
}

/** SAF 目录树里的一条（文件夹或 TXT 文件），uri 可直接 openInputStream */
private data class SafEntry(
    val documentId: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long,
    val uri: Uri,
)

/**
 * 列出目录树某个文件夹下的 文件夹 + TXT 文件（单次查询拿全部字段）。
 * [dirDocumentId] 为空 = 所选文件夹根部。返回 null = 无法读取（权限失效等）。
 */
private fun listDir(
    context: Context,
    treeUri: Uri,
    dirDocumentId: String?,
): List<SafEntry>? {
    val dirId = dirDocumentId ?: DocumentsContract.getTreeDocumentId(treeUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
    val out = mutableListOf<SafEntry>()
    val cursor = runCatching {
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null,
            null,
            null,
        )
    }.getOrNull() ?: return null
    cursor.use { c ->
        while (c.moveToNext()) {
            val docId = c.getString(0) ?: continue
            val name = c.getString(1) ?: continue
            if (name.startsWith(".")) continue
            val mime = c.getString(2) ?: continue
            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
            if (!isDir && !name.endsWith(".txt", true)) continue
            out += SafEntry(
                documentId = docId,
                name = name,
                isDir = isDir,
                size = if (isDir) 0L else c.getLong(3),
                lastModified = c.getLong(4),
                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
            )
        }
    }
    return out
}

/** 所选文件夹的名字（面包屑根节点显示用） */
private fun queryRootName(context: Context, treeUri: Uri): String {
    val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri),
    )
    return runCatching {
        context.contentResolver.query(
            rootDocUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "已选文件夹"
}

// ---- 所选文件夹 URI 的持久化（SharedPreferences 即可，一条记录） ----

private const val PREFS_NAME = "local_import"
private const val KEY_TREE_URI = "tree_uri"

private fun loadTreeUri(context: Context): Uri? {
    val uriString = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_TREE_URI, null) ?: return null
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
    // 授权可能被系统回收/用户在设置里撤销，校验仍然有效才用
    val held = context.contentResolver.persistedUriPermissions.any {
        it.uri == uri && it.isReadPermission
    }
    if (!held) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_TREE_URI).apply()
        return null
    }
    return uri
}

private fun saveTreeUri(context: Context, uri: Uri) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        .putString(KEY_TREE_URI, uri.toString()).apply()
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}

private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

private fun formatDate(millis: Long): String =
    if (millis > 0) dateFormat.format(Date(millis)) else "--"
