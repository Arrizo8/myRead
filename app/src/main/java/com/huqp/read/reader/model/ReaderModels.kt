package com.huqp.read.reader.model

import androidx.annotation.DrawableRes
import io.legado.app.constant.BookSourceType
import io.legado.app.model.comic.ComicChapter

/** 书架、搜索与书源共用的内容频道：小说 / 漫画 */
enum class ContentChannel(
    val label: String,
    val chapterUnit: String,
    val sourceType: Int,
) {
    Novel(label = "小说", chapterUnit = "章", sourceType = BookSourceType.default),
    Comic(label = "漫画", chapterUnit = "话", sourceType = BookSourceType.image),
}

/** 书籍内容形态：文本（分页排版）/ 漫画（图片列表） */
enum class BookFormat { Text, Comic }

/** 阅读器章节（正文按空行拆段，分页引擎自行排版） */
data class Chapter(
    val index: Int,
    val title: String,
    /** 原始正文，段落之间以单个换行分隔；在线书为空串（经 contentLoader 懒取） */
    val text: String,
) {
    /** 非空段落列表，分页/排版的基本单位 */
    val paragraphs: List<String>
        get() = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
}

/** 阅读器书籍：导入与在线书按章节读取，内置正文可直接放在章节中。 */
data class ReaderBook(
    val id: String,
    val title: String,
    val author: String,
    /** 封面 drawable 资源；0 = 无内置封面（文字封面或 [coverUrl] 网络封面兜底渲染） */
    @DrawableRes val cover: Int,
    val intro: String,
    val chapters: List<Chapter>,
    /** 在线书封面 URL（coil 加载，null = 文字封面） */
    val coverUrl: String? = null,
    /**
     * 在线书按章懒加载正文：入参章号，返回正文或 null（失败）。
     * 非空时 [chapters] 只含标题占位，正文一律经此获取。
     */
    val contentLoader: (suspend (index: Int) -> String?)? = null,
    /** 书源侧最新章节标题（在线书；书架/详情展示"更新至…"） */
    val latestChapterTitle: String? = null,
    /** 书源侧最新章节更新时间戳（毫秒） */
    val latestChapterTime: Long = 0L,
    /** 上次检查更新的时间戳（毫秒），用于书架自动检查限流 */
    val lastCheckTime: Long = 0L,
    /** 目录总章数：书架轻量模型没有 chapters，用它展示章数 */
    val totalChapterCount: Int = 0,
    /** 上次检查发现的新章节数（>0 = 书架显示"更新"角标） */
    val newChapterCount: Int = 0,
    /** 内容形态：文本走 ReaderScreen，漫画走 ComicReaderScreen */
    val format: BookFormat = BookFormat.Text,
    /**
     * 漫画按章懒加载：入参章号，返回该章图片页（失败抛异常或返回空页）。
     * 与 [contentLoader] 二选一，漫画书只有它。
     */
    val comicLoader: (suspend (index: Int) -> ComicChapter?)? = null,
    /**
     * 漫画单页取图：入参图片地址，返回本地缓存路径（没缓存时由引擎下载）；失败返回 null。
     * 由书源侧闭包绑定真实 bookUrl —— 书架主键带 "online:" 前缀，不能当书源书号用。
     */
    val comicPageLoader: (suspend (pageUrl: String) -> String?)? = null,
    /** 漫画后续页有序预下载（滑动窗口，前台可见页优先，空闲时按页序预载） */
    val comicPrefetcher: ((pageUrls: List<String>) -> Unit)? = null,
    /** 退出漫画阅读器或切章时取消未完成的后台预下载 */
    val onComicPrefetchCancel: (() -> Unit)? = null,
    /** 本地 TXT 的章节正文读取器，入参为从 0 开始的目录位置。 */
    val localContentLoader: (suspend (index: Int) -> String)? = null,
    val canSwitchSource: Boolean = false,
    /** 书源名称（用于阅读历史与离线管理展示） */
    val originName: String? = null,
) {
    val chapterCount: Int get() = if (chapters.isNotEmpty()) chapters.size else totalChapterCount

    /** 本地 TXT 导入的书（cover 为 0 且无网络封面的约定，见 TxtImporter） */
    val isImported: Boolean
        get() = cover == 0 && coverUrl == null && contentLoader == null &&
            comicLoader == null && comicPageLoader == null

    /** 在线书源的书 */
    val isOnline: Boolean get() = contentLoader != null || comicLoader != null

    /** 漫画（图片书） */
    val isComic: Boolean get() = format == BookFormat.Comic

    fun chapter(index: Int): Chapter = chapters[index]
}
