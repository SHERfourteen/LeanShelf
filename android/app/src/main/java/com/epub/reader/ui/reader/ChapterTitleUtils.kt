package com.zhongbai233.epub.reader.ui.reader

import com.zhongbai233.epub.reader.model.Chapter
import com.zhongbai233.epub.reader.model.ContentBlock

internal fun nativeTitleLineBreaks(title: String): List<Int> {
    val iterator = android.icu.text.BreakIterator.getLineInstance(android.icu.util.ULocale("zh@lb=strict"))
    iterator.setText(title)
    val offsets = mutableListOf<Int>()
    var offset = iterator.first()
    while (offset != android.icu.text.BreakIterator.DONE) {
        offsets.add(offset)
        offset = iterator.next()
    }
    return offsets
}

internal fun breakTitleIntoLines(
    title: String, contentWidthPx: Float, titleFontSizeSp: Float, spToPx: Float,
    lineBreaks: (String) -> List<Int> = ::nativeTitleLineBreaks
): String {
    // 使用 1.1f 倍宽作为字符估算，防止极端字体时一行的字被挤到下一行
    val charWidth = titleFontSizeSp * spToPx * 1.1f
    val charsPerLine = (contentWidthPx / charWidth).toInt().coerceAtLeast(4)
    if (title.length <= charsPerLine) return title
    val boundaries = lineBreaks(title)
    val sb = StringBuilder()
    var start = 0
    while (start < title.length) {
        val limit = (start + charsPerLine).coerceAtMost(title.length)
        val end = if (limit == title.length) title.length else
            boundaries.lastOrNull { it > start && it <= limit }
                ?: boundaries.firstOrNull { it > start }
                ?: title.length
        if (sb.isNotEmpty() && sb.last() != '\n' && title[start] != '\n') sb.append('\n')
        sb.append(title, start, end)
        start = end
    }
    return sb.toString()
}

internal fun shouldRenderChapterTitle(chapter: Chapter): Boolean {
    val first = chapter.blocks.firstOrNull() as? ContentBlock.Heading ?: return true
    val headingText = first.spans.joinToString("") { it.text }.filterNot { it.isWhitespace() }
    val chapterText = chapter.title.filterNot { it.isWhitespace() }
    if (headingText.isBlank() || chapterText.isBlank()) return true
    // A parser fallback is navigation metadata; the EPUB's own heading is the visible title.
    // Keep every content block and its index intact for bookmarks and synchronized positions.
    if (Regex("^第\\s*\\d+\\s*章$").matches(chapterText)) return false
    return headingText != chapterText
}
