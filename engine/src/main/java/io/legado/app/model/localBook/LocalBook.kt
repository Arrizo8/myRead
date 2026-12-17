package io.legado.app.model.localBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import java.io.InputStream

/**
 * engine 版 LocalBook stub：本地书（TXT/EPUB/PDF）解析不在书源引擎最小闭环内
 * （myRead 本体的 R7 已有独立 TXT 分章实现）。仅保证 BookHelp 编译，调用即抛错。
 */
object LocalBook {

    fun getBookInputStream(book: Book): InputStream {
        throw UnsupportedOperationException("engine 最小闭环不支持本地书：${book.name}")
    }

    fun getContent(book: Book, bookChapter: BookChapter): String? {
        throw UnsupportedOperationException("engine 最小闭环不支持本地书：${book.name}")
    }
}
