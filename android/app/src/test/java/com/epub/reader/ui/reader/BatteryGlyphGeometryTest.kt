package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryGlyphGeometryTest {
    @Test fun cornerRadiusIs022TimesHeight() {
        val radius = batteryCornerRadius(14f)
        assertEquals(14f * 0.22f, radius, 1e-5f)
        val ratio = radius / 14f
        assertTrue(ratio >= 0.2f && ratio <= 0.25f)
        assertTrue(ratio < 0.44f)
        assertEquals(0.22f, BatteryCornerRatio, 1e-6f)
    }

    @Test fun fillWidthFollowsLeftSidePercentageAndClamps() {
        assertEquals(0f, batteryFillWidth(24f, null), 1e-5f)
        assertEquals(0f, batteryFillWidth(24f, 0), 1e-5f)
        assertEquals(24f * 0.35f, batteryFillWidth(24f, 35), 1e-5f)
        assertEquals(24f, batteryFillWidth(24f, 100), 1e-5f)
        assertEquals(0f, batteryFillWidth(24f, -20), 1e-5f)
        assertEquals(24f, batteryFillWidth(24f, 140), 1e-5f)
    }

    @Test fun labelTextSizeShrinksThreeDigitsAndFitsMaxWidth() {
        val w = 24f
        val h = 14f
        // Simulated glyph advance: proportional to font size and digit count.
        val measurer = { chars: Int -> { size: Float -> size * 0.62f * chars } }
        val size2 = batteryLabelTextSize(2, w, h, measurer(2))
        val size3 = batteryLabelTextSize(3, w, h, measurer(3))
        assertTrue(size3 <= size2)
        assertTrue(3 * size3 * 0.62f <= w * 0.80f + 1e-3f)
        assertTrue(2 * size2 * 0.62f <= w * 0.80f + 1e-3f)
        // Narrow glyphs keep the base caps (0.68H for 1-2 digits, 0.56H for 100).
        assertEquals(h * 0.68f, batteryLabelTextSize(2, w, h) { it * 0.4f }, 1e-4f)
        assertEquals(h * 0.56f, batteryLabelTextSize(3, w, h) { it * 0.4f }, 1e-4f)
        // Extremely wide measurements never loop into negative sizes.
        assertTrue(batteryLabelTextSize(3, w, h) { Float.MAX_VALUE } >= 1f)
    }
}
