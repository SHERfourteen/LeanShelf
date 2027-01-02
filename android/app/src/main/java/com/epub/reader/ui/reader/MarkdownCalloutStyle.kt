// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

/** Obsidian callout accent palette; unknown kinds fall back to note blue. */
internal fun calloutAccentHex(kind: String?): String = when (kind?.trim()?.lowercase()) {
    "tip", "hint", "important" -> "#2EAD6E"
    "success", "check", "done" -> "#2EAD6E"
    "abstract", "summary", "tldr", "info" -> "#0FA3B1"
    "todo" -> "#4A90E2"
    "question", "help", "faq" -> "#C98A12"
    "warning", "caution", "attention" -> "#D9820B"
    "failure", "fail", "missing", "danger", "error" -> "#D94848"
    "bug" -> "#D94848"
    "example" -> "#8E5CC7"
    "quote", "cite" -> "#8A9099"
    else -> "#3B82C4"
}
