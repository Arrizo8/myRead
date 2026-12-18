package io.legado.app.data.entities

/** 书源页使用的在架在线书籍，按当前书源地址归类。 */
data class ShelfBookRef(
    val bookUrl: String,
    val sourceUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
)
