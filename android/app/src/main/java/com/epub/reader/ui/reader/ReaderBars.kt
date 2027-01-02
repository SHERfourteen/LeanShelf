// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.zhongbai233.epub.reader.i18n.I18n
import kotlinx.coroutines.launch

/** Horizontal, semi-transparent floating reader panel shown on a single page tap. */
@Composable
internal fun ReaderBottomPanel(
    chapterLabel: String,
    progressFraction: Float,
    readerNight: Boolean,
    onToggleDayNight: () -> Unit,
    onShowAnnotations: () -> Unit,
    onOpenCorrection: () -> Unit,
    onToggleSearch: () -> Unit,
    onShowStatistics: () -> Unit,
    onOpenSettings: () -> Unit,
    onSyncProgress: () -> Unit,
    syncingProgress: Boolean,
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
    moreMenuOpen: Boolean = false,
    onMoreMenuChange: (Boolean) -> Unit = {},
    bookmarked: Boolean = false,
    onShowBookmarks: () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth().widthIn(max = 560.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val frac = progressFraction.coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(chapterLabel, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${(frac * 100).roundToInt()}%", fontSize = 11.sp, maxLines = 1,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            }
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ReaderPanelItem(Modifier.weight(1f), if (readerNight) Icons.Default.LightMode else Icons.Default.DarkMode,
                    I18n.t(if (readerNight) "toolbar.light_mode" else "toolbar.dark_mode")) { onToggleDayNight() }
                ReaderPanelItem(Modifier.weight(1f), if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, I18n.t("annotations.bookmarks")) { onClosePanel(); onShowBookmarks() }
                ReaderPanelItem(Modifier.weight(1f), Icons.Default.Settings, I18n.t("settings.title")) { onClosePanel(); onOpenSettings() }
                Box(Modifier.weight(1f)) {
                    ReaderPanelItem(Modifier.fillMaxWidth(), Icons.Default.MoreHoriz, I18n.t("ui.more")) { onMoreMenuChange(true) }
                    DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { onMoreMenuChange(false) }) {
                        DropdownMenuItem(text = { Text(I18n.t(if (syncingProgress) "reader.syncing_progress" else "reader.sync_progress"), maxLines = 1) },
                            enabled = !syncingProgress, onClick = { onMoreMenuChange(false); onClosePanel(); onSyncProgress() })
                        DropdownMenuItem(text = { Text(I18n.t("reader.search_book"), maxLines = 1) }, onClick = { onMoreMenuChange(false); onClosePanel(); onToggleSearch() })
                        DropdownMenuItem(text = { Text(I18n.t("toolbar.stats"), maxLines = 1) }, onClick = { onMoreMenuChange(false); onClosePanel(); onShowStatistics() })
                        DropdownMenuItem(text = { Text(I18n.t("reader.correction"), maxLines = 1) }, onClick = { onMoreMenuChange(false); onClosePanel(); onOpenCorrection() })
                        DropdownMenuItem(text = { Text(I18n.t("annotations.title"), maxLines = 1) }, onClick = { onMoreMenuChange(false); onClosePanel(); onShowAnnotations() })
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPanelItem(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit) {
    Column(
        modifier.clickable(role = Role.Button, onClick = action).padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReaderReturnButton(point: com.zhongbai233.epub.reader.model.ReaderReturnPoint, expanded: Boolean, action: () -> Unit) {
    val detail = I18n.tf2("reader.return_position_detail", point.chapterTitle, point.pageLabel)
    val tooltip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(detail) } }, state = tooltip, enableUserInput = false) {
        Surface(shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), shadowElevation = 2.dp,
            modifier = Modifier.widthIn(max = 280.dp)
                .combinedClickable(role = Role.Button, onClick = action, onLongClickLabel = detail,
                    onLongClick = { scope.launch { tooltip.show() } })
                .semantics { paneTitle = I18n.t("reader.return_position") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Undo, I18n.t("reader.return_position"), Modifier.size(22.dp))
                }
                if (expanded) Column(Modifier.padding(end = 12.dp)) {
                    Text(point.chapterTitle, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(point.pageLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
