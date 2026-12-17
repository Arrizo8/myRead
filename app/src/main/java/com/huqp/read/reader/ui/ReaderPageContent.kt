package com.huqp.read.reader.ui

import android.graphics.Paint
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.huqp.read.reader.pagination.ReaderPage

/**
 * 正文页渲染器：把 [ReaderPage] 的行集合按预计算坐标绘制到 Canvas。
 *
 * 按绘制单元使用 `TextPaginator` 预计算的 `glyphStarts` 与 `glyphX`（已包含首行缩进、
 * 标点半角压缩及两端对齐），直接调用 `native.drawText(text, start, end, ...)` 绘制，
 * 保证渲染位置与分页测量 100% 一致，消除 HarfBuzz 上下文 `chws` 挤压造成的测绘偏差。
 *
 * 章节首页额外在正文顶部绘制大号加粗的章标题（[ReaderPage.titleLines]，
 * 番茄同款）；断行已在分页时算好，这里直接使用。
 *
 * @param paint 已与分页时完全一致的 TextPaint（字号/字体/颜色），否则测量与渲染会对不上
 * @param titlePaint 章标题画笔，必须与分页时传入分页器的一致
 */
@Composable
fun ReaderPageContent(
    page: ReaderPage,
    paint: TextPaint,
    lineHeightPx: Float,
    modifier: Modifier = Modifier,
    titlePaint: TextPaint? = null,
    titleLineHeightPx: Float = 0f,
    titleGapPx: Float = 0f,
) {
    Canvas(modifier = modifier) {
        val fm: Paint.FontMetrics = paint.fontMetrics
        val titleFm = titlePaint?.fontMetrics
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            var y = 0f

            // 章标题（仅章节第一页）
            if (page.titleLines.isNotEmpty() && titlePaint != null && titleFm != null) {
                for (titleLine in page.titleLines) {
                    val baseline = y +
                        (titleLineHeightPx - (titleFm.descent - titleFm.ascent)) / 2f -
                        titleFm.ascent
                    native.drawText(titleLine, 0f, baseline, titlePaint)
                    y += titleLineHeightPx
                }
                y += titleGapPx
            }

            for (line in page.lines) {
                y += line.spaceBeforePx
                // 行框内垂直居中
                val baseline = y + (lineHeightPx - (fm.descent - fm.ascent)) / 2f - fm.ascent
                val text = line.text
                val starts = line.glyphStarts
                val xs = line.glyphX
                val count = starts.size
                for (i in 0 until count) {
                    val start = starts[i]
                    val end = if (i + 1 < count) starts[i + 1] else text.length
                    native.drawText(text, start, end, xs[i], baseline, paint)
                }
                y += lineHeightPx
            }
        }
    }
}
