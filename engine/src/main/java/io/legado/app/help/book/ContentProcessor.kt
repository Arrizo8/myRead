package io.legado.app.help.book

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReplaceRule
import java.lang.ref.WeakReference

/**
 * engine 版净化/替换处理器：按 P4 定案精简为直通（净化/替换规则暂不做），
 * 仅保留 classic 的公开 API 形状（get/upReplaceRules/getContent 等）供 webBook 调用。
 */
class ContentProcessor private constructor(
    private val bookName: String,
    private val bookOrigin: String
) {

    companion object {
        private val processors = hashMapOf<String, WeakReference<ContentProcessor>>()

        fun get(book: Book) = get(book.name, book.origin)

        fun get(bookName: String, bookOrigin: String): ContentProcessor {
            val processorWr = processors[bookName + bookOrigin]
            var processor: ContentProcessor? = processorWr?.get()
            if (processor == null) {
                processor = ContentProcessor(bookName, bookOrigin)
                processors[bookName + bookOrigin] = WeakReference(processor)
            }
            return processor
        }

        fun upReplaceRules() {
            // 直通模式，无替换规则状态需要更新
        }

    }

    val removeSameTitleCache = hashSetOf<String>()

    fun getTitleReplaceRules(): List<ReplaceRule> {
        return emptyList()
    }

    @Suppress("MemberVisibilityCanBePrivate")
    fun getContentReplaceRules(): List<ReplaceRule> {
        return emptyList()
    }

    fun getContent(
        book: Book,
        chapter: BookChapter,
        content: String,
        includeTitle: Boolean = true,
        useReplace: Boolean = true,
        chineseConvert: Boolean = true,
        reSegment: Boolean = true
    ): BookContent {
        var mContent = content
        if (includeTitle) {
            mContent = "${chapter.title}\n$mContent"
        }
        val contents = arrayListOf<String>()
        mContent.split("\n").forEach { str ->
            val paragraph = str.trim {
                it.code <= 0x20 || it == '　'
            }
            if (paragraph.isNotEmpty()) {
                if (contents.isEmpty() && includeTitle) {
                    contents.add(paragraph)
                } else {
                    // 段首缩进 2 全角字符（原 ReadBookConfig.paragraphIndent 默认值）
                    contents.add("　　$paragraph")
                }
            }
        }
        return BookContent(false, contents, null)
    }

}
