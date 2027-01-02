// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CoverPalette(val background: Color, val foreground: Color)

private val generatedCoverPalettes = listOf(
    CoverPalette(Color(0xFF283593), Color(0xFFF5EFE6)),
    CoverPalette(Color(0xFF2E4B3C), Color(0xFFF3EFE4)),
    CoverPalette(Color(0xFF6B4F3A), Color(0xFFFAF0DC)),
    CoverPalette(Color(0xFF6B2D3B), Color(0xFFF8ECE8)),
    CoverPalette(Color(0xFF4A3B63), Color(0xFFF2EEF8)),
    CoverPalette(Color(0xFF1F5A5E), Color(0xFFF0F5F4)),
)

internal fun coverTitleFontSp(coverWidthDp: Float, titleLength: Int): Float {
    val base = (coverWidthDp * 0.175f).coerceIn(17f, 26f)
    return if (titleLength > 24) (base * 0.88f).coerceAtLeast(16f) else base
}

@Composable
fun GeneratedBookCover(
    title: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val palette = generatedCoverPalettes[coverPaletteIndex(title)]
    BoxWithConstraints(modifier = modifier.background(palette.background)) {
        val spineWidth = if (compact) 3.dp else 6.dp
        Box(
            Modifier
                .fillMaxHeight()
                .width(spineWidth)
                .background(Color.Black.copy(alpha = 0.22f)),
        )
        Box(
            Modifier
                .padding(start = spineWidth)
                .fillMaxHeight()
                .width(1.dp)
                .background(palette.foreground.copy(alpha = 0.2f)),
        )
        if (compact) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val compactFontSp = (this@BoxWithConstraints.maxWidth.value * 0.36f).coerceIn(14f, 22f)
                Text(
                    text = title.trim().take(1),
                    color = palette.foreground,
                    fontWeight = FontWeight.Bold,
                    fontSize = compactFontSp.sp,
                    maxLines = 1,
                )
            }
        } else {
            val titleFontSp = coverTitleFontSp(maxWidth.value, title.length)
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, top = 16.dp, end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Box(
                        Modifier
                            .width(28.dp)
                            .height(3.dp)
                            .background(palette.foreground.copy(alpha = 0.85f)),
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(palette.foreground.copy(alpha = 0.22f)),
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = title,
                        color = palette.foreground,
                        fontWeight = FontWeight.Bold,
                        fontSize = titleFontSp.sp,
                        lineHeight = (titleFontSp * 1.28f).sp,
                        textAlign = TextAlign.Left,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(palette.foreground.copy(alpha = 0.35f)),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.42f)
                            .height(2.dp)
                            .background(palette.foreground.copy(alpha = 0.6f)),
                    )
                }
            }
        }
    }
}
