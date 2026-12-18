package com.huqp.read.source

import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.data.entities.ShelfBookRef
import io.legado.app.model.SourceCheck
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceListModelTest {
    private fun source(path: String, enabled: Boolean, ms: Long) = BookSourceSummary(
        bookSourceUrl = "https://example.test/$path",
        bookSourceName = "同名书源",
        bookSourceGroup = null,
        bookSourceType = 0,
        enabled = enabled,
        respondTime = ms,
    )

    private fun book(id: Int, source: BookSourceSummary) =
        ShelfBookRef("https://books.test/$id", source.bookSourceUrl, "书$id", "作者", null)

    private val pending = source("pending", true, 0)
    private val failed = source("failed", false, 180_300)
    private val valid = source("valid", true, 120)
    private val unchecked = source("unchecked", false, -1)
    private val disabled = source("disabled", false, 120)
    private val sources = listOf(pending, failed, valid, unchecked, disabled)
    private val states = listOf(
        SourceCheck.State(failed.bookSourceUrl, ok = false),
        SourceCheck.State(valid.bookSourceUrl, ok = true),
        SourceCheck.State(unchecked.bookSourceUrl, ok = null),
        SourceCheck.State(disabled.bookSourceUrl, ok = true),
    ).associateBy { it.sourceUrl }

    @Test
    fun inUseTracksCurrentSourceUrlEvenWhenDisabledAndInvalid() {
        val original = book(1, failed)
        val otherChannel = book(2, source("comic", true, 50).copy(bookSourceType = 1))
        val before = listOf(original, otherChannel).groupBy { it.sourceUrl } +
            (valid.bookSourceUrl to emptyList<ShelfBookRef>())
        val inUse = sources.inUse(before)
        assertEquals(listOf(failed), inUse)
        val filters = SourceFilters(enabled = false, check = CheckFilter.Invalid)
        assertEquals(listOf(failed), inUse.forDisplay(filters, SourceOrder.Default, before, states))
        assertEquals(1, SourceFilterCounts(inUse, states, filters).matching)

        val switched = original.copy(sourceUrl = valid.bookSourceUrl, bookUrl = "https://new.test/1")
        val after = listOf(switched, otherChannel).groupBy { it.sourceUrl }
        assertEquals(listOf(valid), sources.inUse(after))
        assertEquals(emptyList<BookSourceSummary>(), sources.inUse(emptyMap()))
    }

    @Test
    fun filterCountsAndDisplayedSourcesAgreeForEveryCombination() {
        val expectedByCheck = mapOf(
            CheckFilter.Valid to listOf(valid, disabled),
            CheckFilter.Invalid to listOf(failed),
            CheckFilter.Pending to listOf(pending, unchecked),
        )
        for (enabled in listOf(null, true, false)) {
            val scope = sources.filter { enabled == null || it.enabled == enabled }
            for (check in listOf<CheckFilter?>(null) + CheckFilter.entries) {
                val filters = SourceFilters(enabled, check)
                val counts = SourceFilterCounts(sources, states, filters)
                assertEquals(5, counts.all)
                assertEquals(2, counts.enabled)
                assertEquals(3, counts.disabled)
                for ((result, matches) in expectedByCheck) {
                    assertEquals("$filters / $result", matches.count { it in scope }, counts[result])
                }
                val expected = if (check == null) scope else expectedByCheck.getValue(check).filter { it in scope }
                val shown = sources.forDisplay(filters, SourceOrder.Default, emptyMap(), states)
                assertEquals(filters.toString(), expected, shown)
                assertEquals(filters.toString(), expected.size, counts.matching)
            }
        }
    }

    @Test
    fun shelfOrderIsStableForEqualUsageAndKeepsUnusedSources() {
        val books = listOf(book(1, failed), book(2, valid), book(3, disabled), book(4, valid))
            .groupBy { it.sourceUrl }
        val sorted = sources.forDisplay(SourceFilters(), SourceOrder.Shelf, books, states)
        assertEquals(listOf(valid, failed, disabled, pending, unchecked), sorted)
        assertEquals(sources, sources.forDisplay(SourceFilters(), SourceOrder.Default, books, states))
    }

    @Test
    fun responseOrderKeepsTiesStableAndPutsUnknownTimesLast() {
        val sorted = sources.forDisplay(SourceFilters(), SourceOrder.Response, emptyMap(), states)
        assertEquals(listOf(valid, disabled, failed, pending, unchecked), sorted)
    }

    @Test
    fun emptyScopeHasNoMatchesOrCountsEvenWithRecordedChecks() {
        val filters = SourceFilters(check = CheckFilter.Pending)
        val counts = SourceFilterCounts(emptyList(), states, filters)
        assertEquals(0, counts.all)
        assertEquals(0, counts.enabled)
        assertEquals(0, counts.disabled)
        assertEquals(0, counts.matching)
        CheckFilter.entries.forEach { assertEquals(0, counts[it]) }
        val empty = emptyList<BookSourceSummary>()
        SourceOrder.entries.forEach { assertEquals(empty, empty.forDisplay(filters, it, emptyMap(), states)) }
    }
}
