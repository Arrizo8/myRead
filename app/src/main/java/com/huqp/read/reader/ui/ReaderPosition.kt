package com.huqp.read.reader.ui

import kotlin.math.roundToInt

internal fun resolveReaderPageIndex(pageIndex: Int, pageCount: Int, jumpToEnd: Boolean): Int? {
    if (pageCount <= 0) return null
    return if (jumpToEnd) pageCount - 1 else pageIndex.coerceIn(0, pageCount - 1)
}

internal fun readerProgressFraction(
    chapterIndex: Int,
    pageIndex: Int,
    pageCount: Int?,
    chapterCount: Int,
): Float? {
    if (pageCount == null || pageIndex !in 0 until pageCount) return null
    if (chapterIndex !in 0 until chapterCount) return null
    return (chapterIndex + (pageIndex + 1f) / pageCount) / chapterCount
}

/**
 * 计算阅读器页脚左下角展示的「全书页码 / 全书总页数」（1-based）。
 *
 * - 本地书在全书精确分页表 [exactOffsets] 就绪后，直接返回精确全书页码；
 * - 在线书或本地书全书统计完成前，根据总章数 [chapterCount] 与已分页章节页数样本
 *   [knownChapterPageCounts] 实时推算全书页码，保证章内及相邻跨章翻页严格 +1 连续、总页数一致。
 */
internal fun resolveGlobalBookPage(
    chapterIndex: Int,
    pageIndex: Int,
    chapterCount: Int,
    exactOffsets: IntArray?,
    knownChapterPageCounts: Map<Int, Int>,
): Pair<Int, Int>? {
    if (chapterCount <= 0 || chapterIndex !in 0 until chapterCount || pageIndex < 0) return null

    if (exactOffsets != null && exactOffsets.size == chapterCount + 1) {
        val total = exactOffsets.last()
        val chapterPages = exactOffsets[chapterIndex + 1] - exactOffsets[chapterIndex]
        if (total > 0 && chapterPages > 0 && pageIndex < chapterPages) {
            val global = (exactOffsets[chapterIndex] + pageIndex + 1).coerceIn(1, total)
            return global to total
        }
    }

    val currentPages = knownChapterPageCounts[chapterIndex] ?: return null
    if (currentPages <= 0 || pageIndex >= currentPages) return null

    var knownTotalSum = 0
    var knownTotalCount = 0
    var knownBeforeSum = 0
    var knownBeforeCount = 0
    for ((idx, count) in knownChapterPageCounts) {
        if (idx !in 0 until chapterCount || count <= 0) continue
        knownTotalSum += count
        knownTotalCount++
        if (idx < chapterIndex) {
            knownBeforeSum += count
            knownBeforeCount++
        }
    }
    if (knownTotalCount == 0) return null

    val avgPages = (knownTotalSum.toFloat() / knownTotalCount).coerceAtLeast(1f)
    val unknownTotal = chapterCount - knownTotalCount
    val totalPages = (knownTotalSum + (unknownTotal * avgPages).roundToInt()).coerceAtLeast(1)

    val unknownBefore = chapterIndex - knownBeforeCount
    val offsetBefore = knownBeforeSum + (unknownBefore * avgPages).roundToInt()
    val globalPage = (offsetBefore + pageIndex + 1).coerceIn(1, totalPages)
    return globalPage to totalPages
}
