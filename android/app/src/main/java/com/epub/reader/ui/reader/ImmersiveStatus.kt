// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
) {
    val subtleColor = textColor.copy(alpha = 0.58f)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text,
            color = subtleColor,
            fontSize = 11.sp,
            maxLines = 1,
        )
        BatteryGlyph(
            percent = batteryPercent,
            color = subtleColor,
            modifier = Modifier.size(width = 21.dp, height = 10.dp),
        )
    }
}

@Composable
private fun BatteryGlyph(
    percent: Int?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // Symmetric Xiaomi-style rounded battery: mirror end caps on both sides,
    // centered rounded body outline and fill growing symmetrically from center.
    Canvas(modifier = modifier) {
        val strokeWidth = 1.15.dp.toPx()
        val capWidth = 1.3.dp.toPx()
        val gap = 0.9.dp.toPx()
        val bodyLeft = capWidth + gap
        val bodyRight = size.width - bodyLeft
        val bodyWidth = bodyRight - bodyLeft
        val bodyHeight = size.height
        val corner = androidx.compose.ui.geometry.CornerRadius(2.1.dp.toPx(), 2.1.dp.toPx())
        val capCorner = androidx.compose.ui.geometry.CornerRadius(0.6.dp.toPx(), 0.6.dp.toPx())
        val capTop = bodyHeight * 0.28f
        val capHeight = bodyHeight * 0.44f
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, capTop),
            size = Size(capWidth, capHeight),
            cornerRadius = capCorner,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width - capWidth, capTop),
            size = Size(capWidth, capHeight),
            cornerRadius = capCorner,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyLeft, 0f),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = corner,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidth),
        )
        val innerWidth = (bodyWidth - strokeWidth * 2f).coerceAtLeast(0f)
        val innerHeight = (bodyHeight - strokeWidth * 2f).coerceAtLeast(0f)
        val fillWidth = innerWidth * ((percent ?: 0).coerceIn(0, 100) / 100f)
        if (fillWidth > 0.2f && innerHeight > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(bodyLeft + (bodyWidth - fillWidth) / 2f, strokeWidth),
                size = Size(fillWidth, innerHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
            )
        }
    }
}
