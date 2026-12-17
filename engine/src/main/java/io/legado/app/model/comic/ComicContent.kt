package io.legado.app.model.comic

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.utils.NetworkUtils

/**
 * 漫画（图片书）单页。
 *
 * [url] 保留书源原文（可能带 `,{"headers":{...}}` 选项，见 [AnalyzeUrl.paramPattern]）；
 * [localPath] 为已下载到本地的缓存文件绝对路径，null = 尚未落盘。
 */
data class ComicPage(
    val url: String,
    val localPath: String? = null,
)

/**
 * 一章漫画：页序与书源返回顺序一致。
 */
data class ComicChapter(
    val index: Int,
    val title: String,
    val pages: List<ComicPage>,
)

/**
 * 漫画正文 → 图片地址列表。
 *
 * 书源正文对图片书有三种常见形态，按优先级解析：
 * 1. `<img src="...">` / `data-src` 懒加载标签（主流网页源）；
 * 2. 每行一个裸 URL（JSON 数组规则经 `getString` 以 `\n` 串联后的形态）；
 * 3. 整串就是 JSON（数组 / `{data:[...]}`），需要再扫一遍。
 *
 * 注意 [io.legado.app.utils.HtmlFormatter.formatKeepImg] 会给每行补全角空格缩进，
 * 因此所有候选都要按「空白 + 全角空格 + 引号逗号」做一次 trim。
 */
object ComicContentParser {

    /** 单章最多接受的图片数，防止异常规则把整站图片抓进来 */
    private const val MAX_PAGES = 200

    private val imgTag = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val srcAttr = Regex(
        """\b(data-src|data-original|data-lazy-src|data-echo|data-url|src)\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val lazyAttrs = setOf("data-src", "data-original", "data-lazy-src", "data-echo", "data-url")
    private val schemeLike = Regex("""^(?:https?:)?//""", RegexOption.IGNORE_CASE)
    private val imageExt = Regex(
        """\.(jpe?g|png|webp|gif|bmp|avif)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE,
    )
    /** 行内夹带 JSON 选项时（`url,{"headers":...}`）只取逗号前的地址 */
    private val jsonOptionPrefix = Regex("""\s*,\s*(?=\{)""")

    fun parse(raw: String?, chapterUrl: String): List<String> {
        val text = raw?.takeIf { it.isNotBlank() } ?: return emptyList()
        val candidates = urlsInImgTags(text)
            .ifEmpty { urlsInLines(text) }
            .ifEmpty { urlsInJson(text) }
        val result = LinkedHashSet<String>()
        for (candidate in candidates) {
            val cleaned = clean(candidate) ?: continue
            result.add(absolutize(chapterUrl, cleaned))
            if (result.size >= MAX_PAGES) break
        }
        return result.toList()
    }

    // ---- 形态一：<img> 标签 ----

    private fun urlsInImgTags(text: String): List<String> {
        val result = ArrayList<String>()
        imgTag.findAll(text).forEach { tag ->
            val attrs = srcAttr.findAll(tag.value).toList()
            // 懒加载站点常把占位图放在 src，真实地址在 data-*；优先取 data-* 再退 src
            val preferred = attrs.firstOrNull { it.groupValues[1].lowercase() in lazyAttrs }
            val chosen = listOfNotNull(preferred, attrs.lastOrNull())
                .map { it.groupValues[2].trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("data:", true) }
            if (chosen != null) result.add(chosen)
        }
        return result
    }

    // ---- 形态二：每行一个地址 ----

    /**
     * 引擎取正文时会把换行统一压成空格（`HtmlFormatter` 的处理），
     * 所以一行里可能并排多个地址（`"　　a.png 　　b.png"`），必须再按空白切一次。
     * 纯单地址行（含 `url,{"headers":...}` 这类带空格选项的）保持原样。
     */
    private fun urlsInLines(text: String): List<String> {
        val result = ArrayList<String>()
        text.split('\n').forEach { line ->
            val tokens = line.split(' ', '\t', '　', '\u00A0', '\r')
                .filter { it.isNotBlank() }
            val candidates = if (tokens.size > 1) tokens else listOf(line)
            for (candidate in candidates) {
                val trimmed = clean(candidate) ?: continue
                if (trimmed.startsWith("javascript:", true)) continue
                if (isUrlLike(trimmed)) result.add(trimmed)
            }
        }
        return result
    }

    // ---- 形态三：整串 JSON ----

    private fun urlsInJson(text: String): List<String> {
        val trimmed = text.trim()
        if (!trimmed.startsWith("[") && !trimmed.startsWith("{")) return emptyList()
        val root = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return emptyList()
        val result = ArrayList<String>()
        fun walk(element: JsonElement?) {
            when {
                element == null || element.isJsonNull -> Unit
                element.isJsonArray -> element.asJsonArray.forEach { walk(it) }
                element.isJsonObject -> element.asJsonObject.entrySet()
                    .filter { (key, _) ->
                        val k = key.lowercase()
                        k.contains("src") || k.contains("url") || k.contains("img") || k.contains("pic")
                    }
                    .forEach { (_, value) -> walk(value) }
                element.isJsonPrimitive && element.asJsonPrimitive.isString -> {
                    val value = element.asJsonPrimitive.asString.trim()
                    if (isUrlLike(value)) result.add(value)
                }
            }
        }
        walk(root)
        return result
    }

    // ---- 归一化 ----

    /** 去掉缩进、引号、逗号、反斜杠等外壳；data: 内联图不参与下载 */
    private fun clean(raw: String): String? {
        val trimmed = raw.trim().trim('　', ' ', '"', '\'', ',', '\\', '[', ']', '(', ')')
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:", true)) return null
        return trimmed
    }

    private fun isUrlLike(value: String): Boolean {
        if (value.startsWith("javascript:", true)) return false
        if (schemeLike.containsMatchIn(value)) return true
        // 相对路径：必须带图片扩展名，避免把「本章完」之类的正文行当图片
        return value.startsWith("/") && imageExt.containsMatchIn(value)
    }

    /**
     * 相对地址绝对化，同时保留 `,{"headers":...}` 这类书源选项
     * （[io.legado.app.help.book.BookHelp.saveImage] 内部交给 AnalyzeUrl 解析）。
     */
    private fun absolutize(chapterUrl: String, raw: String): String {
        val match = jsonOptionPrefix.find(raw)
            ?: return NetworkUtils.getAbsoluteURL(chapterUrl, raw)
        val head = raw.substring(0, match.range.first)
        // 前瞻只匹配逗号，`{` 在 range 之后，原样拼回
        val tail = raw.substring(match.range.last + 1)
        return NetworkUtils.getAbsoluteURL(chapterUrl, head) + "," + tail
    }
}
