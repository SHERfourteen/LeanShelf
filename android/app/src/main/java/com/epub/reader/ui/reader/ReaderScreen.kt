// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.zhongbai233.epub.reader.csc.CscBlockCorrection
import com.zhongbai233.epub.reader.csc.reviewedCorrections
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.*
import com.zhongbai233.epub.reader.ui.theme.ReaderGeometry
import com.zhongbai233.epub.reader.viewmodel.ReaderAnnotations
import com.zhongbai233.epub.reader.viewmodel.ReaderCorrections
import com.zhongbai233.epub.reader.viewmodel.ReaderSettings
import com.zhongbai233.epub.reader.viewmodel.ReadingProgress
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.delay

@Composable
internal fun ReaderScreen(
    book: EpubBook,
    progress: ReadingProgress,
    settings: ReaderSettings,
    annotations: ReaderAnnotations,
    corrections: ReaderCorrections,
    menu: ReaderMenuActions,
    onChapterChange: (Int) -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onJumpToBlock: (Int, Int) -> Unit,
    syncingProgress: Boolean,
    hostCovered: Boolean,
    onPageVisibilityChange: (Boolean) -> Unit,
    reviewChapterIndices: Set<Int>,
    onOpenReviewPanel: (Int, String?) -> Unit,
    onInitialLayout: () -> Unit,
    onSelectionObserved: ReaderSelectionObserver?,
) {
    @Suppress("UNUSED_VARIABLE") val languageRevision = I18n.version
    val bookPath = progress.uri.orEmpty()
    // Derived reads keep a scroll-only charOffset change from invalidating this whole screen.
    val currentChapter by remember(progress) { derivedStateOf { progress.location.chapter } }
    val currentBlock by remember(progress) { derivedStateOf { progress.location.block } }
    val currentCharOffset by remember(progress) { derivedStateOf { progress.location.charOffset } }
    val navigationPulse = progress.navigationPulse
    var dialog by remember(bookPath, currentChapter) { mutableStateOf<ReaderDialog?>(null) }
    val publication = rememberPublication(bookPath)
    val displayBook = publication.styledBook(book, currentChapter)
    val presentations = publication.presentations
    val onLinkClick = publication.linkHandler(
        bookPath, book, currentChapter, reviewChapterIndices, onOpenReviewPanel, onJumpToChapter,
        showNote = { dialog = ReaderDialog.Footnote(it) },
        jumpToBlock = onJumpToBlock,
    )
    val appearance = rememberReaderAppearance(settings)
    val controls = rememberSaveable(bookPath, saver = ReaderControls.saver) { ReaderControls() }
    var lastOverlayCloseAtMs by remember { mutableLongStateOf(0L) }
    var prevCoveredForTapGuard by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val selection = remember(bookPath, focus) { ReaderSelection(focus) }
    val blockLayoutRegistry = selection.blockLayoutRegistry
    val textSelection = selection.textSelection
    if (onSelectionObserved != null) SideEffect {
        onSelectionObserved(blockLayoutRegistry, textSelection, textSelection?.let(selection::getSelectedText).orEmpty())
    }
    LaunchedEffect(selection, currentChapter) { selection.clearSelectionUi() }

    var firstContentVisible by remember(bookPath) { mutableStateOf(false) }
    var initialLayout by remember(bookPath) { mutableStateOf(false) }
    var contentPrepared by remember(bookPath,currentChapter,presentations[currentChapter],navigationPulse) { mutableStateOf(false) }
    val initialReadyCallback by rememberUpdatedState(onInitialLayout)
    LaunchedEffect(initialLayout, contentPrepared, presentations.containsKey(currentChapter)) {
        if (initialLayout && (book.chapters.isEmpty() || (currentChapter in presentations && contentPrepared))) {
            withFrameNanos { }
            withFrameNanos { }
            firstContentVisible = true
            initialReadyCallback()
        }
    }
    val chapter = displayBook.chapters.getOrNull(currentChapter)
    val cscMode = corrections.mode
    val cscCorrections = corrections.suggestions
    val savedCorrections = annotations.config?.corrections.orEmpty()
    val cscBlockCorrections = remember(cscCorrections, savedCorrections) {
        reviewedCorrections(cscCorrections, savedCorrections)
    }
    var cscPopupCorrection by remember(bookPath, currentChapter, cscMode) { mutableStateOf<CscBlockCorrection?>(null) }
    var cscPopupPosition by remember { mutableStateOf(Offset.Zero) }
    val showCorrection: (CscBlockCorrection, Offset) -> Unit = { correction, position ->
        val root = selection.rootLayoutCoords
        val source = blockLayoutRegistry[correction.blockIndex]?.coordinates
        cscPopupPosition = if (root?.isAttached == true && source?.isAttached == true) {
            root.localPositionOf(source, position)
        } else position
        cscPopupCorrection = correction
    }
    val handleTextTapped: () -> Unit = {
        when (decideReaderContentTap(
            selection.textSelection != null,
            selection.selectionMenuVisible,
            controls.settingsVisible,
            cscPopupCorrection != null,
            shouldSuppressPanelTapAfterOverlayClose(lastOverlayCloseAtMs, android.os.SystemClock.uptimeMillis()),
        )) {
            ReaderTapAction.ClearSelection -> selection.clearSelectionUi()
            ReaderTapAction.TogglePanel -> controls.toggle()
            ReaderTapAction.DoNothing -> Unit
        }
    }
    val covered = controls.covered(
        hostCovered, selection.selectionMenuVisible || textSelection != null, dialog, cscPopupCorrection != null,
    )
    LaunchedEffect(covered, prevCoveredForTapGuard) {
        if (prevCoveredForTapGuard && !covered) {
            lastOverlayCloseAtMs = android.os.SystemClock.uptimeMillis()
        }
        prevCoveredForTapGuard = covered
    }
    controls.Effects(
        firstContentVisible, !settings.readerIntroductionSeen, settings::markReaderIntroductionShown,
        covered, onPageVisibilityChange,
    )
    val ttsCurrentBlock = -1
    val highlights = annotations.config?.highlights.orEmpty()
    val showImmersiveStatus = settings.showImmersiveStatus
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val statusBarHeightDp = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val tocOnRight = settings.tocSide == "right"
    val sysGestureLeftPx = WindowInsets.systemGestures.getLeft(density, layoutDirection)
    val sysGestureRightPx = WindowInsets.systemGestures.getRight(density, layoutDirection)
    val batteryPercent = if (showImmersiveStatus) LocalView.current.context.batteryPercentOrNull() else null
    fun immersiveStatusText() = SimpleDateFormat("HH:mm", I18n.locale).format(Date())
    var bookmarkSnackText by remember { mutableStateOf<String?>(null) }
    var contentAtTop by remember { mutableStateOf(true) }
    val toggleBookmarkAtChapter: () -> Unit = {
        annotations.toggleBookmark(currentChapter)
        bookmarkSnackText =
            if (!annotations.bookmarked(currentChapter)) I18n.t("annotations.bookmark_added")
            else I18n.t("annotations.bookmark_removed")
    }
    LaunchedEffect(bookmarkSnackText) {
        if (bookmarkSnackText != null) {
            delay(1200)
            bookmarkSnackText = null
        }
    }

    CompositionLocalProvider(LocalTextToolbar provides selection.customTextToolbar) {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(appearance.paper)
                    .onGloballyPositioned { selection.rootLayoutCoords = it; initialLayout = true }
                    .pointerInput(Unit) {
                        // Observe without consuming: page turns, selection and buttons
                        // retain their own gesture handling. Never hide mid-gesture.
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                controls.touching = event.changes.any { it.pressed }
                                if (event.changes.any { it.pressed != it.previousPressed }) {
                                    controls.interaction++
                                }
                            }
                        }
                    }
                    .pointerInput(selection, textSelection) {
                        detectTapGestures {
                            if (textSelection != null) {
                                selection.clearSelectionUi()
                            }
                        }
                    }
                    .pointerInput(settings.tocSide, covered, selection.selectionMenuVisible, textSelection != null, sysGestureLeftPx, sysGestureRightPx) {
                        if (covered || selection.selectionMenuVisible || textSelection != null) return@pointerInput
                        val openThresholdPx = 48.dp.toPx()
                        val slopPx = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val fromRight = down.position.x > size.width / 2f
                            val sysGestureStartPx = if (fromRight) sysGestureRightPx else sysGestureLeftPx
                            val exclusionPx = maxOf(24.dp.toPx(), sysGestureStartPx.toFloat())
                            if (isTocSwipeStartExcluded(down.position.x, size.width.toFloat(), exclusionPx, fromRight)) {
                                return@awaitEachGesture
                            }
                            val openDrawer = when (readerDrawerSideForInwardSwipe(down.position.x, size.width.toFloat(), tocOnRight)) {
                                ReaderDrawerSide.Toc -> menu.toc
                                ReaderDrawerSide.Bookmarks -> menu.bookmarks
                            }
                            var gesture = TocSwipeGestureState()
                            while (gesture.tracking && !gesture.triggered) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed || change.isConsumed || event.changes.count { it.pressed } > 1) break
                                val delta = change.positionChange()
                                val update = reduceTocSwipeGesture(
                                    gesture, delta.x, delta.y, fromRight, slopPx, openThresholdPx, canOpen = true,
                                )
                                gesture = update.state
                                if (update.openToc) {
                                    openDrawer()
                                    change.consume()
                                }
                            }
                            if (gesture.triggered) {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    ch.consume()
                                }
                            }
                        }
                    }
                    .pointerInput(covered, contentAtTop, selection.selectionMenuVisible, textSelection != null) {
                        if (covered || !contentAtTop || selection.selectionMenuVisible || textSelection != null) return@pointerInput
                        val thresholdPx = 80.dp.toPx()
                        val slopPx = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var gesture = ReaderPullGestureState()
                            while (gesture.tracking && !gesture.triggered) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed || event.changes.count { it.pressed } > 1) break
                                val delta = change.positionChange()
                                val update = reduceReaderPullGesture(
                                    gesture, delta.x, delta.y, contentAtTop, slopPx, thresholdPx,
                                )
                                gesture = update.state
                                if (selection.textSelection != null) break
                                if (update.triggerBookmark) toggleBookmarkAtChapter()
                            }
                        }
                    }
        ) {
            // Keep the previous native paper until the target layout and images are ready.
            ReaderJumpSurface(navigationPulse, contentPrepared && presentations.containsKey(currentChapter), true, appearance.paper) {
                Crossfade(targetState = appearance.image,
                    animationSpec = tween(com.zhongbai233.epub.reader.ui.theme.APPEARANCE_TRANSITION_MILLIS),
                    modifier = Modifier.fillMaxSize(), label = "reader background image") { uri ->
                    if (!uri.isNullOrBlank()) AsyncImage(
                        model = uri,
                        contentDescription = I18n.t("reader.bg_image_desc"),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        alpha = appearance.alpha,
                    )
                }


                // 内容层 — 全屏
                if (chapter == null) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(I18n.t("reader.no_content"), color = appearance.ink)
                    }
                } else if (!presentations.containsKey(currentChapter) && !firstContentVisible) {
                    Box(Modifier.fillMaxSize().background(appearance.paper))
                } else {
                    // 滚动模式: 点击任意处切换控制栏 + 下拉书签
                    Box(
                        modifier =
                            Modifier.fillMaxSize()
                                .padding(
                                    top = 0.dp,
                                    bottom = 0.dp,
                                )
                                .pointerInput(
                                    textSelection != null,
                                    selection.selectionMenuVisible,
                                    controls.settingsVisible,
                                    cscPopupCorrection != null,
                                ) {
                                    detectTapGestures {
                                        when (decideReaderContentTap(
                                            textSelection != null,
                                            selection.selectionMenuVisible,
                                            controls.settingsVisible,
                                            cscPopupCorrection != null,
                                            shouldSuppressPanelTapAfterOverlayClose(lastOverlayCloseAtMs, android.os.SystemClock.uptimeMillis()),
                                        )) {
                                            ReaderTapAction.ClearSelection -> selection.clearSelectionUi()
                                            ReaderTapAction.TogglePanel -> controls.toggle()
                                            ReaderTapAction.DoNothing -> Unit
                                        }
                                    }
                                }
                                .pointerInput(selection) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = selection::startDrag,
                                        onDrag = { change, _ ->
                                            selection.drag(change.position)
                                            change.consume()
                                        },
                                        onDragEnd = selection::endDrag,
                                        onDragCancel = selection::clearSelectionUi,
                                    )
                                }
                    ) {
                        ScrollModeContent(
                            onPageLabel = { progress.pageLabel = it },
                            onContentPrepared = { contentPrepared=true },
                            chapter = chapter,
                            allChapters = displayBook.chapters,
                            initialChapter = currentChapter,
                            onChapterVisible = { visibleChapter ->
                                if (visibleChapter != currentChapter) {
                                    onChapterChange(visibleChapter)
                                }
                            },
                            fontSize = settings.layout.fontSize,
                            textColor = appearance.ink,
                            linkColor = appearance.link,
                            bgColor = appearance.paper,
                            fontFamily = appearance.fontFamily,
                            onLinkClick = onLinkClick,
                            onTextTapped = handleTextTapped,
                            onOverscrollDown = toggleBookmarkAtChapter,
                            onAtTopChange = { contentAtTop = it },
                            lineSpacing = settings.layout.lineSpacing,
                            paraSpacing = settings.layout.paraSpacing,
                            textIndent = settings.layout.textIndent,
                            titleFontScale = settings.layout.titleFontScale,
                            textSelection = textSelection,
                            onSelectionChange = { selection.textSelection = it },
                            blockLayoutRegistry = blockLayoutRegistry,
                            highlights = highlights,
                            cscBlockCorrections = cscBlockCorrections,
                            cscMode = cscMode,
                            ttsCurrentBlock = ttsCurrentBlock,
                            onCscCorrectionClick = showCorrection,
                            initialBlock = currentBlock,
                            initialCharOffset = currentCharOffset,
                            positionRevision = progress.positionRevision,
                            onPositionChange = progress::update,
                            latinFamily = appearance.latin,
                            fontWeight = FontWeight(settings.layout.fontWeight),
                        )

                        // 书签下拉指示文字
                        AnimatedVisibility(
                            visible = bookmarkSnackText != null,
                            enter = fadeIn() + slideInVertically { -it },
                            exit = fadeOut() + slideOutVertically { -it },
                            modifier =
                                Modifier.align(Alignment.TopCenter).padding(top = 80.dp).zIndex(10f),
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.inverseSurface,
                                shape = ReaderGeometry.Shape,
                                modifier = Modifier.padding(8.dp),
                            ) {
                                Text(
                                    bookmarkSnackText ?: "",
                                    color = MaterialTheme.colorScheme.inverseOnSurface,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
            }

            if (controls.visible && statusBarHeightDp > 0.dp) {
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(statusBarHeightDp)
                        .background(appearance.paper).zIndex(1f),
                )
            }
            val chapterLengths = remember(book) { chapterLengthsForProgress(book) }
            val locNow = progress.location
            val curBlockLengths = remember(chapter) { chapterBlockLengths(chapter) }
            val overallProgress = overallProgressFraction(
                chapterLengths, currentChapter,
                chapterProgressOffset(
                    curBlockLengths, chapterLengths.getOrElse(currentChapter) { 0 },
                    locNow.block, locNow.charOffset,
                ),
            )

            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(36.dp)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to appearance.paper,
                                0.55f to appearance.paper.copy(alpha = 0.65f),
                                1f to appearance.paper.copy(alpha = 0f),
                            ),
                        ),
                    ),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(52.dp)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to appearance.paper.copy(alpha = 0f),
                                0.45f to appearance.paper.copy(alpha = 0.82f),
                                0.78f to appearance.paper,
                                1f to appearance.paper,
                            ),
                        ),
                    ),
            )
            if (showImmersiveStatus && !controls.visible && !covered) {
                ImmersiveStatusBadge(immersiveStatusText(), batteryPercent, appearance.ink,
                    Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 16.dp, bottom = 3.dp),
                    paperColor = appearance.paper,
                )
                Text(
                    text = "${(overallProgress * 100).roundToInt()}%",
                    color = appearance.ink.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 2.dp),
                )
            }

            cscPopupCorrection?.let { correction ->
                CorrectionPopup(correction, cscPopupPosition, annotations::saveCorrection) { cscPopupCorrection = null }
            }
            ReaderToolbars(
                controls, menu, settings, annotations,
                book, currentChapter, chapter, progress.history.lastOrNull(), navigationPulse, syncingProgress,
                overallProgress = overallProgress,
            )
            val dismiss = { controls.panel = null }
            when (controls.panel) {
                null -> Unit
                ReaderPreferencePanel.Display -> ReaderSettingsSheet(settings, publication, appearance, dismiss)
                ReaderPreferencePanel.Correction -> ReaderCorrectionSheet(corrections, menu.contribute, dismiss)
            }
            selection.Overlay(currentChapter, settings, annotations, dialog) { dialog = it }
        }
    }
}
