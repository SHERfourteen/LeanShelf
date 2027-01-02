package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownCalloutStyleTest {
    @Test fun calloutKindsMapToObsidianPaletteWithFallback() {
        assertEquals("#3B82C4", calloutAccentHex("note"))
        assertEquals("#3B82C4", calloutAccentHex("NOTE"))
        assertEquals("#3B82C4", calloutAccentHex("unknown-kind"))
        assertEquals("#3B82C4", calloutAccentHex(null))
        assertEquals("#2EAD6E", calloutAccentHex("tip"))
        assertEquals("#D9820B", calloutAccentHex("warning"))
        assertEquals("#D94848", calloutAccentHex("danger"))
        assertEquals("#C98A12", calloutAccentHex("question"))
    }
}
