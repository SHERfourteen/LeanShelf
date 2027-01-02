// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val BatteryCornerRatio = 0.22f

internal fun batteryCornerRadius(height: Float): Float = height * BatteryCornerRatio

internal fun batteryFillWidth(width: Float, percent: Int?): Float {
    val pct = percent ?: return 0f
    return width * pct.coerceIn(0, 100) / 100f
}

internal fun batteryLabelTextSize(
    charCount: Int,
    width: Float,
    height: Float,
    measureFn: (Float) -> Float,
): Float {
    var textSize = height * if (charCount >= 3) 0.56f else 0.68f
    val maxWidth = width * 0.80f
    while (textSize > 1f && measureFn(textSize) > maxWidth) {
        textSize -= 0.5f
    }
    return textSize.coerceAtLeast(1f)
}

internal fun Context.batteryPercentOrNull(): Int? {
    val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    return ((level * 100f) / scale).toInt().coerceIn(0, 100)
}

@Composable
internal fun ImmersiveStatusBadge(
    text: String,
    batteryPercent: Int?,
    textColor: Color,
    modifier: Modifier = Modifier,
    paperColor: Color,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text,
            color = textColor.copy(alpha = 0.85f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
        BatteryGlyph(
            percent = batteryPercent,
            color = textColor,
            paperColor = paperColor,
            modifier = Modifier.size(width = 24.dp, height = 14.dp),
        )
    }
}

@Composable
private fun BatteryGlyph(
    percent: Int?,
    color: Color,
    paperColor: Color,
    modifier: Modifier = Modifier,
) {
    // Solid rounded trough with slightly square 0.22H corners, left-to-right fill,
    // and a two-pass inverted numeral so it reads on both dark and light paper.
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val radius = batteryCornerRadius(h)
        val roundRectPath = Path().apply {
            addRoundRect(RoundRect(Rect(0f, 0f, w, h), CornerRadius(radius, radius)))
        }
        drawRoundRect(
            color = color.copy(alpha = 0.26f),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(radius, radius),
        )
        val fillWidth = batteryFillWidth(w, percent)
        if (percent != null && fillWidth > 0f) {
            clipPath(roundRectPath) {
                drawRect(
                    color = color,
                    topLeft = Offset.Zero,
                    size = Size(fillWidth, h),
                )
            }
        }
        if (percent != null) {
            val label = percent.coerceIn(0, 100).toString()
            val paint = Paint().apply {
                isAntiAlias = true
                typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Typeface.create(Typeface.DEFAULT, 900, false)
                } else {
                    Typeface.DEFAULT_BOLD
                }
                textAlign = Paint.Align.CENTER
            }
            val textSize = batteryLabelTextSize(label.length, w, h) { proposed ->
                paint.textSize = proposed
                paint.measureText(label)
            }
            paint.textSize = textSize
            val baseline = h / 2f - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2f
            val nativeCanvas = drawContext.canvas.nativeCanvas
            paint.color = color.copy(alpha = 1f).toArgb()
            nativeCanvas.drawText(label, w / 2f, baseline, paint)
            if (fillWidth > 0f) {
                nativeCanvas.save()
                nativeCanvas.clipRect(0f, 0f, fillWidth, h)
                paint.color = paperColor.copy(alpha = 1f).toArgb()
                nativeCanvas.drawText(label, w / 2f, baseline, paint)
                nativeCanvas.restore()
            }
        }
    }
}
