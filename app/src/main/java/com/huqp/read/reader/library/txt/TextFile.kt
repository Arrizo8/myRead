package com.huqp.read.reader.library.txt

import java.io.InputStream
import java.io.DataInputStream
import java.io.EOFException
import java.nio.charset.Charset
import kotlin.math.min

/** 分章结果：章标题 + 在文件中的字节区间（正文按需按区间读取） */
data class TxtChapter(
    var title: String = "",
    var start: Long? = null,
    var end: Long? = null,
    var isVolume: Boolean = false,
)

/**
 * TXT 分章（**照搬 legado `model/fileBook/TextFileCore.kt`**：算法/常量/流程零改动）。
 *
 * 目录识别保留 legado 的规则，正文按已知字节区间读取：
 * - `TextCharsetCodec` → `java.nio.charset.Charset`
 * - legado 的 `InputStream`(expect)/`useStream` → `java.io.InputStream` / kotlin `use`
 * - `book.config.splitLongChapter` → 构造参数 [splitLongChapter]
 * - 首章之前的正文记为 [intro]（legado 写进 `book.intro`，取前 500 字）
 * - 去掉与本项目无关的章 url / 字数统计逻辑
 *
 * @param open 每次需要读取时打开一条新的输入流（legado 同样反复打开书籍输入流）
 */
class TextFile(
    private val open: () -> InputStream,
    private val splitLongChapter: Boolean = true,
    initialCharset: Charset = Charsets.UTF_8,
) {

    companion object {
        private val padRegex = "^[\\n\\s]+".toRegex()
    }

    private val blank: Byte = 0x0a

    //默认从文件中获取数据的长度
    private val bufferSize = 512000

    //没有标题的时候，每个章节的最大长度
    private val maxLengthWithNoToc = 10 * 1024

    //使用正则划分目录，每个章节的最大允许长度
    private val maxLengthWithToc = 102400

    var charset: Charset = initialCharset
        private set

    /** 首章之前的正文（简介），至多 500 字 */
    var intro: String? = null
        private set

    /** 获取目录 */
    fun getChapterList(): ArrayList<TxtChapter> {
        open().use { bis ->
            val buffer = ByteArray(bufferSize)
            val length = bis.read(buffer)
            if (length == -1) throw IllegalStateException("Unexpected Empty Txt File")
            charset = charsetOf(EncodingDetect.getEncode(buffer.copyOf(length)))
            val blockContent = charset.decode(buffer, 0, length)
            val tocRule = getTocRule(blockContent)
            return analyze(tocRule?.let { Regex(it.rule, RegexOption.MULTILINE) })
        }
    }

    /** 按字节区间读取某一章正文 */
    fun getContent(chapter: TxtChapter): String {
        val start = chapter.start ?: return ""
        val end = chapter.end ?: return ""
        val buffer = ByteArray((end - start).toInt())
        if (buffer.isEmpty()) return ""
        open().use { input ->
            var remaining = start
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped > 0) {
                    remaining -= skipped
                } else {
                    if (input.read() < 0) throw EOFException("TXT 章节偏移超出文件长度")
                    remaining--
                }
            }
            DataInputStream(input).readFully(buffer)
        }

        return charset.decode(buffer)
            .substringAfter(chapter.title)
            .replace(padRegex, "　　")
    }

    /**
     * 按规则解析目录
     */
    private fun analyze(pattern: Regex?): ArrayList<TxtChapter> {
        if (pattern == null || pattern.pattern.isEmpty()) {
            return analyze().first
        }
        val toc = arrayListOf<TxtChapter>()
        open().use { bis ->
            var blockContent: String
            //加载章节
            var curOffset: Long = 0
            //读取的长度
            var length: Int
            val buffer = ByteArray(bufferSize)
            var bufferStart = bis.read(buffer, 0, 3).coerceAtLeast(0)
            if (Utf8BomUtils.hasBom(buffer)) {
                bufferStart = 0
                curOffset = 3
            }
            //获取文件中的数据到buffer，直到没有数据为止
            while (bis.read(
                    buffer, bufferStart, bufferSize - bufferStart
                ).also { length = it } > 0
            ) {
                var end = bufferStart + length
                if (end == bufferSize) {
                    for (i in bufferStart + length - 1 downTo 0) {
                        if (buffer[i] == blank) {
                            end = i
                            break
                        }
                    }
                }
                //将数据转换成String, 不能超过length
                blockContent = charset.decode(buffer, 0, end)
                buffer.copyInto(buffer, 0, end, bufferStart + length)
                bufferStart = bufferStart + length - end
                length = end
                //当前Block下使过的String的指针
                var seekPos = 0
                //进行正则匹配 (findAll 惰性序列 = Matcher.find 逐次推进, 语义一致)
                for (matcher in pattern.findAll(blockContent)) { //获取匹配到的字符在字符串中的起始位置
                    val chapterStart = matcher.range.first
                    //获取章节内容
                    val chapterContent = blockContent.substring(seekPos, chapterStart)
                    val chapterLength = charset.encodeBytes(chapterContent).size.toLong()
                    val lastStart = toc.lastOrNull()?.start ?: curOffset
                    if (splitLongChapter && curOffset + chapterLength - lastStart > maxLengthWithToc) {
                        toc.lastOrNull()?.let {
                            it.end = it.start
                        }
                        //章节字数太多进行拆分
                        val lastTitle = toc.lastOrNull()?.title
                        val lastTitleLength = lastTitle?.let { charset.encodeBytes(it).size } ?: 0
                        val (chapters) = analyze(
                            lastStart + lastTitleLength, curOffset + chapterLength
                        )
                        lastTitle?.let {
                            chapters.forEachIndexed { index, bookChapter ->
                                bookChapter.title = "$lastTitle(${index + 1})"
                            }
                        }
                        toc.addAll(chapters)
                        //创建当前章节
                        val curChapter = TxtChapter()
                        curChapter.title = matcher.value
                        curChapter.start = curOffset + chapterLength
                        curChapter.end = curChapter.start
                        toc.add(curChapter)
                    } else if (seekPos == 0 && chapterStart != 0) {
                        /**
                         * 如果 seekPos == 0 && chapterStart != 0 表示当前block处前面有一段内容
                         * 第一种情况一定是序章 第二种情况是上一个章节的内容
                         */
                        if (toc.isEmpty()) { //如果当前没有章节，那么就是序章
                            //加入简介
                            if (chapterContent.isNotBlank()) {
                                val qyChapter = TxtChapter()
                                qyChapter.title = "前言"
                                qyChapter.start = curOffset
                                qyChapter.end = curOffset + chapterLength
                                toc.add(qyChapter)
                                intro = if (chapterContent.length <= 500) {
                                    chapterContent
                                } else {
                                    chapterContent.take(500)
                                }
                            }
                            //创建当前章节
                            val curChapter = TxtChapter()
                            curChapter.title = matcher.value
                            curChapter.start = curOffset + chapterLength
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        } else { //否则就block分割之后，上一个章节的剩余内容
                            //获取上一章节
                            val lastChapter = toc.last()
                            lastChapter.isVolume =
                                chapterContent.substringAfter(lastChapter.title).isBlank()
                            //将当前段落添加上一章去
                            lastChapter.end = lastChapter.end!! + chapterLength
                            //创建当前章节
                            val curChapter = TxtChapter()
                            curChapter.title = matcher.value
                            curChapter.start = lastChapter.end
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        }
                    } else {
                        if (toc.isNotEmpty()) { //获取章节内容
                            //获取上一章节
                            val lastChapter = toc.last()
                            lastChapter.isVolume =
                                chapterContent.substringAfter(lastChapter.title).isBlank()
                            lastChapter.end =
                                lastChapter.start!! + chapterLength
                            //创建当前章节
                            val curChapter = TxtChapter()
                            curChapter.title = matcher.value
                            curChapter.start = lastChapter.end
                            curChapter.end = curChapter.start
                            toc.add(curChapter)
                        } else { //如果章节不存在则创建章节
                            val curChapter = TxtChapter()
                            curChapter.title = matcher.value
                            curChapter.start = curOffset
                            curChapter.end = curOffset
                            toc.add(curChapter)
                        }
                    }
                    //设置指针偏移
                    seekPos += chapterContent.length
                }
                //block的偏移点
                curOffset += length.toLong()
                //设置上一章的结尾
                toc.lastOrNull()?.let {
                    it.end = curOffset
                }
            }
            toc.lastOrNull()?.let { chapter ->
                //章节字数太多进行拆分
                if (splitLongChapter && chapter.end!! - chapter.start!! > maxLengthWithToc) {
                    val end = chapter.end!!
                    chapter.end = chapter.start
                    val lastTitle = chapter.title
                    val lastTitleLength = charset.encodeBytes(lastTitle).size
                    val (chapters) = analyze(
                        chapter.start!! + lastTitleLength, end
                    )
                    chapters.forEachIndexed { index, bookChapter ->
                        bookChapter.title = "$lastTitle(${index + 1})"
                    }
                    toc.addAll(chapters)
                }
            }
        }
        return toc
    }

    /**
     * 无规则拆分目录
     */
    private fun analyze(
        fileStart: Long = 0L, fileEnd: Long = Long.MAX_VALUE
    ): Pair<ArrayList<TxtChapter>, Int> {
        val toc = arrayListOf<TxtChapter>()
        var wordCount = 0
        open().use { bis ->
            //block的个数
            var blockPos = 0
            //加载章节
            var curOffset: Long = 0
            var chapterPos = 0
            //读取的长度
            var length = 0
            var lastChapterWordCount = 0
            val buffer = ByteArray(bufferSize)
            var bufferStart: Int
            if (fileStart == 0L) {
                bufferStart = bis.read(buffer, 0, 3).coerceAtLeast(0)
                if (Utf8BomUtils.hasBom(buffer)) {
                    bufferStart = 0
                    curOffset = 3
                }
            } else {
                bis.skip(fileStart)
                curOffset = fileStart
                bufferStart = 0
            }
            //获取文件中的数据到buffer，直到没有数据为止
            while (fileEnd - curOffset - bufferStart > 0 && bis.read(
                    buffer, bufferStart, min(
                        (bufferSize - bufferStart).toLong(), fileEnd - curOffset - bufferStart
                    ).toInt()
                ).also { length = it } > 0
            ) {
                blockPos++
                //章节在buffer的偏移量
                var chapterOffset = 0
                //当前剩余可分配的长度
                length += bufferStart
                var strLength = length
                //分章的位置
                chapterPos = 0
                while (strLength > 0) {
                    chapterPos++
                    //是否长度超过一章
                    if (strLength > maxLengthWithNoToc) { //在buffer中一章的终止点
                        var end = length
                        //寻找换行符作为终止点
                        for (i in chapterOffset + maxLengthWithNoToc until length) {
                            if (buffer[i] == blank) {
                                end = i
                                break
                            }
                        }
                        val content = charset.decode(buffer, chapterOffset, end - chapterOffset)
                        wordCount += content.length
                        lastChapterWordCount = content.length
                        val chapter = TxtChapter()
                        chapter.title = "第${blockPos}章($chapterPos)"
                        chapter.start = toc.lastOrNull()?.end ?: curOffset
                        chapter.end = chapter.start!! + end - chapterOffset
                        toc.add(chapter)
                        //减去已经被分配的长度
                        strLength -= (end - chapterOffset)
                        //设置偏移的位置
                        chapterOffset = end
                    } else {
                        buffer.copyInto(buffer, 0, length - strLength, length)
                        length -= strLength
                        bufferStart = strLength
                        strLength = 0
                    }
                }
                //block的偏移点
                curOffset += length.toLong()
            }
            //设置结尾章节
            val content = charset.decode(buffer, 0, bufferStart)
            wordCount += content.length
            if (bufferStart > 100 || toc.isEmpty()) {
                val chapter = TxtChapter()
                chapter.title = "第${blockPos}章($chapterPos)"
                chapter.start = toc.lastOrNull()?.end ?: curOffset
                chapter.end = chapter.start!! + bufferStart
                toc.add(chapter)
            } else {
                toc.lastOrNull()?.let {
                    it.end = it.end!! + bufferStart
                }
            }
        }
        return toc to wordCount
    }

    /**
     * 获取合适的目录规则
     */
    private fun getTocRule(content: String): TxtTocRule? {
        val rules = defaultTxtTocRules.filter { it.enable }.reversed()
        var maxNum = 1
        var tocRule: TxtTocRule? = null
        for (rule in rules) {
            val pattern = try {
                Regex(rule.rule, RegexOption.MULTILINE)
            } catch (e: IllegalArgumentException) {
                continue
            }
            var start = 0
            var num = 0
            for (matcher in pattern.findAll(content)) {
                if (start == 0 || matcher.range.first - start > 1000) {
                    num++
                    start = matcher.range.last + 1
                }
            }
            if (num >= maxNum) {
                maxNum = num
                tocRule = rule
            }
        }
        return tocRule
    }

    private fun charsetOf(name: String): Charset =
        runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)

    private fun Charset.decode(bytes: ByteArray, offset: Int, length: Int): String =
        String(bytes, offset, length, this)

    private fun Charset.decode(bytes: ByteArray): String = String(bytes, this)

    private fun Charset.encodeBytes(str: String): ByteArray = str.toByteArray(this)
}
