// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import android.app.Activity
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.zhongbai233.epub.reader.model.*
import com.zhongbai233.epub.reader.viewmodel.ReaderAnnotations
import com.zhongbai233.epub.reader.viewmodel.ReaderSettings
import kotlinx.coroutines.delay

internal class ReaderMenuActions(
    val toc: () -> Unit,
    val bookmarks: () -> Unit,
    val search: () -> Unit,
    val statistics: () -> Unit,
    val sync: () -> Unit,
    val contribute: () -> Unit,
    val returnToPrevious: () -> Unit,
)

internal enum class ReaderPreferencePanel { Display, MoreSettings, Correction }

@Stable
internal class ReaderControls {
    var visible by mutableStateOf(false)
    var menuOpen by mutableStateOf(false)
    var panelGroup by mutableStateOf<ReaderPanelGroup?>(null)
    var interaction by mutableLongStateOf(0L)
    var touching by mutableStateOf(false)
    var panel by mutableStateOf<ReaderPreferencePanel?>(null)
    var introducing by mutableStateOf(false)
    val settingsVisible get() = panel != null

    fun covered(hostCovered: Boolean, selecting: Boolean, dialog: ReaderDialog?, correcting: Boolean): Boolean =
        hostCovered || selecting || dialog != null || correcting || menuOpen || panel != null || introducing

    fun toggle() { if (!settingsVisible) visible = !visible }

    companion object {
        val saver = androidx.compose.runtime.saveable.listSaver<ReaderControls, Any>(
            save = { listOf(it.panel?.name.orEmpty(), it.introducing) },
            restore = { values ->
                ReaderControls().apply {
                    panel = ReaderPreferencePanel.entries.firstOrNull { it.name == values[0] }
                    introducing = values[1] as Boolean
                    visible = settingsVisible
                }
            },
        )
    }
}

/** Short window after closing a drawer/sheet scrim suppresses residual swipe-tail taps from toggling the bottom panel. */
internal fun shouldSuppressPanelTapAfterOverlayClose(lastUncoverAtMs: Long, nowMs: Long, windowMs: Long = 350L): Boolean =
    lastUncoverAtMs > 0L && nowMs >= lastUncoverAtMs && nowMs - lastUncoverAtMs < windowMs

internal fun shouldKeepReaderControlsVisible(
    visible: Boolean, covered: Boolean, touching: Boolean, moreMenuOpen: Boolean,
): Boolean = visible && (covered || touching || moreMenuOpen)

@Composable
internal fun ReaderControls.Effects(
    firstContentVisible: Boolean, introductionRequested: Boolean, onIntroductionShown: () -> Unit,
    covered: Boolean, onPageVisibilityChange: (Boolean) -> Unit,
) {
    val showControls = visible
    // 沉浸式模式: 隐藏/显示系统栏
    val view = LocalView.current
    LaunchedEffect(showControls) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (!showControls) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val introForeground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val canIntroduce = introductionRequested && firstContentVisible && introForeground && !covered
    LaunchedEffect(canIntroduce) {
        if (canIntroduce) {
            visible = false
            introducing = true
        }
    }
    if (introducing) ReaderIntroductionSheet(
        onShown = onIntroductionShown,
        onDismiss = { introducing = false; visible = true },
    )
    SideEffect { onPageVisibilityChange(firstContentVisible && !introductionRequested && !covered) }
    LaunchedEffect(visible) {
        if (!visible) panelGroup = null
    }
    val keepVisible = shouldKeepReaderControlsVisible(visible, covered, touching, panelGroup != null)
    LaunchedEffect(visible, interaction, keepVisible) {
        if (visible && !keepVisible) {
            delay(4_000)
            visible = false
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun BoxScope.ReaderToolbars(
    controls: ReaderControls, menu: ReaderMenuActions, settings: ReaderSettings,
    annotations: ReaderAnnotations,
    book: EpubBook, currentChapter: Int, chapter: Chapter?, returnPoint: ReaderReturnPoint?,
    navigationPulse: Int, syncingProgress: Boolean, overallProgress: Float,
) {
    val showControls = controls.visible
    var returnExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(navigationPulse) {
        returnExpanded = navigationPulse > 0
        if (returnExpanded) {
            delay(3_000)
            returnExpanded = false
        }
    }
    // Bottom horizontal semi-transparent floating panel (shown on a single tap on the page)
    AnimatedVisibility(
        visible = showControls,
        enter = fadeIn(tween(150, easing = FastOutSlowInEasing)) + slideInVertically(tween(200)) { it / 2 },
        exit = fadeOut(tween(140)),
        modifier = Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
    ) {
        ReaderBottomPanel(
            chapterLabel = "${currentChapter + 1} / ${book.chapters.size}",
            progressFraction = overallProgress,
            readerNight = settings.readingDark,
            onToggleDayNight = settings::toggleReaderDayNight,
            onShowAnnotations = { annotations.panelVisible = true },
            onOpenCorrection = { controls.panel = ReaderPreferencePanel.Correction },
            onToggleSearch = menu.search,
            onShowStatistics = menu.statistics,
            onOpenSettings = { controls.panel = ReaderPreferencePanel.Display },
            onSyncProgress = menu.sync, syncingProgress = syncingProgress,
            onClosePanel = { controls.panelGroup = null; controls.visible = false },
            openGroup = controls.panelGroup,
            onOpenGroupChange = { controls.panelGroup = it },
            onOpenMoreSettings = { controls.panel = ReaderPreferencePanel.MoreSettings },
        )
    }
    AnimatedVisibility(visible = returnPoint != null && (showControls || returnExpanded),
        enter = fadeIn(tween(180)), exit = fadeOut(tween(140)),
        modifier = Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
            .padding(start = 16.dp, bottom = 16.dp)) {
        returnPoint?.let { point ->
            ReaderReturnButton(point, returnExpanded, menu.returnToPrevious)
        }
    }
}
