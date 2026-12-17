package com.huqp.read.source

import com.huqp.read.reader.model.ContentChannel

/**
 * 书源广场内置目录：完整对应 yuedu.miaogongzi.net/gx.html 一键导入页（2026-11-01 抓取核对）。
 * 条目名 / 标签 / 更新时间 / 数量标签与站点展示一致；url 取自站点「一键导入」深链
 * （yuedu://booksource/importonline?src=…）src 参数里的 JSON 直链，已逐条实测可下载。
 * 站点的推广位（B 站 / 流量卡 / 支付宝红包）不内置。
 */
data class SourceMarketEntry(
    val name: String,
    val tags: List<String> = emptyList(),
    val updated: String = "",
    val countLabel: String = "",
    val url: String,
    val channel: ContentChannel = ContentChannel.Novel,
)

/** 底部免责抽屉的分点条款 */
data class SourceDisclaimerSection(
    val title: String,
    val body: String,
)

object SourceMarketCatalog {

    /** 列表底部极简来源提示（与「免责声明」入口并排展示） */
    const val FOOTER_HINT = "书源整理自网络公开分享"

    /** 底部抽屉分点展示的免责说明 */
    val disclaimerSections: List<SourceDisclaimerSection> = listOf(
        SourceDisclaimerSection(
            title = "规则来源",
            body = "合集链接整理自书友公开分享，书源的维护状态、有效性及内容解析结果均由原规则作者负责。",
        ),
        SourceDisclaimerSection(
            title = "版权说明",
            body = "本应用仅提供本地解析与导入工具，不参与书源制作，亦不存储或托管任何内容。请支持正版书籍与作者。",
        ),
    )

    val entries: List<SourceMarketEntry> = listOf(
        SourceMarketEntry(
            name = "源仓库书源",
            updated = "2025年11月25日更新",
            countLabel = "463个",
            url = "https://shuyuan.nyasama.cc/cdn/5f626361539d546e6fa3a02b24598284.json",
        ),
        SourceMarketEntry(
            name = "XIU2精品书源",
            updated = "2026年8月更新",
            url = "https://gh.ns114.cc/github.com/XIU2/Yuedu/raw/refs/heads/master/shuyuan",
        ),
        SourceMarketEntry(
            name = "一程的书源合集",
            tags = listOf("通用", "精品"),
            updated = "2025年7月1日更新",
            countLabel = "81个",
            url = "https://cdn.mgz.la/shuyuan/250701%E6%9C%80%E5%90%8E%E4%B8%80%E7%89%88%E4%B8%80%E7%A8%8B.json",
        ),
        SourceMarketEntry(
            name = "漫画源·小寒",
            tags = listOf("漫画"),
            updated = "2024年12月19日更新",
            url = "https://shuyuan.nyasama.cc/shuyuan/c5dccfb4fea13577819b10e0a3a810ea.json",
            channel = ContentChannel.Comic,
        ),
        SourceMarketEntry(
            name = "明月照大江书源合集",
            updated = "2025年1月1日更新",
            url = "https://sy.nyasama.cc/shuyuan/469b68b8c8e7344eb38664d2fb1bdd17.json",
        ),
        SourceMarketEntry(
            name = "稳定书源合集",
            updated = "2026年8月更新",
            url = "https://shuyuan-api.yiove.com/import/book-source-collection/eaedccd4-1252-4962-a565-c7a342f95f90",
        ),
        SourceMarketEntry(
            name = "楠枫书源合集",
            updated = "2025年7更新",
            url = "https://shuyuan.nyasama.cc/shuyuan/f5b15e9641d164937061974cfefb675c.json",
        ),
        SourceMarketEntry(
            name = "关耳女频",
            tags = listOf("女频"),
            updated = "2025年2月3日更新",
            countLabel = "86个",
            url = "https://cdn.mgz.la/shuyuan/guaner25.02.03.txt",
        ),
        SourceMarketEntry(
            name = "破冰书源",
            tags = listOf("通用"),
            updated = "9月更新",
            countLabel = "128个书源",
            url = "https://legado.miaogongzi.org/%E9%98%85%E8%AF%BB%E4%B9%A6%E6%BA%90/sy.json",
        ),
        SourceMarketEntry(
            name = "黄凡凡书源（酷安：梧桐半死清霜后）",
            tags = listOf("通用"),
            updated = "9月更新",
            countLabel = "68个书源",
            url = "https://legado.miaogongzi.org/%E9%98%85%E8%AF%BB%E4%B9%A6%E6%BA%90/hff.json",
        ),
        SourceMarketEntry(
            name = "不世玄奇搜索引擎书源",
            url = "https://cdn.miaogongzi.cc/shuyuan/%E6%90%9C%E7%B4%A2%E5%BC%95%E6%93%8E%E9%80%9A%E7%94%A8.json",
        ),
    )
}
