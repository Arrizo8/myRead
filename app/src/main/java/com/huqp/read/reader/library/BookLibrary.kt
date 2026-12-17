package com.huqp.read.reader.library

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.huqp.read.reader.model.ReaderBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** 本地导入书籍的元数据（索引持久化，正文单独存文件） */
data class ImportedBookMeta(
    val id: String,
    val title: String,
    val author: String,
    val fileName: String,
    val importedAt: Long,
    val chapterCount: Int,
)

/**
 * 本地书库：TXT 导入的存储与读取。
 *
 * 存储布局（应用私有目录，不需要任何权限）：
 * - `files/library/index.json`  全部导入书的元数据索引
 * - `files/library/<id>.txt`    原样保存的正文字节（编码留给 legado 分章器按字节判定）
 *
 * - `files/library/<id>.toc.json`  编码、目录与章节字节范围，首次打开旧书时生成
 */
class BookLibrary private constructor(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "library").apply { mkdirs() }
    private val indexFile: AtomicFile
        get() = AtomicFile(File(dir, "index.json"))
    private val writes = Mutex()

    /** 导入：读取 URI → 原样存正文（编码由 legado 分章器按字节判定）+ 登记索引 */
    suspend fun import(uri: Uri, displayName: String?): ImportedBookMeta =
        withContext(Dispatchers.IO) {
            val sourceName = displayName ?: "未命名书籍.txt"
            val title = sourceName
                .substringBeforeLast('.')
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: "未命名书籍"
            val id = "local_" + UUID.randomUUID().toString().replace("-", "").take(12)
            val file = File(dir, "$id.txt")
            var registered = false
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("无法读取所选文件")
                input.use { source -> file.outputStream().use { source.copyTo(it) } }
                require(file.length() > 0L) { "文件内容为空" }
                ensureActive()
                val book = TxtImporter.toReaderBook(id, title, file)
                val meta = ImportedBookMeta(
                    id = id,
                    title = title,
                    author = book.author,
                    fileName = sourceName,
                    importedAt = System.currentTimeMillis(),
                    chapterCount = book.chapterCount,
                )
                writes.withLock {
                    ensureActive()
                    saveIndex(readIndex() + meta)
                    registered = true
                }
                meta
            } finally {
                if (!registered) {
                    file.delete()
                    AtomicFile(TxtImporter.indexFile(file)).delete()
                }
            }
        }

    /** 是否已导入过同名文件（导入页标「已在书架」用） */
    suspend fun importedNames(): Set<String> = withContext(Dispatchers.IO) {
        writes.withLock {
            readIndex().mapNotNull { m ->
                m.fileName.substringAfterLast('/').takeIf { it.isNotEmpty() }
            }.toSet()
        }
    }

    /** 全部导入书元数据，新导入的排在前面 */
    suspend fun list(): List<ImportedBookMeta> = withContext(Dispatchers.IO) {
        writes.withLock { readIndex().sortedByDescending { it.importedAt } }
    }

    /** 读取目录，兼容未生成目录索引的旧版导入书。 */
    suspend fun load(id: String): ReaderBook? = withContext(Dispatchers.IO) {
        writes.withLock {
            val meta = readIndex().firstOrNull { it.id == id } ?: return@withLock null
            val file = File(dir, "$id.txt")
            if (!file.isFile) return@withLock null
            TxtImporter.toReaderBook(meta.id, meta.title, file)
        }
    }

    /** 从书库移除（正文 + 索引） */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        writes.withLock {
            val file = File(dir, "$id.txt")
            saveIndex(readIndex().filterNot { it.id == id })
            file.delete()
            AtomicFile(TxtImporter.indexFile(file)).delete()
        }
    }

    /** 书库是否包含某本书 */
    suspend fun contains(id: String): Boolean = withContext(Dispatchers.IO) {
        writes.withLock { readIndex().any { it.id == id } }
    }

    // ---- 索引 JSON 读写（小文件，同步读写，由调用方保证在 IO 线程） ----

    private fun readIndex(): List<ImportedBookMeta> {
        return runCatching {
            val array = JSONArray(indexFile.readFully().toString(Charsets.UTF_8))
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ImportedBookMeta(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    author = o.optString("author", "本地书籍"),
                    fileName = o.optString("fileName", ""),
                    importedAt = o.optLong("importedAt", 0L),
                    chapterCount = o.optInt("chapterCount", 0),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveIndex(list: List<ImportedBookMeta>) {
        val array = JSONArray()
        list.forEach { m ->
            array.put(
                JSONObject()
                    .put("id", m.id)
                    .put("title", m.title)
                    .put("author", m.author)
                    .put("fileName", m.fileName)
                    .put("importedAt", m.importedAt)
                    .put("chapterCount", m.chapterCount),
            )
        }
        indexFile.writeUtf8(array.toString())
    }

    companion object {
        @Volatile
        private var instance: BookLibrary? = null

        fun get(context: Context): BookLibrary =
            instance ?: synchronized(this) {
                instance ?: BookLibrary(context.applicationContext).also { instance = it }
            }
    }
}
