// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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

@Composable
fun GeneratedBookCover(
    title: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val palette = generatedCoverPalettes[coverPaletteIndex(title)]
    Box(modifier = modifier.background(palette.background)) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(if (compact) 3.dp else 5.dp)
                .background(Color.Black.copy(alpha = 0.2f)),
        )
        Box(
            Modifier
                .padding(start = if (compact) 3.dp else 5.dp)
                .fillMaxHeight()
                .width(1.dp)
                .background(palette.foreground.copy(alpha = 0.18f)),
        )
        if (compact) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(
                    text = title.trim().take(1),
                    color = palette.foreground,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 14.dp, top = 16.dp, end = 12.dp, bottom = 12.dp),
            ) {
                Box(
                    Modifier
                        .width(24.dp)
                        .height(2.dp)
                        .background(palette.foreground.copy(alpha = 0.7f)),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = title,
                    color = palette.foreground,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
