package com.huqp.read.source

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.BookCoverAuto
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.data.entities.ShelfBookRef

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceBooksSheet(
    sourceName: String,
    books: List<ShelfBookRef>,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = PagePadding, end = 12.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(42.dp).background(colors.accentSoft, AppShapes.Medium).padding(10.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = sourceName.ifBlank { "未命名书源" },
                    style = AppType.moduleTitle,
                    color = colors.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildAnnotatedString {
                        if (books.isEmpty()) {
                            append("书架上暂时没有使用此书源的书")
                        } else {
                            append("书架上有 ")
                            withStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.SemiBold)) {
                                append("${books.size} 本书")
                            }
                            append("使用此书源")
                        }
                    },
                    style = AppType.caption,
                    color = colors.secondaryText,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭书单",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(30.dp).background(colors.secondaryBackground, CircleShape).padding(6.dp),
                )
            }
        }
        if (books.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp),
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(books, key = { it.bookUrl }) { book ->
                    val title = book.title.ifBlank { "未命名书籍" }
                    val author = book.author.ifBlank { "佚名" }
                    Column(Modifier.semantics(mergeDescendants = true) {}) {
                        BookCoverAuto(
                            title = title,
                            author = author,
                            coverUrl = book.coverUrl,
                            modifier = Modifier.fillMaxWidth().aspectRatio(5f / 7f).clearAndSetSemantics {},
                        )
                        Text(
                            text = title,
                            style = AppType.shelfBookTitle,
                            color = colors.primaryText,
                            modifier = Modifier.padding(top = 8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = author,
                            style = AppType.shelfBookAuthor,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(top = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
