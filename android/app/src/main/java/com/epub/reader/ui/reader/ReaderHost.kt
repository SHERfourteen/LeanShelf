// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.zhongbai233.epub.reader.model.*
import com.zhongbai233.epub.reader.rememberReaderExports
import com.zhongbai233.epub.reader.ui.library.BookPresentation
import com.zhongbai233.epub.reader.viewmodel.ReaderViewModel
import kotlinx.coroutines.launch

@Composable
internal fun ReaderHost(
    vm: ReaderViewModel,
    book: EpubBook,
    motion: BookPresentation,
    drawerState: DrawerState,
    activeDrawer: ReaderDrawerSide?,
    onActiveDrawerChange: (ReaderDrawerSide?) -> Unit,
    syncDialogVisible: Boolean,
    openSync: () -> Unit,
    closeReader: () -> Unit,
) {
    val settings = vm.settings
    val scope = rememberCoroutineScope()
    // This host exists only while the full-screen reader is mounted.
    DisposableEffect(vm) { onDispose { vm.showReadingPage(false); ReaderImageCache.clear() } }
    val covered = vm.isLoading || vm.textImport.visible || motion.active || drawerState.isOpen || drawerState.isAnimationRunning ||
        vm.showStatistics || vm.showSearch || vm.annotations.panelVisible || vm.contribution.visible ||
        vm.showReviewPanel || syncDialogVisible || vm.receivingSharedBooks ||
        vm.errorMessage != null || (vm.showUpdateDialog && vm.updateInfo != null)
    val tocOnRight = settings.tocSide == "right"
    // Keep the last selected drawer mounted while closed so closing never flips the side.
    val shownDrawer = activeDrawer ?: ReaderDrawerSide.Toc
    val showDrawerOnRight = when (shownDrawer) {
        ReaderDrawerSide.Toc -> tocOnRight
        ReaderDrawerSide.Bookmarks -> !tocOnRight
    }
    var openNonce by remember { mutableIntStateOf(0) }
    // Open after composition with the target direction applied. Keyed only by the
    // request counter so state cleanup cannot cancel the open animation midway.
    LaunchedEffect(openNonce) {
        if (openNonce > 0) drawerState.open()
    }
    val closeDrawer: () -> Unit = { scope.launch { drawerState.close() } }

    CompositionLocalProvider(LocalLayoutDirection provides (if (showDrawerOnRight) LayoutDirection.Rtl else LayoutDirection.Ltr)) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.widthIn(max = 310.dp)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    when (shownDrawer) {
                        ReaderDrawerSide.Bookmarks -> BookmarkDrawerContent(
                            bookmarks = vm.annotations.config?.bookmarks.orEmpty(),
                            chapters = book.chapterTitles,
                            currentChapter = vm.currentChapter,
                            bookmarked = vm.annotations.bookmarked(vm.currentChapter),
                            onToggleCurrentBookmark = { vm.annotations.toggleBookmark(vm.currentChapter) },
                            onNavigateToBookmark = { ch, block ->
                                vm.goToPosition(ch, block, 0, scalarOffset = true)
                                closeDrawer()
                            },
                            onRemoveBookmark = { ch -> vm.annotations.removeBookmark(ch) },
                        )
                        else -> {
                            val chapterLengths = remember(book) { chapterLengthsForProgress(book) }
                            // Read only the current chapter (already resident while reading); never iterate the catalogue.
                            val loadedChapter = remember(book, vm.currentChapter) { book.chapters.getOrNull(vm.currentChapter) }
                            val curBlockLengths = remember(loadedChapter) { chapterBlockLengths(loadedChapter) }
                            val loc = vm.progress.location
                            val curFrac = currentChapterFractionFromLengths(
                                curBlockLengths, chapterLengths.getOrElse(vm.currentChapter) { 0 }, loc.block, loc.charOffset,
                            )
                            val tocProgress = tocChapterFractions(book.chapters.size, vm.currentChapter, curFrac)
                            TocDrawerContent(
                                toc = book.toc,
                                currentChapter = vm.currentChapter,
                                chapterProgress = tocProgress,
                                language = settings.readerLanguage,
                                bookTitle = book.title,
                                coverData = book.coverData,
                                bookmarkedChapters = vm.annotations.config?.bookmarks.orEmpty().map { it.chapter }.toSet(),
                                chapterLengths = book.chapterCharLengths,
                                onSelectChapter = { idx, block ->
                                    vm.goToPosition(idx, block ?: 0, 0, scalarOffset = true)
                                    closeDrawer()
                                },
                            )
                        }
                    }
                }
            }
        },
    ) {
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val menu = ReaderMenuActions(
            toc = { onActiveDrawerChange(ReaderDrawerSide.Toc); openNonce++ },
            bookmarks = { onActiveDrawerChange(ReaderDrawerSide.Bookmarks); openNonce++ },
            search = { vm.showSearch = true },
            statistics = { vm.openStatistics(true) },
            sync = { if (vm.github.enabled) vm.github.syncNow() else openSync() },
            contribute = vm.contribution::prepare,
            returnToPrevious = vm::goBackChapter,
        )
        ReaderScreen(
            book = book, progress = vm.progress, settings = settings, annotations = vm.annotations,
            corrections = vm.corrections, menu = menu,
            onChapterChange = { vm.goToChapter(it, remember = false) },
            onJumpToChapter = { vm.goToChapter(it) },
            onJumpToBlock = { ch, block -> vm.goToPosition(ch, block, 0, scalarOffset = true) },
            syncingProgress = vm.github.running,
            hostCovered = covered, onPageVisibilityChange = vm::showReadingPage,
            reviewChapterIndices = vm.reviewChapterIndices,
            onOpenReviewPanel = vm::openReviewPanel,
            onInitialLayout = { motion.ready = true },
            onSelectionObserved = vm.readerSelectionObserver,
        )
        ReaderSheets(vm, book, syncDialogVisible, openSync)
      }
    }
    }
}

@Composable
private fun ReaderSheets(vm: ReaderViewModel, book: EpubBook, syncDialogVisible: Boolean, openSync: () -> Unit) {
    val annotations = vm.annotations
    val contribution = vm.contribution
    val exports = rememberReaderExports(vm)
    // 段评面板返回键拦截
    BackHandler(enabled = vm.showReviewPanel) {
        vm.closeReviewPanel()
    }

    // 段评面板
    if (vm.showReviewPanel && vm.reviewPanelChapter != null) {
        val reviewCh = vm.reviewPanelChapter?.let { book.chapters.getOrNull(it) }
        if (reviewCh != null) {
            ReviewPanel(
                chapterTitle = reviewCh.title,
                blocks = reviewCh.blocks,
                anchorId = vm.reviewPanelAnchor,
                fontSize = vm.settings.layout.fontSize,
                showAll = vm.reviewPanelShowAll,
                onShowAllChanged = { vm.reviewPanelShowAll = it },
                onDismiss = { vm.closeReviewPanel() },
            )
        }
    }

    // 标注面板
    if (annotations.panelVisible) {
        AnnotationsSheet(
            loadDetails = annotations::details,
            exporting = exports.busy,
            onExport = exports::annotations,
            bookmarks = annotations.config?.bookmarks ?: emptyList(),
            highlights = annotations.config?.highlights ?: emptyList(),
            notes = annotations.config?.notes ?: emptyList(),
            concurrentNotes = annotations.config?.concurrentNotes ?: emptySet(),
            corrections = annotations.config?.corrections ?: emptyList(),
            chapters = book.chapterTitles,
            onNavigateToChapter = { ch, block, offset ->
                vm.goToPosition(ch, block, offset, scalarOffset = true)
                annotations.panelVisible = false
            },
            onRemoveBookmark = { chapter ->
                annotations.removeBookmark(chapter)
            },
            onRemoveHighlight = { hlId -> annotations.removeHighlight(hlId) },
            onEditNote = {hlId,content,original,completed->annotations.saveNote(hlId,content,original,completed)},
            onDismiss = { annotations.panelVisible = false },
        )
    }

    SearchDialog(
        visible = vm.showSearch,
        query = vm.search.query,
        results = vm.search.results,
        failed = vm.search.failed,
        onQueryChange = vm.search::reset,
        onSearch = vm::performSearch,
        onResultClick = { result ->
            vm.goToPosition(result.chapterIndex, result.blockIndex, result.charOffset, scalarOffset = true)
            vm.showSearch = false
        },
        onDismiss = { vm.showSearch = false },
    )

    ContributeDialog(
        show = contribution.visible && !syncDialogVisible,
        sampleCount = contribution.count,
        samples = contribution.samples,
        onSamplesChange=contribution::edit,
        githubUsername = vm.github.username,
        inProgress = contribution.inProgress,
        status = contribution.status,
        prUrl = contribution.prUrl,
        onPrepare = contribution::prepare,
        onLogin = { openSync() },
        onSubmit = { contribution.submit(vm.github.token, vm.github.username) },
        onDismiss = contribution::dismiss,
    )
}
