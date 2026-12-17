package com.huqp.read.reader.library

import android.util.AtomicFile
import com.huqp.read.reader.library.txt.TextFile
import com.huqp.read.reader.library.txt.TxtChapter
import com.huqp.read.reader.model.Chapter
import com.huqp.read.reader.model.ReaderBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.nio.charset.Charset

/** 将 TXT 目录和编码保存为可重建的索引，正文留在原文件中。 */
internal object TxtImporter {
    fun toReaderBook(id: String, title: String, file: File): ReaderBook {
        val index = AtomicFile(indexFile(file))
        val catalog = readCatalog(index, file) ?: buildCatalog(index, file)
        val reader = TextFile(open = { FileInputStream(file) }, initialCharset = catalog.charset)
        return ReaderBook(
            id = id,
            title = title,
            author = "本地书籍",
            cover = 0,
            intro = catalog.intro,
            chapters = catalog.chapters.mapIndexed { index, chapter ->
                Chapter(index = index + 1, title = chapter.title.trim(), text = "")
            },
            localContentLoader = { index -> withContext(Dispatchers.IO) {
                reader.getContent(catalog.chapters[index])
            } },
        )
    }

    fun indexFile(file: File) = File(file.parentFile, "${file.nameWithoutExtension}.toc.json")

    private fun readCatalog(index: AtomicFile, file: File): Catalog? = runCatching {
        val json = JSONObject(index.readFully().toString(Charsets.UTF_8))
        if (json.getInt("version") != INDEX_VERSION || json.getLong("length") != file.length()) {
            return null
        }
        val entries = json.getJSONArray("chapters")
        val chapters = (0 until entries.length()).map { position ->
            val entry = entries.getJSONArray(position)
            TxtChapter(entry.getString(0), entry.getLong(1), entry.getLong(2))
        }
        Catalog(Charset.forName(json.getString("charset")), json.getString("intro"), chapters)
    }.getOrNull()

    private fun buildCatalog(index: AtomicFile, file: File): Catalog {
        val reader = TextFile(open = { FileInputStream(file) })
        val chapters = reader.getChapterList()
        val intro = reader.intro?.trim().orEmpty()
        val entries = JSONArray()
        for (chapter in chapters) {
            entries.put(JSONArray().put(chapter.title).put(chapter.start).put(chapter.end))
        }
        index.writeUtf8(JSONObject()
            .put("version", INDEX_VERSION)
            .put("length", file.length())
            .put("charset", reader.charset.name())
            .put("intro", intro)
            .put("chapters", entries)
            .toString())
        return Catalog(reader.charset, intro, chapters)
    }

    private data class Catalog(val charset: Charset, val intro: String, val chapters: List<TxtChapter>)

    private const val INDEX_VERSION = 1
}

internal fun AtomicFile.writeUtf8(text: String) {
    val stream = startWrite()
    try {
        stream.write(text.toByteArray(Charsets.UTF_8))
        finishWrite(stream)
    } catch (error: Throwable) {
        failWrite(stream)
        throw error
    }
}
