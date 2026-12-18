package com.huqp.read.source

import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.data.entities.ShelfBookRef
import io.legado.app.model.SourceCheck

internal enum class SourceOrder(val label: String) {
    Default("默认排序"),
    Shelf("在架本数从多到少"),
    Response("响应时间从短到长"),
}

internal enum class CheckFilter(val label: String, val ok: Boolean?) {
    Valid("可用", true),
    Invalid("失效", false),
    Pending("待校验", null),
}

/** 启用与校验相互独立。未选择校验条件与只看待校验书源是两种不同的状态。 */
internal data class SourceFilters(
    val enabled: Boolean? = null,
    val check: CheckFilter? = null,
) {
    val active: Boolean get() = enabled != null || check != null

    fun matches(source: BookSourceSummary, state: SourceCheck.State?): Boolean =
        (enabled == null || enabled == source.enabled) && (check == null || check.ok == state?.ok)
}

/** 在「全部 / 在用」对应的集合上计算，启用条件只影响下一行的校验统计。 */
internal class SourceFilterCounts(
    sources: List<BookSourceSummary>,
    states: Map<String, SourceCheck.State>,
    filters: SourceFilters,
) {
    val all = sources.size
    val enabled = sources.count { it.enabled }
    val disabled = all - enabled
    private val checks = IntArray(CheckFilter.entries.size)
    val matching: Int

    init {
        for (source in sources) {
            if (filters.enabled != null && filters.enabled != source.enabled) continue
            val check = when (states[source.bookSourceUrl]?.ok) {
                true -> CheckFilter.Valid
                false -> CheckFilter.Invalid
                null -> CheckFilter.Pending
            }
            checks[check.ordinal]++
        }
        matching = filters.check?.let { get(it) } ?: checks.sum()
    }

    operator fun get(filter: CheckFilter): Int = checks[filter.ordinal]
}

internal fun List<BookSourceSummary>.inUse(
    booksBySource: Map<String, List<ShelfBookRef>>,
): List<BookSourceSummary> = filter { !booksBySource[it.bookSourceUrl].isNullOrEmpty() }

internal fun List<BookSourceSummary>.forDisplay(
    filters: SourceFilters,
    order: SourceOrder,
    booksBySource: Map<String, List<ShelfBookRef>>,
    states: Map<String, SourceCheck.State>,
): List<BookSourceSummary> {
    val matching = if (!filters.active) this else filter { filters.matches(it, states[it.bookSourceUrl]) }
    return when (order) {
        SourceOrder.Default -> matching
        SourceOrder.Shelf -> matching.sortedByDescending { booksBySource[it.bookSourceUrl].orEmpty().size }
        // 引擎把失败源的耗时加上惩罚值；没有有效耗时的源不应该排到最前面。
        SourceOrder.Response -> matching.sortedBy { it.respondTime.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE }
    }
}
