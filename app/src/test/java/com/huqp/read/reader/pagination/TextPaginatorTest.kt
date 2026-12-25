package com.huqp.read.reader.pagination

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPaginatorTest {
    private val em = 100f
    private val contentWidthPx = 1750 // 17.5em，接近截图中每行约 17.5 字的版面

    private fun notoLikeMeasure(text: String, start: Int, end: Int): Float {
        val slice = text.substring(start, end)
        return when (slice) {
            "." -> 32.3f
            " ", "\t" -> 25.9f
            else -> em
        }
    }

    private fun createPaginator(
        widthPx: Int = contentWidthPx,
        heightPx: Int = 10000,
        lineHeightPx: Float = 150f,
        measure: (String, Int, Int) -> Float = ::notoLikeMeasure,
    ): TextPaginator = TextPaginator(
        contentWidthPx = widthPx,
        contentHeightPx = heightPx,
        lineHeightPx = lineHeightPx,
        paragraphSpacingPx = 75f,
        indentEm = 2,
        measureGlyph = measure,
    )

    private fun effectiveRightEdge(
        line: PageLine,
        measure: (String, Int, Int) -> Float = ::notoLikeMeasure,
    ): Float {
        val lastIdx = line.glyphStarts.lastIndex
        val start = line.glyphStarts[lastIdx]
        val end = line.text.length
        val raw = measure(line.text, start, end)
        val unit = line.text.substring(start, end)
        val isHalfWidthClosing = unit.length == 1 &&
            unit[0] in "，。！？；：、）】》」』”’" &&
            raw >= em * 0.85f
        val effAdvance = if (isHalfWidthClosing) 0.5f * raw else raw
        return line.glyphX[lastIdx] + effAdvance
    }

    @Test
    fun screenshotParagraphsAlignRightEdgeAndPreserveText() {
        val paragraphs = listOf(
            "“外门首席弟子，亲传弟子，如此晋升路径，再加上我所做的一些准备，应该有不小概率成为“宗门圣种”，到了那一步，那份隐藏于这座遗迹中的“尊者传承”，也就该落到我的头上了。”殷曦红唇微抿，有着赤红瞳孔的眼眸中，浮现出炽热之色。",
            "她万里迢迢，自皇域而来，同时费尽无数心机做着谋划，就是为了这一份“尊者机缘”。",
            "若是能够得到，对她将会有着极大的裨益，未来成就宗师，也就会变得水到渠成，甚至...未来说不得还有一些概率，窥得尊者门径。",
            "那是超脱于神通宗师之上的境界，她若是有朝一日能够达此境界，那么母",
        )
        val paginator = createPaginator()
        val pages = paginator.paginate(paragraphs)
        val allLines = pages.flatMap { it.lines }
        assertTrue(allLines.isNotEmpty())

        // 拼接各段落行文本与原文完全一致（无丢字、无重复）
        val rebuiltParagraphs = mutableListOf<String>()
        val buf = StringBuilder()
        for (line in allLines) {
            if (line.isParagraphFirst) buf.clear()
            buf.append(line.text)
            if (line.isParagraphLast) rebuiltParagraphs += buf.toString()
        }
        assertEquals(paragraphs, rebuiltParagraphs)

        val closingPunct = "，。！？；：、）】》」』”’…—·％,.!?;:)]}%"
        val openingPunct = "（【《「『“‘([{"

        for (line in allLines) {
            // 合法单调递增的 glyphX 与 glyphStarts
            assertEquals(line.glyphStarts.size, line.glyphX.size)
            for (i in 1 until line.glyphStarts.size) {
                assertTrue(line.glyphStarts[i] > line.glyphStarts[i - 1])
                assertTrue(line.glyphX[i] > line.glyphX[i - 1])
            }
            // 所有字符的有效右边界不超出内容区
            val rightEdge = effectiveRightEdge(line)
            assertTrue("行超宽: '${line.text}' rightEdge=$rightEdge", rightEdge <= contentWidthPx + 0.05f)

            // 非段末行：右边界严格贴齐 + 避头尾成立
            if (!line.isParagraphLast) {
                if (line.glyphStarts.size > 1) {
                    assertEquals("未贴右边界: '${line.text}'", contentWidthPx.toFloat(), rightEdge, 0.05f)
                }
                assertFalse("行尾不能为开启标点: '${line.text}'", line.text.last() in openingPunct)
            }
            if (!line.isParagraphFirst) {
                assertFalse("行首不能为闭合标点: '${line.text}'", line.text.first() in closingPunct)
            }
        }
    }

    @Test
    fun consecutivePunctuationCompressionAndClosingRightEdge() {
        val paginator = createPaginator(widthPx = 600) // 6em
        // 首行缩进 2em，剩余 4em：甲(1) + 乙(1) + 丙(1) + ”(0.5) + ，(0.5) = 4.0em，刚好塞下
        val lines = paginator.paginate(listOf("甲乙丙”，丁戊己庚")).single().lines
        val first = lines[0]
        assertEquals("甲乙丙”，", first.text)
        assertEquals(0f, first.justifySpacing, 0.01f)
        // ” 在 ， 前被压缩为 0.5em，总推进 3.5em，落在 550，末尾 ， 再占 0.5em 正好贴齐 600
        assertEquals(500f, first.glyphX[3], 0.01f)
        assertEquals(550f, first.glyphX[4], 0.01f)
        assertEquals(600f, effectiveRightEdge(first), 0.05f)

        // 测试 ：“ 与 （“ 在行内挤压为半角
        val paginator2 = createPaginator(widthPx = 700) // 7em，不缩进用普通续行或段首
        val lines2 = TextPaginator(
            contentWidthPx = 700,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = ::notoLikeMeasure,
        ).paginate(listOf("道：“外（“内")).single().lines
        assertEquals(1, lines2.size)
        val line = lines2[0]
        // 道(1) + ：(0.5, 后接“) + “(0.5, x左移0.5) + 外(1) + （(1, 前是汉字) + “(0.5, x左移0.5) + 内(1)
        assertEquals(0f, line.glyphX[0], 0.01f)   // 道
        assertEquals(100f, line.glyphX[1], 0.01f) // ：(eff=50)
        assertEquals(100f, line.glyphX[2], 0.01f) // “ (cursor=150, drawOffset=-50 -> 100, eff=50 -> next=200)
        assertEquals(200f, line.glyphX[3], 0.01f) // 外
        assertEquals(300f, line.glyphX[4], 0.01f) // （ (cursor=300, eff=100 -> next=400)
        assertEquals(350f, line.glyphX[5], 0.01f) // “ (cursor=400, drawOffset=-50 -> 350, eff=50 -> next=450)
        assertEquals(450f, line.glyphX[6], 0.01f) // 内
    }

    @Test
    fun openingPunctAtLineStartShiftsLeftByHalfEm() {
        val paginator = createPaginator(widthPx = 600) // 6em
        // 段首缩进 2em，行首 “ 左移 0.5em，eff=0.5em，续行也能测试行首 “
        val lines = paginator.paginate(listOf("“一二三四“五六")).single().lines
        // 第一行：缩进 200，“ 左移到 150，占 50 -> 250，一(250->350)，二(350->450)，三(450->550)
        // 若加四(650 > 600)放不下，且四后是“（行尾禁则无关），所以第一行="“一二三"，续行="四“五六"
        assertEquals("“一二三", lines[0].text)
        assertEquals(200f - 50f, lines[0].glyphX[0], 0.01f)
        assertEquals(600f, effectiveRightEdge(lines[0]), 0.05f)

        // 让续行正好以 “ 开头（无缩进）
        val linesCont = TextPaginator(
            contentWidthPx = 400,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = ::notoLikeMeasure,
        ).paginate(listOf("一二三四“五六")).single().lines
        assertEquals("一二三四", linesCont[0].text)
        assertEquals("“五六", linesCont[1].text)
        assertEquals(-50f, linesCont[1].glyphX[0], 0.01f)
    }

    @Test
    fun kinsokuPreventsClosingAtStartAndOpeningAtEndAndTerminatesOnAllPunct() {
        val paginator = TextPaginator(
            contentWidthPx = 500, // 5em
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = ::notoLikeMeasure,
        )

        // 1. 连续闭合标点 。” 恰好跨行时，一起从上一行回退带到下一行或留在上行而不拆分超宽
        // “一二三四。”五 -> 一二三四(4) + 。(0.5) + ”(0.5) = 5em，如果前面多一字：
        // 甲一二三四。”五 -> 贪心 5em 塞下 甲一二三四。(4+0.5=4.5, 但加 ” 变 5? 实际 甲一二三四(5) 后下一位是 。”)
        val closingLines = paginator.paginate(listOf("甲一二三四。”五")).single().lines
        assertTrue(closingLines.size >= 2)
        for (i in 1 until closingLines.size) {
            assertFalse("续行首不能是闭合标点: '${closingLines[i].text}'", closingLines[i].text.first() in "。”")
        }
        assertEquals(500f, effectiveRightEdge(closingLines[0]), 0.05f)

        // 2. 行尾遇开启标点 “ 推到下一行
        val openingLines = paginator.paginate(listOf("一二三四“五六")).single().lines
        assertEquals("一二三四", openingLines[0].text)
        assertEquals("“五六", openingLines[1].text)
        assertEquals(500f, effectiveRightEdge(openingLines[0]), 0.05f)

        // 3. 极端全标点段落正常终止，无空行，不超宽
        for (extreme in listOf("。".repeat(40), "“".repeat(40))) {
            val extremeLines = paginator.paginate(listOf(extreme)).flatMap { it.lines }
            assertTrue(extremeLines.isNotEmpty())
            assertEquals(extreme, extremeLines.joinToString("") { it.text })
            for (line in extremeLines) {
                assertTrue(line.text.isNotEmpty())
                assertTrue(effectiveRightEdge(line) <= 500f + 0.05f)
            }
        }
    }

    @Test
    fun specialInputsLastLineZeroSpacingSurrogatePairsAndHalfWidthFontFallback() {
        // 1. 段末行与单字符行 justifySpacing == 0f
        val singleCharPaginator = TextPaginator(
            contentWidthPx = 350,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 2, // 缩进 200，剩余 150 只够放 1 个 100px 汉字
            measureGlyph = ::notoLikeMeasure,
        )
        val singleLines = singleCharPaginator.paginate(listOf("甲乙")).single().lines
        assertEquals(2, singleLines.size)
        assertEquals("甲", singleLines[0].text)
        assertEquals(0f, singleLines[0].justifySpacing, 0.001f)
        assertEquals("乙", singleLines[1].text)
        assertTrue(singleLines[1].isParagraphLast)
        assertEquals(0f, singleLines[1].justifySpacing, 0.001f)

        // 2. 含代理对（emoji）不被拆成半个代理字符
        val emojiPaginator = TextPaginator(
            contentWidthPx = 400,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = ::notoLikeMeasure,
        )
        val emojiLines = emojiPaginator.paginate(listOf("测试😀对齐。")).single().lines
        val joined = emojiLines.joinToString("") { it.text }
        assertEquals("测试😀对齐。", joined)
        for (line in emojiLines) {
            for (i in line.text.indices) {
                val c = line.text[i]
                if (Character.isHighSurrogate(c)) {
                    assertTrue(i + 1 < line.text.length && Character.isLowSurrogate(line.text[i + 1]))
                }
                if (Character.isLowSurrogate(c)) {
                    assertTrue(i > 0 && Character.isHighSurrogate(line.text[i - 1]))
                }
            }
        }

        // 3. 半角字体兜底：若标点宽度 < 0.85 * emPx，则不触发半角压缩
        val halfWidthMeasure: (String, Int, Int) -> Float = { text, start, end ->
            val s = text.substring(start, end)
            if (s == "，" || s == "“") 50f else 100f
        }
        val fallbackLines = TextPaginator(
            contentWidthPx = 400,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = halfWidthMeasure,
        ).paginate(listOf("“甲，乙丙")).single().lines
        // 不压缩，“ 占 50 且不左移（glyphX[0] == 0），甲 100，， 50，乙 100，丙 100 => 刚好 400
        assertEquals(1, fallbackLines.size)
        assertEquals(0f, fallbackLines[0].glyphX[0], 0.01f)
        assertEquals(50f, fallbackLines[0].glyphX[1], 0.01f)
        assertEquals(150f, fallbackLines[0].glyphX[2], 0.01f)
        assertEquals(200f, fallbackLines[0].glyphX[3], 0.01f)
        assertEquals(300f, fallbackLines[0].glyphX[4], 0.01f)
    }

    @Test
    fun systemFontMixedPunctuationBoundsRespectsCompressibility() {
        // 模拟部分 Android 系统字体：
        // - 引号 “ ” 为 Roboto 比例宽度 38f
        // - 问号 ？ 为全角居中（width=100f，但 punctCompressible 返回 false）
        // - 逗号 ， 与句号 。 为左半角全角（width=100f，punctCompressible 返回 true）
        val systemMeasure: (String, Int, Int) -> Float = { text, start, end ->
            when (text.substring(start, end)) {
                "“", "”" -> 38f
                else -> 100f
            }
        }
        val systemCompressible: (Int, Float, Boolean) -> Boolean = { cp, _, _ ->
            cp == '，'.code || cp == '。'.code
        }
        val paginator = TextPaginator(
            contentWidthPx = 500,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            measureGlyph = systemMeasure,
            punctCompressible = systemCompressible,
        )

        // 第一行验证：行首 “ 不左移，且 ？ 不压缩（若误压缩会导致 ？。 重叠或超宽）
        // “ (38) + 谁 (100) + ？ (100) + ” (38) + ， (100/2? 后面是甲，非末位且不接标点，所以 100) + 甲 (100) = 476 <= 500
        // 若再加 乙(100) 超宽。注意此处 甲 后换行，所以 ， 在行中不压缩，甲 右边界贴齐 500
        val lines = paginator.paginate(listOf("“谁？”甲，乙丙丁戊。己庚")).single().lines
        assertTrue(lines.size >= 2)
        // 行首比例引号 “ 不得左移为负数
        assertEquals(0f, lines[0].glyphX[0], 0.01f)
        // 问号 ？ 全角居中不被压缩，推进满 100 -> ” 在 38 + 100 + 100 + 2*spacing 处（肯定 >= 238f，不与 ？ 重叠）
        val questionIdx = lines[0].text.indexOf('？')
        val closeQuoteIdx = lines[0].text.indexOf('”')
        assertTrue(lines[0].glyphX[closeQuoteIdx] >= lines[0].glyphX[questionIdx] + 100f - 0.01f)

        // 第二组：验证行尾为 ， 或 。 时仍正常半角压缩，行尾为 ？ 时不压缩（全角占位 100）
        val lines2 = paginator.paginate(listOf("一二三四？五六七八，九十")).single().lines
        // 一二三四？ 共 500，恰好 5 个全角且 ？ 不压缩 -> 第一行 "一二三四？"，justifySpacing == 0
        assertEquals("一二三四？", lines2[0].text)
        assertEquals(0f, lines2[0].justifySpacing, 0.01f)
        assertEquals(400f, lines2[0].glyphX.last(), 0.01f)

        // 第二行 "五六七八，" -> 前4字 400 + 末位 ，(0.5*100=50) = 450，均摊 50 到 4 个间隙 (+12.5/gap)，末位 ， 落在 450，有效右边界贴 500
        assertEquals("五六七八，", lines2[1].text)
        assertEquals(50f / 4f, lines2[1].justifySpacing, 0.05f)
        assertEquals(450f, lines2[1].glyphX.last(), 0.05f)
        assertEquals(500f, effectiveRightEdge(lines2[1], systemMeasure), 0.05f)
    }

    @Test
    fun positiveAndNegativeLetterSpacingAlignsIndentRightEdgeAndLastLine() {
        // 正字距 +20%：em=100, letterSpacingPx=20, 首行缩进=2*(100+20)=240
        val widePaginator = TextPaginator(
            contentWidthPx = 700,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 2,
            letterSpacingEm = 0.20f,
            measureGlyph = ::notoLikeMeasure,
        )
        val wideLines = widePaginator.paginate(listOf("甲乙丙丁戊己庚辛壬")).single().lines
        assertTrue(wideLines.size >= 2)
        // 首行缩进严格等于 2 * (em + letterSpacingPx) = 240，与续行第 3 字自然列对齐
        assertEquals(240f, wideLines[0].indentPx, 0.01f)
        assertEquals(240f, wideLines[0].glyphX[0], 0.01f)
        // 非段末行右边界严格贴齐 700
        assertEquals(700f, effectiveRightEdge(wideLines[0]), 0.05f)
        // 段末行不拉伸 justifySpacing == 0，但相邻字保持 em + letterSpacingPx = 120 步进
        val lastLine = wideLines.last()
        assertTrue(lastLine.isParagraphLast)
        assertEquals(0f, lastLine.justifySpacing, 0.001f)
        if (lastLine.glyphX.size >= 2) {
            assertEquals(120f, lastLine.glyphX[1] - lastLine.glyphX[0], 0.01f)
        }

        // 负字距 -10%：em=100, letterSpacingPx=-10, 正常字步进 90；压缩标点对 ” ， 不再叠加负间距防重叠
        val tightPaginator = TextPaginator(
            contentWidthPx = 560,
            contentHeightPx = 10000,
            lineHeightPx = 150f,
            indentEm = 0,
            letterSpacingEm = -0.10f,
            measureGlyph = ::notoLikeMeasure,
        )
        val tightLine = tightPaginator.paginate(listOf("甲乙”，丙")).single().lines.single()
        assertEquals(0f, tightLine.glyphX[0], 0.01f)   // 甲
        assertEquals(90f, tightLine.glyphX[1], 0.01f)  // 乙 (100 - 10)
        // 乙(100) + ”(压缩0.5=50, 紧缩跳过负间距 -> 乙到”步进100) -> ” 落在 190
        assertEquals(190f, tightLine.glyphX[2], 0.01f)
        // ”(压缩0.5=50，跳过负间距) -> ，落在 240
        assertEquals(240f, tightLine.glyphX[3], 0.01f)
        // ，后接汉字「丙」不触发半角压缩，按 100 - 10 = 90 推进 -> 丙落在 330
        assertEquals(330f, tightLine.glyphX[4], 0.01f)
    }
}
