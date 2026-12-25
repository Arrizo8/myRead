package com.huqp.read.reader.pagination

import android.text.TextPaint

/**
 * 一页中的一行排版结果。
 *
 * @param text             行文本（已按宽度断行）
 * @param indentPx         行首缩进（仅段首行 > 0，值为 [TextPaginator] 的 2em）
 * @param justifySpacing   两端对齐时每个绘制单元间隙额外增加的像素；段末行 / 单单元行为 0
 * @param spaceBeforePx    本行之前的段距（仅同页内的段首行 > 0，渲染时直接使用）
 * @param isParagraphFirst 是否段首行（段距挂在段首行之前）
 * @param isParagraphLast  是否段末行（段末行不拉伸）
 * @param glyphStarts      每个绘制单元在 [text] 中的 UTF-16 起始下标（兼容代理对与组合附标）
 * @param glyphX           每个绘制单元的精确绘制 X 坐标（已含缩进、标点挤压与两端对齐）
 */
data class PageLine(
    val text: String,
    val indentPx: Float,
    val justifySpacing: Float,
    val spaceBeforePx: Float,
    val isParagraphFirst: Boolean,
    val isParagraphLast: Boolean,
    val glyphStarts: IntArray,
    val glyphX: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PageLine) return false
        return text == other.text &&
            indentPx == other.indentPx &&
            justifySpacing == other.justifySpacing &&
            spaceBeforePx == other.spaceBeforePx &&
            isParagraphFirst == other.isParagraphFirst &&
            isParagraphLast == other.isParagraphLast &&
            glyphStarts.contentEquals(other.glyphStarts) &&
            glyphX.contentEquals(other.glyphX)
    }

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + indentPx.hashCode()
        result = 31 * result + justifySpacing.hashCode()
        result = 31 * result + spaceBeforePx.hashCode()
        result = 31 * result + isParagraphFirst.hashCode()
        result = 31 * result + isParagraphLast.hashCode()
        result = 31 * result + glyphStarts.contentHashCode()
        result = 31 * result + glyphX.contentHashCode()
        return result
    }
}

/** 一章中的一页 */
data class ReaderPage(
    val indexInChapter: Int,
    val lines: List<PageLine>,
    /**
     * 章标题的断行结果（仅章节第一页非空，正文顶部大标题，番茄同款）。
     * 断行在分页时完成，渲染直接使用，保证测量与绘制一致。
     */
    val titleLines: List<String> = emptyList(),
)

/**
 * 文本静态分页引擎（R1 核心）。
 *
 * 输入：章节段落 + 排版参数（字号已烘焙进 [TextPaint]，行高/段距/内容区尺寸单独传入）
 * 输出：List<[ReaderPage]>，每页为一组 [PageLine]。
 *
 * 排版规则：
 * - 测绘统一：按绘制单元（码点/字素）逐一测量并预计算 `glyphX`，消除 HarfBuzz `chws` 整行测量与逐字绘制的偏差
 * - 标点挤压与光学对齐：全角闭合标点居右靠齐、行首开启标点半角左移、连续标点半角压缩
 * - 两端对齐：非段末行按单元间隙均摊剩余宽度，使有效右边界严格贴齐 `contentWidthPx`
 * - 首行缩进 [indentEm] 个字符（em 宽度按「字」实测，随字号缩放）
 * - 段距：[paragraphSpacingPx]，仅在同一页内生效（跨页自动吞掉）
 * - 避头尾（禁则）：行首遇闭合标点或行尾遇开启标点时，从行尾向前回退推至下一行，不硬塞超宽
 */
class TextPaginator internal constructor(
    private val contentWidthPx: Int,
    private val contentHeightPx: Int,
    private val lineHeightPx: Float,
    paragraphSpacingPx: Float? = null,
    private val indentEm: Int = 2,
    private val letterSpacingEm: Float = 0f,
    private val titleLineHeightPx: Float = 0f,
    private val titleGapPx: Float = lineHeightPx,
    private val measureGlyph: (text: String, start: Int, end: Int) -> Float,
    private val titleBreaker: ((text: String, start: Int, end: Int, maxWidth: Float) -> Int)? = null,
    private val punctCompressible: ((cp: Int, rawWidth: Float, isOpening: Boolean) -> Boolean)? = null,
) {
    constructor(
        paint: TextPaint,
        contentWidthPx: Int,
        contentHeightPx: Int,
        lineHeightPx: Float,
        paragraphSpacingPx: Float? = null,
        indentEm: Int = 2,
        /** 字符间距（相对 em 字宽比例，默认 0；负值紧缩、正值加宽） */
        letterSpacingEm: Float = 0f,
        /** 章标题画笔（大号加粗）；为 null 时章节首页不画大标题 */
        titlePaint: TextPaint? = null,
        /** 章标题行高，默认 1.3 倍标题字号 */
        titleLineHeightPx: Float = (titlePaint?.textSize ?: 0f) * 1.3f,
        /** 章标题与正文之间的间距，默认一个正文行高 */
        titleGapPx: Float = lineHeightPx,
    ) : this(
        contentWidthPx = contentWidthPx,
        contentHeightPx = contentHeightPx,
        lineHeightPx = lineHeightPx,
        paragraphSpacingPx = paragraphSpacingPx,
        indentEm = indentEm,
        letterSpacingEm = letterSpacingEm,
        titleLineHeightPx = titleLineHeightPx,
        titleGapPx = titleGapPx,
        measureGlyph = { text, start, end -> paint.measureText(text, start, end) },
        titleBreaker = titlePaint?.let { tp ->
            { text, start, end, maxWidth -> tp.breakText(text, start, end, true, maxWidth, null) }
        },
        punctCompressible = paintPunctCompressible(paint),
    )

    /** 段距默认取 0.5 倍行高（适中） */
    private val paragraphSpacingPx = paragraphSpacingPx ?: lineHeightPx * 0.5f

    private val widthCache = HashMap<Int, Float>(256)
    private val emPx: Float = measureUnitWidth("字", 0, 1, '字'.code)
    private val letterSpacingPx: Float = letterSpacingEm * emPx

    fun paginate(paragraphs: List<String>, chapterTitle: String? = null): List<ReaderPage> {
        val allLines = mutableListOf<PageLine>()
        for (para in paragraphs) {
            if (para.isNotBlank()) allLines += breakParagraph(para.trim())
        }
        return assemblePages(allLines, breakTitle(chapterTitle))
    }

    /** 章标题断行：最多两行，超出截断补省略号 */
    private fun breakTitle(title: String?): List<String> {
        val breaker = titleBreaker ?: return emptyList()
        if (title.isNullOrBlank()) return emptyList()
        val t = title.trim()
        val lines = mutableListOf<String>()
        var start = 0
        while (start < t.length && lines.size < 2) {
            var count = breaker(t, start, t.length, contentWidthPx.toFloat())
            if (count <= 0) count = Character.charCount(Character.codePointAt(t, start))
            lines += t.substring(start, start + count)
            start += count
        }
        if (start < t.length && lines.isNotEmpty()) {
            lines[lines.lastIndex] = lines.last().dropLast(1) + "…"
        }
        return lines
    }

    /** 章标题块总高（行高 × 行数 + 与正文的间距） */
    private fun titleBlockHeight(titleLineCount: Int): Float =
        titleLineCount * titleLineHeightPx + titleGapPx

    private fun measureUnitWidth(text: String, start: Int, end: Int, leadCp: Int): Float {
        if (end - start == Character.charCount(leadCp)) {
            return widthCache.getOrPut(leadCp) { measureGlyph(text, start, end) }
        }
        return measureGlyph(text, start, end)
    }

    /** 单个段落按绘制单元贪心断行 + 避头尾回退 + 标点挤压与两端对齐 */
    private fun breakParagraph(paragraph: String): List<PageLine> {
        val len = paragraph.length
        // 预分配最大容量（实际 unitCount <= len）
        val unitStarts = IntArray(len)
        val unitEnds = IntArray(len)
        val unitCodePoints = IntArray(len)
        val unitRawWidths = FloatArray(len)
        var unitCount = 0

        var offset = 0
        while (offset < len) {
            val cp = Character.codePointAt(paragraph, offset)
            var endOffset = offset + Character.charCount(cp)
            while (endOffset < len) {
                val nextCp = Character.codePointAt(paragraph, endOffset)
                if (isCombiningAttachment(nextCp)) {
                    endOffset += Character.charCount(nextCp)
                } else {
                    break
                }
            }
            unitStarts[unitCount] = offset
            unitEnds[unitCount] = endOffset
            unitCodePoints[unitCount] = cp
            unitRawWidths[unitCount] = measureUnitWidth(paragraph, offset, endOffset, cp)
            unitCount++
            offset = endOffset
        }

        if (unitCount == 0) return emptyList()

        val fullWidthThreshold = emPx * FULL_WIDTH_RATIO

        fun isSingleCodePoint(idx: Int): Boolean {
            val cp = unitCodePoints[idx]
            return unitEnds[idx] - unitStarts[idx] == Character.charCount(cp)
        }

        fun isHalfWidthClosing(idx: Int): Boolean {
            if (!isSingleCodePoint(idx)) return false
            val cp = unitCodePoints[idx]
            val rawWidth = unitRawWidths[idx]
            return isCharIn(cp, HALF_WIDTH_CLOSING_PUNCT) &&
                rawWidth >= fullWidthThreshold &&
                (punctCompressible?.invoke(cp, rawWidth, false) ?: true)
        }

        fun isHalfWidthOpening(idx: Int): Boolean {
            if (!isSingleCodePoint(idx)) return false
            val cp = unitCodePoints[idx]
            val rawWidth = unitRawWidths[idx]
            return isCharIn(cp, HALF_WIDTH_OPENING_PUNCT) &&
                rawWidth >= fullWidthThreshold &&
                (punctCompressible?.invoke(cp, rawWidth, true) ?: true)
        }

        fun isLineStartForbidden(idx: Int): Boolean {
            if (!isSingleCodePoint(idx)) return false
            val cp = unitCodePoints[idx]
            return isCharIn(cp, HALF_WIDTH_CLOSING_PUNCT) || isCharIn(cp, EXTRA_LINE_START_FORBIDDEN)
        }

        fun isLineEndForbidden(idx: Int): Boolean {
            if (!isSingleCodePoint(idx)) return false
            val cp = unitCodePoints[idx]
            return isCharIn(cp, HALF_WIDTH_OPENING_PUNCT) || isCharIn(cp, EXTRA_LINE_END_FORBIDDEN)
        }

        fun isAsciiSpace(idx: Int): Boolean {
            if (!isSingleCodePoint(idx)) return false
            val cp = unitCodePoints[idx]
            return cp == ' '.code || cp == '\t'.code
        }

        fun isCompressedOpening(start: Int, end: Int, idx: Int): Boolean =
            isHalfWidthOpening(idx) &&
                (idx == start || isHalfWidthOpening(idx - 1) || isHalfWidthClosing(idx - 1))

        fun isCompressedClosing(start: Int, end: Int, idx: Int): Boolean =
            isHalfWidthClosing(idx) &&
                (idx == end - 1 || isHalfWidthClosing(idx + 1) || isHalfWidthOpening(idx + 1))

        fun drawOffsetX(start: Int, end: Int, idx: Int): Float =
            if (isCompressedOpening(start, end, idx)) -0.5f * unitRawWidths[idx] else 0f

        fun effAdvance(start: Int, end: Int, idx: Int): Float =
            if (isCompressedOpening(start, end, idx) || isCompressedClosing(start, end, idx)) {
                0.5f * unitRawWidths[idx]
            } else {
                unitRawWidths[idx]
            }

        /**
         * 单元 [idx] 与下一单元之间的基础字距：
         * - 行末最后一个单元右侧不加尾距；
         * - 负字距紧缩时跳过已半角挤压的标点对，避免连续标点碰撞，同时保证窄字符不反向重叠。
         */
        fun baseGapAfter(start: Int, end: Int, idx: Int): Float {
            if (idx >= end - 1 || letterSpacingPx == 0f) return 0f
            if (letterSpacingPx < 0f) {
                if (
                    isCompressedOpening(start, end, idx) ||
                    isCompressedClosing(start, end, idx) ||
                    isCompressedOpening(start, end, idx + 1) ||
                    isCompressedClosing(start, end, idx + 1)
                ) {
                    return 0f
                }
                return letterSpacingPx.coerceAtLeast(-unitRawWidths[idx] * 0.35f)
            }
            return letterSpacingPx
        }

        val lines = mutableListOf<PageLine>()
        var start = 0
        var first = true

        while (start < unitCount) {
            // 首行缩进随字距联动，保证段首第 1 字与续行第 3 字垂直对齐
            val indent = if (first) {
                (indentEm * (emPx + letterSpacingPx)).coerceIn(0f, contentWidthPx * 0.6f)
            } else {
                0f
            }
            val maxWidth = (contentWidthPx - indent).coerceAtLeast(1f)

            // 贪心向右扩展（兜底至少放 1 个绘制单元），O(1) 增量维护含标点挤压与字距的行宽
            var end = start + 1
            var width = effAdvance(start, end, start)
            while (end < unitCount) {
                var candidateWidth = width -
                    effAdvance(start, end, end - 1) +
                    effAdvance(start, end + 1, end - 1) +
                    baseGapAfter(start, end + 1, end - 1) +
                    effAdvance(start, end + 1, end)
                if (letterSpacingPx < 0f && end - 2 >= start) {
                    candidateWidth += baseGapAfter(start, end + 1, end - 2) -
                        baseGapAfter(start, end, end - 2)
                }
                if (candidateWidth <= maxWidth) {
                    width = candidateWidth
                    end++
                } else {
                    break
                }
            }

            // 非段末行执行避头尾回退（不硬塞超宽）
            val minEnd = (start + 1).coerceAtLeast(end - MAX_KINSOKU_BACKTRACK)
            var breakEnd = end
            if (end < unitCount) {
                var candidateEnd = end
                while (
                    candidateEnd > minEnd &&
                    (isLineStartForbidden(candidateEnd) || isLineEndForbidden(candidateEnd - 1))
                ) {
                    candidateEnd--
                }
                if (
                    candidateEnd < unitCount &&
                    !isLineStartForbidden(candidateEnd) &&
                    !isLineEndForbidden(candidateEnd - 1)
                ) {
                    breakEnd = candidateEnd
                }
            }

            // 断行处的行尾/行首 ASCII 空白处理
            var lineEnd = breakEnd
            var nextStart = breakEnd
            if (breakEnd < unitCount) {
                while (lineEnd > start + 1 && isAsciiSpace(lineEnd - 1)) {
                    lineEnd--
                }
                if (lineEnd < breakEnd && lineEnd > minEnd && isLineEndForbidden(lineEnd - 1)) {
                    lineEnd--
                    nextStart = lineEnd
                }
                while (nextStart < unitCount && isAsciiSpace(nextStart)) {
                    nextStart++
                }
            }

            val isLast = nextStart >= unitCount
            val count = lineEnd - start
            var totalNaturalWidth = 0f
            for (idx in start until lineEnd) {
                totalNaturalWidth += effAdvance(start, lineEnd, idx) + baseGapAfter(start, lineEnd, idx)
            }
            val spacing = if (!isLast && count > 1) {
                ((contentWidthPx - indent - totalNaturalWidth) / (count - 1)).coerceAtLeast(0f)
            } else {
                0f
            }

            val baseOffset = unitStarts[start]
            val lineText = paragraph.substring(baseOffset, unitEnds[lineEnd - 1])
            val glyphStarts = IntArray(count)
            val glyphX = FloatArray(count)
            var cursorX = indent
            for (k in 0 until count) {
                val idx = start + k
                glyphStarts[k] = unitStarts[idx] - baseOffset
                glyphX[k] = cursorX + drawOffsetX(start, lineEnd, idx)
                cursorX += effAdvance(start, lineEnd, idx) + baseGapAfter(start, lineEnd, idx) + spacing
            }

            lines += PageLine(
                text = lineText,
                indentPx = indent,
                justifySpacing = spacing,
                spaceBeforePx = 0f, // 段距在组页阶段回填
                isParagraphFirst = first,
                isParagraphLast = isLast,
                glyphStarts = glyphStarts,
                glyphX = glyphX,
            )

            start = nextStart
            first = false
        }

        return lines
    }

    /** 把整章行序列按页高切成页；首页预留章标题块高度 */
    private fun assemblePages(lines: List<PageLine>, titleLines: List<String>): List<ReaderPage> {
        val pages = mutableListOf<ReaderPage>()
        val current = mutableListOf<PageLine>()
        var usedHeight = 0f
        // 首页可用高度：有章标题时先扣掉标题块
        var pageCapacity = contentHeightPx -
            if (titleLines.isNotEmpty()) titleBlockHeight(titleLines.size) else 0f

        fun flush() {
            // 空章也要保证首页存在（章标题得画出来）
            if (current.isNotEmpty() || (pages.isEmpty() && titleLines.isNotEmpty())) {
                pages += ReaderPage(
                    indexInChapter = pages.size,
                    lines = current.toList(),
                    titleLines = if (pages.isEmpty()) titleLines else emptyList(),
                )
                current.clear()
                usedHeight = 0f
                pageCapacity = contentHeightPx.toFloat()
            }
        }

        for (line in lines) {
            // 段首行先尝试补段距；补不下就直接换页（段距不跨页悬挂）
            var toPlace = line
            if (current.isNotEmpty() && line.isParagraphFirst) {
                if (usedHeight + paragraphSpacingPx + lineHeightPx > pageCapacity) {
                    flush()
                } else {
                    usedHeight += paragraphSpacingPx
                    toPlace = line.copy(spaceBeforePx = paragraphSpacingPx)
                }
            }
            if (current.isNotEmpty() && usedHeight + lineHeightPx > pageCapacity) flush()
            current += toPlace
            usedHeight += lineHeightPx
        }
        flush()
        return pages
    }

    companion object {
        /** 闭合类全角标点：行首禁则 + 字形墨迹居左（允许右半角压缩） */
        private const val HALF_WIDTH_CLOSING_PUNCT = "，。！？；：、）】》」』”’"

        /** 开启类全角标点：行尾禁则 + 字形墨迹居右（允许左半角左移压缩） */
        private const val HALF_WIDTH_OPENING_PUNCT = "（【《「『“‘"

        /** 其余行首禁则标点（不做半角压缩） */
        private const val EXTRA_LINE_START_FORBIDDEN = "…—·％,.!?;:)]}%"

        /** 其余行尾禁则标点（不做半角压缩） */
        private const val EXTRA_LINE_END_FORBIDDEN = "([{"

        /** 全角标点判定阈值：原宽至少达到 em 的 85% 才启用半角压缩 */
        private const val FULL_WIDTH_RATIO = 0.85f

        /** 避头尾最大向前回退单元数，避免全标点极端段落过度拉稀 */
        private const val MAX_KINSOKU_BACKTRACK = 4

        private fun paintPunctCompressible(
            paint: TextPaint,
        ): (cp: Int, rawWidth: Float, isOpening: Boolean) -> Boolean {
            val rect = android.graphics.Rect()
            val cache = HashMap<Int, Boolean>(32)
            return { cp, rawWidth, isOpening ->
                cache.getOrPut(cp) {
                    val s = cp.toChar().toString()
                    paint.getTextBounds(s, 0, 1, rect)
                    if (isOpening) {
                        rect.left >= rawWidth * 0.45f
                    } else {
                        rect.right > 0 && rect.right <= rawWidth * 0.55f
                    }
                }
            }
        }

        private fun isCharIn(cp: Int, table: String): Boolean {
            if (cp > Char.MAX_VALUE.code) return false
            return table.indexOf(cp.toChar()) >= 0
        }

        private fun isCombiningAttachment(cp: Int): Boolean {
            if (cp in 0xFE00..0xFE0F) return true
            val type = Character.getType(cp)
            return type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
        }
    }
}
