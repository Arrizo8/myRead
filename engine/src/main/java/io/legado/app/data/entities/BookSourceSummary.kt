package io.legado.app.data.entities

/** 书源管理列表的只读投影。 */
data class BookSourceSummary(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String?,
    val bookSourceType: Int,
    val enabled: Boolean,
    val respondTime: Long,
)
