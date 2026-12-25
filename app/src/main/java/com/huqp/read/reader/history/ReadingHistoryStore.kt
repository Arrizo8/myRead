package com.huqp.read.reader.history

import android.content.Context
import android.util.AtomicFile
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.library.writeUtf8
import com.huqp.read.reader.model.BookFormat
import com.huqp.read.reader.model.ReaderBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 阅读历史日期分组 */
enum class HistoryDateGroup(val label: String) {
    Today("今天"),
    Yesterday("昨天"),
    Earlier("更早"),
}

/**
 * 单条阅读历史快照（自包含元数据，统一覆盖在线小说、在线漫画与本地 TXT）。
 *
 * 记录门槛：仅在用户进入阅读器（文本阅读器或漫画阅读器）后写入。
 */
data class ReadingHistoryEntry(
    val bookId: String,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val format: BookFormat = BookFormat.Text,
    val sourceName: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val pageIndex: Int = 0,
    val fraction: Float = 0f,
    val chapterCount: Int = 0,
    val lastReadAt: Long = 0L,
) {
    val isOnline: Boolean get() = OnlineLibrary.isOnlineId(bookId)
    val isComic: Boolean get() = format == BookFormat.Comic

    /** 展示用百分比（未读至末章最高 99%，与 ReadingProgress 语义对齐） */
    val displayPercent: Int
        get() {
            val raw = (fraction.coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100)
            return if (chapterCount > 0 && chapterIndex < chapterCount - 1) {
                raw.coerceAtMost(99)
            } else {
                raw
            }
        }
}

/**
 * 纯逻辑工具：去重键、合并插入、换源迁移、日期分组与相对时间格式化（便于单元测试）。
 */
object ReadingHistoryReducer {
    const val MAX_ENTRIES = 200

    /** 与书架一致：同形态（文本/漫画）下同名同作者视为同一本书，避免换源或多源重复 */
    fun dedupKey(format: BookFormat, title: String, author: String, bookId: String): String {
        val normTitle = title.substringBefore('\n').substringBefore('\r').trim().lowercase(Locale.ROOT)
        val normAuthor = author.substringBefore('\n').substringBefore('\r').trim().lowercase(Locale.ROOT)
        return if (normTitle.isNotEmpty() && normAuthor.isNotEmpty()) {
            "${format.name}::$normTitle|$normAuthor"
        } else {
            "id:$bookId"
        }
    }

    fun dedupKey(entry: ReadingHistoryEntry): String =
        dedupKey(entry.format, entry.title, entry.author, entry.bookId)

    /** 写入或更新一条历史：同 bookId 或同 dedupKey 的旧记录会被替换为最新记录并按时间倒序截断 */
    fun upsert(
        current: List<ReadingHistoryEntry>,
        incoming: ReadingHistoryEntry,
        maxEntries: Int = MAX_ENTRIES,
    ): List<ReadingHistoryEntry> {
        val incomingKey = dedupKey(incoming)
        val previous = current.firstOrNull {
            it.bookId == incoming.bookId || dedupKey(it) == incomingKey
        }
        val merged = incoming.copy(
            coverUrl = incoming.coverUrl?.takeIf { it.isNotBlank() } ?: previous?.coverUrl,
            sourceName = incoming.sourceName.takeIf { it.isNotBlank() } ?: previous?.sourceName.orEmpty(),
            chapterTitle = incoming.chapterTitle.takeIf { it.isNotBlank() } ?: previous?.chapterTitle.orEmpty(),
        )
        val remaining = current.filterNot {
            it.bookId == incoming.bookId || dedupKey(it) == incomingKey
        }
        return (listOf(merged) + remaining)
            .sortedByDescending { it.lastReadAt }
            .take(maxEntries)
    }

    /** 换源后原地迁移历史条目的 bookId 与来源名，不裂变出重复条目 */
    fun migrateBookId(
        current: List<ReadingHistoryEntry>,
        oldBookId: String,
        newBookId: String,
        newSourceName: String? = null,
        chapterIndex: Int? = null,
        chapterTitle: String? = null,
        chapterCount: Int? = null,
    ): List<ReadingHistoryEntry> {
        if (oldBookId == newBookId) return current
        val existing = current.firstOrNull { it.bookId == oldBookId } ?: return current
        val updated = existing.copy(
            bookId = newBookId,
            sourceName = newSourceName?.takeIf { it.isNotBlank() } ?: existing.sourceName,
            chapterIndex = chapterIndex ?: existing.chapterIndex,
            chapterTitle = chapterTitle?.takeIf { it.isNotBlank() } ?: existing.chapterTitle,
            chapterCount = chapterCount?.takeIf { it > 0 } ?: existing.chapterCount,
        )
        val withoutOldAndDup = current.filterNot {
            it.bookId == oldBookId || it.bookId == newBookId
        }
        return (listOf(updated) + withoutOldAndDup).sortedByDescending { it.lastReadAt }
    }

    /** 按本地日历归入「今天 / 昨天 / 更早」 */
    fun dateGroupOf(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): HistoryDateGroup {
        if (timestampMs <= 0L) return HistoryDateGroup.Earlier
        val startOfToday = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (timestampMs >= startOfToday) return HistoryDateGroup.Today
        val startOfYesterday = Calendar.getInstance().apply {
            timeInMillis = startOfToday
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis
        return if (timestampMs >= startOfYesterday) {
            HistoryDateGroup.Yesterday
        } else {
            HistoryDateGroup.Earlier
        }
    }

    /** 人类可读相对时间 */
    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return ""
        val diff = (nowMs - timestampMs).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            dateGroupOf(timestampMs, nowMs) == HistoryDateGroup.Today ->
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
            dateGroupOf(timestampMs, nowMs) == HistoryDateGroup.Yesterday ->
                "昨天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
            else ->
                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestampMs))
        }
    }
}

/**
 * 阅读历史持久化仓储（独立于书架与 Room，覆盖在线书与本地 TXT）。
 *
 * 存储路径：`files/history/reading_history.json`（AtomicFile 原子写入）。
 */
class ReadingHistoryStore private constructor(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "history").apply { mkdirs() }
    private val storeFile: AtomicFile
        get() = AtomicFile(File(dir, "reading_history.json"))
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _entries = MutableStateFlow<List<ReadingHistoryEntry>>(emptyList())
    val entries: StateFlow<List<ReadingHistoryEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    init {
        scope.launch { ensureLoaded() }
    }

    suspend fun ensureLoaded(): List<ReadingHistoryEntry> = withContext(Dispatchers.IO) {
        if (loaded) return@withContext _entries.value
        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
            _entries.value
        }
    }

    /** 记录或更新一条阅读历史（进入阅读器 / 翻页进度保存时调用） */
    suspend fun record(
        book: ReaderBook,
        chapterIndex: Int,
        chapterTitle: String,
        pageIndex: Int,
        fraction: Float,
        chapterCount: Int = book.chapterCount,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val defaultSource = when {
            book.isComic -> book.originName?.takeIf { it.isNotBlank() } ?: "在线漫画源"
            book.isOnline -> book.originName?.takeIf { it.isNotBlank() } ?: "在线书源"
            else -> "本地 TXT"
        }
        val incoming = ReadingHistoryEntry(
            bookId = book.id,
            title = book.title,
            author = book.author,
            coverUrl = book.coverUrl,
            format = book.format,
            sourceName = defaultSource,
            chapterIndex = chapterIndex.coerceAtLeast(0),
            chapterTitle = chapterTitle,
            pageIndex = pageIndex.coerceAtLeast(0),
            fraction = fraction.coerceIn(0f, 1f),
            chapterCount = chapterCount.coerceAtLeast(0),
            lastReadAt = nowMs,
        )
        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
            val updated = ReadingHistoryReducer.upsert(_entries.value, incoming)
            _entries.value = updated
            writeToDisk(updated)
        }
    }

    /** 换源成功后迁移历史条目的 bookId，避免产生重复记录 */
    suspend fun migrateBookId(
        oldBookId: String,
        newBookId: String,
        newSourceName: String? = null,
        chapterIndex: Int? = null,
        chapterTitle: String? = null,
        chapterCount: Int? = null,
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
            val updated = ReadingHistoryReducer.migrateBookId(
                current = _entries.value,
                oldBookId = oldBookId,
                newBookId = newBookId,
                newSourceName = newSourceName,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                chapterCount = chapterCount,
            )
            if (updated != _entries.value) {
                _entries.value = updated
                writeToDisk(updated)
            }
        }
    }

    suspend fun remove(bookId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _entries.value = readFromDisk()
                loaded = true
            }
            val updated = _entries.value.filterNot { it.bookId == bookId }
            _entries.value = updated
            writeToDisk(updated)
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _entries.value = emptyList()
            loaded = true
            writeToDisk(emptyList())
        }
    }

    private fun readFromDisk(): List<ReadingHistoryEntry> = runCatching {
        val text = storeFile.readFully().toString(Charsets.UTF_8)
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val bookId = o.optString("bookId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val format = runCatching { BookFormat.valueOf(o.optString("format", BookFormat.Text.name)) }
                .getOrDefault(BookFormat.Text)
            ReadingHistoryEntry(
                bookId = bookId,
                title = o.optString("title", ""),
                author = o.optString("author", ""),
                coverUrl = o.optString("coverUrl", "").takeIf { it.isNotBlank() },
                format = format,
                sourceName = o.optString("sourceName", ""),
                chapterIndex = o.optInt("chapterIndex", 0),
                chapterTitle = o.optString("chapterTitle", ""),
                pageIndex = o.optInt("pageIndex", 0),
                fraction = o.optDouble("fraction", 0.0).toFloat().coerceIn(0f, 1f),
                chapterCount = o.optInt("chapterCount", 0),
                lastReadAt = o.optLong("lastReadAt", 0L),
            )
        }.sortedByDescending { it.lastReadAt }
    }.getOrDefault(emptyList())

    private fun writeToDisk(list: List<ReadingHistoryEntry>) {
        val array = JSONArray()
        list.forEach { e ->
            array.put(
                JSONObject()
                    .put("bookId", e.bookId)
                    .put("title", e.title)
                    .put("author", e.author)
                    .put("coverUrl", e.coverUrl ?: "")
                    .put("format", e.format.name)
                    .put("sourceName", e.sourceName)
                    .put("chapterIndex", e.chapterIndex)
                    .put("chapterTitle", e.chapterTitle)
                    .put("pageIndex", e.pageIndex)
                    .put("fraction", e.fraction.toDouble())
                    .put("chapterCount", e.chapterCount)
                    .put("lastReadAt", e.lastReadAt),
            )
        }
        runCatching { storeFile.writeUtf8(array.toString()) }
    }

    companion object {
        @Volatile
        private var instance: ReadingHistoryStore? = null

        fun get(context: Context): ReadingHistoryStore =
            instance ?: synchronized(this) {
                instance ?: ReadingHistoryStore(context.applicationContext).also { instance = it }
            }
    }
}
