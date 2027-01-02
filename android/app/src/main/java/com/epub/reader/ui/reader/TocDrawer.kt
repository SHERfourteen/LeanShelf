// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.TocEntryDto
import com.zhongbai233.epub.reader.ui.theme.AccentBlue
import kotlinx.coroutines.launch

/** Split a leading chapter number ("第12章 ...", "Chapter 3 ...", "12. ...") from the title. */
internal fun splitChapterPrefix(title: String): Pair<String, String> {
    val cnNumerals = "\u4E00\u4E8C\u4E09\u56DB\u4E94\u516D\u4E03\u516B\u4E5D\u5341\u767E"
    val match = Regex("^(\u7B2C\\s*[0-9" + cnNumerals + "]+\\s*\u7AE0|Chapter\\s+\\d+|\\d+[.\u3001])\\s*(.+)$", RegexOption.IGNORE_CASE)
        .matchEntire(title.trim())
    return if (match != null) match.groupValues[1] to match.groupValues[2].trim()
    else "" to title.trim()
}

/**
 * 目录侧边栏 — 阅读地图布局：书籍上下文、连续进度轨、书签圆点与 H2 引导线。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocDrawerContent(
    toc: List<TocEntryDto>,
    currentChapter: Int,
    chapterProgress: List<Float> = emptyList(),
    language: String,
    onSelectChapter: (Int, Int?) -> Unit,
    bookTitle: String = "",
    coverData: ByteArray? = null,
    bookmarkedChapters: Set<Int> = emptySet(),
    chapterLengths: List<Int> = emptyList(),
) {
    @Suppress("UNUSED_VARIABLE")
    val langVersion = I18n.version

    val chapterEntries = toc.filter { it.level < 2 }
    val chapterCount = chapterEntries.size.coerceAtLeast(1)
    val currentIndex = toc.indexOfFirst { it.chapterIndex == currentChapter && it.level < 2 }
        .takeIf { it >= 0 } ?: toc.indexOfFirst { it.chapterIndex == currentChapter }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(currentChapter) {
        listState.animateScrollToItem(currentIndex)
    }

    // Weight chapter progress by character length: a 3-line preface and a 50k-word
    // finale must not contribute equally to overall reading progress.
    val weights = (0 until chapterCount).map { i -> chapterLengths.getOrElse(i) { 1 }.coerceAtLeast(1).toLong() }
    val totalWeight = weights.sum().coerceAtLeast(1L)
    val overallFraction = (0 until chapterCount).sumOf { i ->
        val frac = chapterProgress.getOrElse(i) { 0f }.coerceIn(0f, 1f)
        (frac * weights[i]).toDouble()
    }.toFloat() / totalWeight
    val currentFrac = chapterProgress.getOrElse(currentChapter) {
        if (currentChapter > 0) 1f else 0f
    }.coerceIn(0f, 1f)
    val coverBitmap = remember(coverData) {
        coverData?.let { bytes ->
            runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                I18n.t("toc.title"),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { scope.launch { listState.animateScrollToItem(currentIndex) } }
                    .semantics { contentDescription = I18n.t("toc.locate_current") },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = I18n.tf1("ui.chapter", (currentChapter + 1).toString()),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentBlue,
                        maxLines = 1,
                    )
                }
            }
        }

        if (bookTitle.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(width = 28.dp, height = 38.dp).clip(RoundedCornerShape(4.dp)).background(AccentBlue),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (coverBitmap != null) {
                            Image(bitmap = coverBitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(bookTitle.first().toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bookTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = I18n.tf2("toc.summary", chapterCount.toString(), "${(overallFraction * 100).roundToInt()}%"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(top = 8.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )

        Box(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier.align(Alignment.TopStart)
                    .padding(start = 6.dp, top = 8.dp, bottom = 8.dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                if (overallFraction > 0f) {
                    Box(
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(overallFraction.coerceIn(0f, 1f))
                            .background(AccentBlue),
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(toc) { entry ->
                    val chapterIdx = entry.chapterIndex
                    val isSubsection = entry.level >= 2
                    val isSelected = !isSubsection && chapterIdx == currentChapter
                    val frac = chapterProgress.getOrElse(chapterIdx) {
                        if (chapterIdx < currentChapter) 1f else 0f
                    }.coerceIn(0f, 1f)

                    if (isSubsection) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 1.dp, bottom = 1.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectChapter(chapterIdx, entry.block) }
                                .heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(1.dp).height(24.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "↳ " + entry.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectChapter(chapterIdx, null) }
                                .background(if (isSelected) AccentBlue.copy(alpha = 0.10f) else Color.Transparent),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isSelected) {
                                    Box(Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(AccentBlue))
                                    Spacer(Modifier.width(8.dp))
                                }
                                val (prefix, rest) = splitChapterPrefix(entry.title)
                                if (prefix.isNotEmpty()) {
                                    Text(
                                        text = prefix,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(7.dp))
                                }
                                Text(
                                    text = if (prefix.isNotEmpty()) rest else entry.title,
                                    fontSize = 16.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) AccentBlue else if (frac >= 0.999f) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (chapterIdx in bookmarkedChapters) {
                                    Spacer(Modifier.width(6.dp))
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFF9800)))
                                }
                                if (isSelected) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentBlue.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = "${(frac * 100).roundToInt()}%",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentBlue,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
                                        .height(2.dp).clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                ) {
                                    if (frac > 0f) {
                                        Box(
                                            modifier = Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0f, 1f)).background(AccentBlue),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
