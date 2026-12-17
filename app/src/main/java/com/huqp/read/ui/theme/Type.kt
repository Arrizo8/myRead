package com.huqp.read.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 字阶，对齐《风格定位》文档（px 直接映射为 sp/dp） */
object AppType {
    /** 页面大标题 30 / 600（微调字距，兼顾中文清晰度与苹果风紧凑感） */
    val largeTitle = TextStyle(
        fontSize = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
    )

    /** 模块标题 17 / 600 */
    val moduleTitle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)

    /** 分类 Tab 17 / 常规 */
    val tab = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal)

    /** 正文与列表主文字 15 / 400 */
    val body = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal)

    /** 分类名 15 / 600 */
    val bodyEmphasis = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

    /** 辅助说明与副标题 13 / 400 */
    val caption = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal)

    /** 小标签 / 状态徽标 11 / 500 */
    val badge = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)

    /** Tab Bar 标签 11 */
    val tabBarLabel = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)

    /** 书名 16 / 600 */
    val bookTitle = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
    )

    /** 书架网格书名 14 / 600 */
    val shelfBookTitle = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )

    /** 书架网格作者 12 / 400 */
    val shelfBookAuthor = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
    )

    /** 作者 13 / 400 */
    val bookAuthor = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
    )

    /** 编辑推荐大卡书名 24 / 600 */
    val heroBookTitle = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.SemiBold,
    )

    // ---- U10 · 阅读器 chrome 字阶（页眉页脚/工具栏/面板内文字） ----

    /** 阅读器页眉章节名 / 面板标签 13 */
    val readerChrome = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal)

    /** 阅读器页脚页码、时间 12 */
    val readerMeta = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal)

    /** 阅读器底部工具栏入口标签 10 */
    val readerTabLabel = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Normal)
}
