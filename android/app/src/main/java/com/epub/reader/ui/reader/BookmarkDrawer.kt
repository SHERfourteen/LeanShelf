// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookmarkDto
import com.zhongbai233.epub.reader.ui.theme.AccentBlue

/** 书签侧边栏 — 与目录抽屉对称的另一侧横滑列表 */
@Composable
fun BookmarkDrawerContent(
    bookmarks: List<BookmarkDto>,
    chapters: List<String>,
    currentChapter: Int,
    bookmarked: Boolean,
    onToggleCurrentBookmark: () -> Unit,
    onNavigateToBookmark: (Int, Int) -> Unit,
    onRemoveBookmark: (Int) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = I18n.version

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                I18n.t("annotations.bookmarks"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(onClick = onToggleCurrentBookmark) {
                Icon(
                    if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    contentDescription = I18n.t("annotations.add_bookmark"),
                    tint = if (bookmarked) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider()

        if (bookmarks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = 48.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    I18n.t("annotations.no_bookmarks"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(bookmarks.sortedBy { it.chapter }, key = { it.chapter }) { bm ->
                val isCurrent = bm.chapter == currentChapter
                val chTitle = chapters.getOrElse(bm.chapter) { "Chapter ${bm.chapter + 1}" }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToBookmark(bm.chapter, bm.block) },
                    color = if (isCurrent) {
                        AccentBlue.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = AccentBlue,
                                    shape = MaterialTheme.shapes.extraSmall,
                                ) {}
                            }
                            Spacer(Modifier.width(12.dp))
                        }
                        Icon(
                            Icons.Default.Bookmark,
                            contentDescription = null,
                            tint = Color(0xFFFF9800),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = chTitle,
                                fontSize = 14.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) AccentBlue else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = I18n.tf1("annotations.chapter", (bm.chapter + 1).toString()),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = { onRemoveBookmark(bm.chapter) }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = I18n.t("annotations.remove"),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
    }
}
