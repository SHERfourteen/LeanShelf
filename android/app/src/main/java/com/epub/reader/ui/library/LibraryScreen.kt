// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookEntry
import com.zhongbai233.epub.reader.model.LibraryTaxonomy
import com.zhongbai233.epub.reader.ui.theme.ReaderGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<BookEntry>,
    classification: com.zhongbai233.epub.reader.model.BookClassification = com.zhongbai233.epub.reader.model.BookClassification(),
    taxonomy: LibraryTaxonomy = LibraryTaxonomy(),
    evaluateShelf: suspend (String) -> Set<String> = { emptySet() },
    onTaxonomyAction: (org.json.JSONObject, () -> Unit) -> Unit = { _, _ -> },
    onAddAuthor: (String, String) -> Unit = { _, _ -> },
    onAddTag: (String, String) -> Unit = { _, _ -> },
    onAddAuthorToBooks: (List<String>, String) -> Unit = { _, _ -> },
    onAddTagToBooks: (List<String>, String) -> Unit = { _, _ -> },
    taxonomyBusy: Boolean = false,
    taxonomyError: String? = null,
    categoriesBusy: Boolean = false,
    categoriesError: String? = null,
    onCategoryAction: (org.json.JSONObject, () -> Unit) -> Unit = { _, _ -> },
    active: Boolean = true,
    query: String = "",
    searchActive: Boolean = false,
    onQueryChange: (String) -> Unit = {},
    onSearchActiveChange: (Boolean) -> Unit = {},
    coverCache: Map<String, ByteArray?>,
    onOpenFilePicker: () -> Unit,
    onOpenBook: (String, Int) -> Unit,
    onRemoveBook: (String) -> Unit,
    onExportBooks: (List<String>) -> Unit = {},
    onRenameBook: (String, String) -> Unit = { _, _ -> },
    exportingBooks: Boolean = false,
    shareModel: BookShareModel? = null,
    githubToken: String? = null,
    githubAuthorized: Boolean = false,
    onGithubLogin: () -> Unit = {},
    onReceiveBooks: () -> Unit = {},
    onRequestCover: (String) -> Unit = {},
    onRefreshLibrary: suspend () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    onOpenStatistics: () -> Unit = {},
    syncing: Boolean = false,
    syncMeter: org.json.JSONObject? = null,
    archivedBooks: List<org.json.JSONObject> = emptyList(),
    onArchiveAction: (String,String) -> Unit = { _,_ -> },
    onCoverBounds: (String, Rect) -> Unit = { _, _ -> },
    shelfOrder: StableShelfOrder = remember { StableShelfOrder() },
    shelfRevision: Int = 0,
    promotedUri: String? = null,
    reduceShelfMotion: Boolean = false,
) {
    val langVersion = I18n.version
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var authorFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfMatches by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(shelfFilter, taxonomy.shelves) {
        shelfMatches = if (shelfFilter == null) null else runCatching { evaluateShelf(shelfFilter!!) }.getOrDefault(emptySet())
    }
    val anyFilterActive = categoryFilter != null || authorFilter != null || tagFilter != null || statusFilter != null || shelfFilter != null
    val clearFilters: () -> Unit = { categoryFilter = null; authorFilter = null; tagFilter = null; statusFilter = null; shelfFilter = null }
    var categoryTargets by remember { mutableStateOf<List<String>?>(null) }
    var categoryLayoutActive by remember { mutableStateOf(false) }
    LaunchedEffect(classification.categories) { if (categoryFilter?.let { it.isNotEmpty() && classification.categories.none { c -> c.id == it } } == true) categoryFilter = null }
    val gridState = rememberLazyGridState()
    LaunchedEffect(categoryTargets) { if (categoryTargets != null) gridState.animateScrollToItem(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var shareTargets by remember { mutableStateOf<List<String>>(emptyList()) }
    var renaming by remember { mutableStateOf<BookEntry?>(null) }
    var renameTitle by remember { mutableStateOf("") }
    var detailBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var batchStatus by remember { mutableStateOf(false) }
    var batchTag by remember { mutableStateOf(false) }
    var batchAuthor by remember { mutableStateOf(false) }
    var batchName by remember { mutableStateOf("") }
    LaunchedEffect(books.map { it.uri }) { selected = selected.filter { uri -> books.any { it.uri == uri } } }
    BackHandler(enabled = categoryTargets != null) { categoryTargets = null }
    BackHandler(enabled = managing) { managing = false; selected = emptyList() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var showArchive by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showSortDisplay by rememberSaveable { mutableStateOf(false) }
    var showTagManager by rememberSaveable { mutableStateOf(false) }
    var showShelfManager by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(taxonomy.shelves) {
        if (shelfFilter?.let { id -> taxonomy.shelves.none { it.id == id } } == true) shelfFilter = null
    }
    LaunchedEffect(taxonomy.tags) {
        if (tagFilter?.let { id -> taxonomy.tags.none { it.id == id } } == true) tagFilter = null
    }
    val preferences = LocalContext.current.getSharedPreferences("library-display", android.content.Context.MODE_PRIVATE)
    var sortKey by rememberSaveable { mutableStateOf(preferences.getString("sort-key", null) ?: if (preferences.getBoolean("sort-title", false)) "title" else "recent") }
    var listMode by rememberSaveable { mutableStateOf(preferences.getBoolean("list", false)) }
    val chooseSort: (String) -> Unit = { value -> sortKey = value; shelfOrder.reset(); preferences.edit().putString("sort-key", value).putBoolean("sort-title", value == "title").apply() }
    val chooseDisplay: (Boolean) -> Unit = { value -> listMode = value; preferences.edit().putBoolean("list", value).apply() }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shelfBooks = books.toList()
    val ranked = remember(shelfBooks, sortKey) {
        when (sortKey) {
            "title" -> shelfBooks.sortedBy { it.title.lowercase() }
            "author" -> shelfBooks.sortedWith(compareBy({ it.authors.firstOrNull()?.sortKey?.lowercase() ?: "\uFFFF" }, { it.title.lowercase() }))
            "publisher" -> shelfBooks.sortedWith(compareBy({ it.publisher?.lowercase() ?: "\uFFFF" }, { it.title.lowercase() }))
            "year" -> shelfBooks.sortedWith(compareBy({ -(it.pubYear ?: Int.MIN_VALUE) }, { it.title.lowercase() }))
            "status" -> shelfBooks.sortedWith(compareBy({ statusRank(it.status) }, { it.title.lowercase() }))
            else -> shelfBooks.sortedWith(compareBy({ -it.lastOpened }, { it.title }))
        }
    }
    val ranks = remember(ranked, sortKey, shelfRevision) {
        shelfOrder.resolve(ranked.map { it.uri }, sortKey, shelfRevision).withIndex().associate { it.value to it.index }
    }
    val searchTerm = query.trim()
    val filtered = remember(ranked, ranks, searchTerm, categoryFilter, classification, authorFilter, tagFilter, statusFilter, shelfFilter, shelfMatches, taxonomy) {
        ranked.sortedBy { ranks[it.uri] ?: Int.MAX_VALUE }.filter { entry ->
            matchesSearch(entry, searchTerm) &&
                classification.matches(entry.id, categoryFilter) &&
                (authorFilter == null || entry.authors.any { it.id == authorFilter }) &&
                (tagFilter == null || entry.tags.any { it.id == tagFilter }) &&
                (statusFilter == null || entry.status == statusFilter) &&
                (shelfFilter == null || shelfMatches?.let { entry.id in it } != false)
        }
    }
    val recent = remember(shelfBooks) { shelfBooks.sortedWith(compareBy({ -it.lastOpened }, { it.title })).firstOrNull()?.takeIf { it.lastOpened > 0 } }
    val libraryHeader: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            I18n.t("library.title"),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (syncing) {
                            Spacer(Modifier.width(4.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp).semantics { contentDescription = I18n.t("cloud.syncing") },
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(I18n.t("cloud.syncing_indicator"), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (syncing) SyncMeterContent(syncMeter,compact=true)
                    Text(
                        I18n.count("ui.library_count", books.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val outline = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                val buttonColors = IconButtonDefaults.outlinedIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.primary)
                Box {
                    OutlinedIconButton(onClick = { showAdd = true; showMore = false }, border = outline, colors = buttonColors, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Add, I18n.t("library.add_books"), Modifier.size(22.dp))
                    }
                    DropdownMenu(showAdd, { showAdd = false }) {
                        DropdownMenuItem(text = { Text(I18n.t("ui.import")) }, onClick = { showAdd = false; onOpenFilePicker() })
                        DropdownMenuItem(text = { Text(I18n.t("transfer.receive")) }, onClick = { showAdd = false; onReceiveBooks() })
                    }
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { managing = !managing; if (!managing) selected = emptyList() }, enabled = books.isNotEmpty(), shape = CircleShape, border = outline,
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 40.dp)) { Text(I18n.t(if (managing) "manage.done" else "manage.books"), maxLines = 1) }
                Spacer(Modifier.width(8.dp))
                Box {
                    OutlinedIconButton(onClick = { showMore = true; showAdd = false }, border = outline, colors = buttonColors, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.MoreHoriz, I18n.t("ui.more"), Modifier.size(22.dp))
                    }
                    DropdownMenu(showMore, { showMore = false }) {
                        DropdownMenuItem(text = { Text(I18n.t("library.sort_display")) }, onClick = { showMore = false; showSortDisplay = true })
                        DropdownMenuItem(text = { Text(I18n.t("taxonomy.manage_tags")) }, onClick = { showMore = false; showTagManager = true })
                        DropdownMenuItem(text = { Text(I18n.t("shelf.manage")) }, onClick = { showMore = false; showShelfManager = true })
                        DropdownMenuItem(text = { Text(I18n.t("archive.title") + " (${archivedBooks.size})") }, onClick = { showMore = false; showArchive = true })
                        DropdownMenuItem(text = { Text(I18n.t("stats.title")) }, onClick = { showMore = false; onOpenStatistics() })
                        DropdownMenuItem(text = { Text(I18n.t("settings.title")) }, onClick = { showMore = false; onOpenSettings() })
                    }
                }
            }
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { HomeNavigation(false, {}, onOpenSync,
            onSearch = { onSearchActiveChange(true) }, searching = searchActive, query = query,
            onQueryChange = onQueryChange, interactive = active, onSearchClose = { onSearchActiveChange(false); onQueryChange("") }) },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    try {
                        shelfOrder.reset()
                        // Commit the refreshing state before even a fast cached refresh completes.
                        withFrameNanos { }
                        onRefreshLibrary()
                    } finally {
                        refreshing = false
                    }
                }
            },
            // The bottom controls float over the shelf; only the scrollable
            // content tail reserves their height so the final book stays reachable.
            modifier = Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(layoutDirection),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(layoutDirection),
            ),
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(144.dp),
                contentPadding = PaddingValues(
                    start = ReaderGeometry.PageInset,
                    top = ReaderGeometry.PageInset,
                    end = ReaderGeometry.PageInset,
                    bottom = ReaderGeometry.PageInset + padding.calculateBottomPadding(),
                ),
                horizontalArrangement = Arrangement.spacedBy(ReaderGeometry.BlockGap),
                verticalArrangement = Arrangement.spacedBy(if (listMode) 8.dp else ReaderGeometry.SectionGap),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { libraryHeader() }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    BookCategoriesSection(classification, categoryFilter, { value -> categoryFilter = value; selected = emptyList(); categoryTargets = null }, categoryTargets, categoriesBusy, categoriesError, onCategoryAction,
                        reduceMotion = reduceShelfMotion, onPanelActivity = { categoryLayoutActive = it }) { categoryTargets = null }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LibraryFilterBar(
                        taxonomy = taxonomy, books = books,
                        authorFilter = authorFilter, tagFilter = tagFilter, statusFilter = statusFilter, shelfFilter = shelfFilter,
                        onAuthor = { authorFilter = if (authorFilter == it) null else it },
                        onTag = { tagFilter = if (tagFilter == it) null else it },
                        onStatus = { statusFilter = if (statusFilter == it) null else it },
                        onShelf = { shelfFilter = if (shelfFilter == it) null else it },
                        onClear = clearFilters,
                    )
                }
                if (!managing && query.isEmpty() && !anyFilterActive && recent != null)
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Card(
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(ReaderGeometry.CardInset),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement =
                                    Arrangement.spacedBy(ReaderGeometry.BlockGap),
                            ) {
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(ReaderGeometry.Gap),
                                ) {
                                    Text(
                                        I18n.t("ui.recent"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        recent.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        recent.lastChapterTitle
                                            ?: I18n.tf1("ui.chapter", "${recent.lastChapter+1}"),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Button(
                                    onClick = { focusManager.clearFocus(); keyboard?.hide(); onCoverBounds(recent.uri, Rect.Zero); onOpenBook(recent.uri, recent.lastChapter) },
                                    contentPadding = ReaderGeometry.ButtonPadding,
                                    shape = ReaderGeometry.Shape,
                                ) {
                                    Text(I18n.t("ui.continue"))
                                }
                            }
                        }
                    }
                if (filtered.isEmpty())
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(ReaderGeometry.BlockGap),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.MenuBook,
                                null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                I18n.t(if (anyFilterActive && query.isBlank()) "category.empty" else if (books.isEmpty() && query.isBlank()) "library.empty" else "ui.no_results"),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (books.isEmpty() && query.isBlank() && !anyFilterActive) {
                                Text(I18n.t("ui.empty_hint"))
                                Button(
                                    onClick = onOpenFilePicker,
                                    shape = CircleShape,
                                    contentPadding = ReaderGeometry.ButtonPadding,
                                ) {
                                    Text(I18n.t("ui.import"))
                                }
                            } else {
                                if (anyFilterActive && query.isBlank()) Text(I18n.t("category.empty_hint"))
                                TextButton(
                                    onClick = { onQueryChange(""); clearFilters() },
                                    shape = ReaderGeometry.Shape,
                                    contentPadding = ReaderGeometry.ButtonPadding,
                                ) {
                                    Text(I18n.t(if (anyFilterActive) "category.clear" else "ui.clear_search"))
                                }
                            }
                        }
                    }
                if (managing) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(I18n.tf1("manage.count", "${selected.size}"), style = MaterialTheme.typography.titleSmall)
                        Row {
                            TextButton(onClick = { selected = (selected + filtered.map { it.uri }).distinct() }) { Text(I18n.t("manage.all")) }
                            TextButton(onClick = { selected = emptyList() }) { Text(I18n.t("manage.clear")) }
                        }
                        Row {
                            TextButton(onClick = { categoryLayoutActive = true; categoryTargets = books.filter { it.uri in selected }.map { it.id } }, enabled = selected.isNotEmpty()) { Text(I18n.t("category.assign")) }
                            TextButton(onClick = { shareTargets = selected.toList() }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.share")) }
                            TextButton(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty(), ) { Text(I18n.t("archive.action")) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick = { batchStatus = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_status")) }
                            TextButton(onClick = { batchName = ""; batchTag = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_tag")) }
                            TextButton(onClick = { batchName = ""; batchAuthor = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_author")) }
                        }
                    }
                }
                items(filtered, key = { it.uri }) { entry ->
                    DisposableEffect(entry.uri) { onDispose { onCoverBounds(entry.uri, Rect.Zero) } }
                    LaunchedEffect(entry.uri) {
                        if (!coverCache.containsKey(entry.uri)) onRequestCover(entry.uri)
                    }
                    BookCard(
                        entry,
                        coverCache[entry.uri],
                        { if (managing) selected = if (entry.uri in selected) selected - entry.uri else selected + entry.uri else { focusManager.clearFocus(); keyboard?.hide(); onOpenBook(entry.uri, entry.lastChapter) } },
                        { onRemoveBook(entry.uri) },
                        managing, entry.uri in selected,
                        listMode = listMode,
                        onShare = { shareTargets = listOf(entry.uri) },
                        onClassify = { categoryLayoutActive = true; categoryTargets = listOf(entry.id) },
                        onRename = { renaming = entry; renameTitle = entry.title },
                        onDetails = { detailBookId = entry.id },
                        onBounds = { onCoverBounds(entry.uri, it) },
                        modifier = Modifier.zIndex(if(entry.uri == promotedUri) 1f else 0f).then(
                            if (reduceShelfMotion || categoryLayoutActive) Modifier
                            else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(380))),
                    )
                }
            }
        }
    }
    if (showArchive) ArchiveBooksSheet(archivedBooks,onArchiveAction) { showArchive=false }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(I18n.t("archive.confirm")) }, text = { Text(I18n.t("archive.note")) }, confirmButton = {
        TextButton(onClick = { val deleting = selected; confirmDelete = false; selected = emptyList(); deleting.forEach(onRemoveBook) }) { Text(I18n.t("archive.action")) }
    }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(I18n.t("settings.cancel")) } })
    if (shareTargets.isNotEmpty()) {
        val shareBooks = shareTargets.mapNotNull { uri -> books.find { it.uri == uri } }
        BookShareSendSheet(shareModel, shareBooks, coverCache, githubToken, githubAuthorized, onGithubLogin, exportingBooks,
            onExport = { onExportBooks(shareBooks.map { it.uri }) }, onDismiss = { if (!exportingBooks) shareTargets = emptyList() })
    }
    renaming?.let { entry ->
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text(I18n.t("book.rename")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(I18n.t("book.rename_description"))
                OutlinedTextField(value = renameTitle, onValueChange = { renameTitle = it }, singleLine = true,
                    label = { Text(I18n.t("book.rename_hint")) })
            }
        }, confirmButton = {
            TextButton(onClick = { onRenameBook(entry.uri, renameTitle.trim()); renaming = null }, enabled = renameTitle.trim().isNotEmpty()) { Text(I18n.t("error.ok")) }
        }, dismissButton = { TextButton(onClick = { renaming = null }) { Text(I18n.t("settings.cancel")) } })
    }
    if (showSortDisplay) LibrarySortDisplaySheet(
        sortKey = sortKey, listMode = listMode,
        onSort = chooseSort, onDisplay = chooseDisplay,
        onDismiss = { showSortDisplay = false },
    )
    if (showTagManager) TagManagerSheet(
        taxonomy = taxonomy, books = books, busy = taxonomyBusy, error = taxonomyError,
        onAction = onTaxonomyAction, onDismiss = { showTagManager = false },
    )
    if (showShelfManager) ShelfManagerSheet(
        taxonomy = taxonomy, busy = taxonomyBusy, error = taxonomyError,
        onAction = onTaxonomyAction, onDismiss = { showShelfManager = false },
    )
    val detailBook = detailBookId?.let { id -> books.firstOrNull { it.id == id } }
    if (detailBook != null) BookDetailSheet(
        detailBook, taxonomy, taxonomyBusy, taxonomyError,
        onTaxonomyAction, onAddAuthor, onAddTag,
    ) { detailBookId = null }

    val selectedIds = books.filter { it.uri in selected }.map { it.id }
    if (batchStatus) AlertDialog(
        onDismissRequest = { batchStatus = false },
        title = { Text(I18n.t("manage.batch_status")) },
        text = {
            Column {
                listOf(
                    "unread" to I18n.t("taxonomy.status_unread"),
                    "reading" to I18n.t("taxonomy.status_reading"),
                    "finished" to I18n.t("taxonomy.status_finished"),
                ).forEach { (status, label) ->
                    TextButton(onClick = {
                        batchStatus = false
                        onTaxonomyAction(
                            org.json.JSONObject().put("action", "book-status")
                                .put("books", org.json.JSONArray(selectedIds)).put("status", status)
                        ) {}
                    }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { batchStatus = false }) { Text(I18n.t("settings.cancel")) } },
    )
    if (batchTag) AlertDialog(
        onDismissRequest = { batchTag = false },
        title = { Text(I18n.t("manage.batch_tag")) },
        text = {
            OutlinedTextField(value = batchName, onValueChange = { batchName = it }, singleLine = true, label = { Text(I18n.t("taxonomy.add_tag")) })
        },
        confirmButton = {
            TextButton(enabled = batchName.isNotBlank(), onClick = {
                val name = batchName.trim(); batchTag = false; onAddTagToBooks(selectedIds, name)
            }) { Text(I18n.t("taxonomy.add")) }
        },
        dismissButton = { TextButton(onClick = { batchTag = false }) { Text(I18n.t("settings.cancel")) } },
    )
    if (batchAuthor) AlertDialog(
        onDismissRequest = { batchAuthor = false },
        title = { Text(I18n.t("manage.batch_author")) },
        text = {
            OutlinedTextField(value = batchName, onValueChange = { batchName = it }, singleLine = true, label = { Text(I18n.t("taxonomy.add_author")) })
        },
        confirmButton = {
            TextButton(enabled = batchName.isNotBlank(), onClick = {
                val name = batchName.trim(); batchAuthor = false; onAddAuthorToBooks(selectedIds, name)
            }) { Text(I18n.t("taxonomy.add")) }
        },
        dismissButton = { TextButton(onClick = { batchAuthor = false }) { Text(I18n.t("settings.cancel")) } },
    )
}

@Composable
private fun BookCard(
    entry: BookEntry,
    coverBytes: ByteArray?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    managing: Boolean = false,
    selected: Boolean = false,
    listMode: Boolean = false,
    onBounds: (Rect) -> Unit = {},
    onShare: () -> Unit = {},
    onRename: () -> Unit = {},
    onClassify: () -> Unit = {},
    onDetails: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, coverBytes) {
            value =
                withContext(Dispatchers.IO) {
                    coverBytes?.let {
                        BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                        })
                    }
                }
        }
    val authorLine = remember(entry.authors) { entry.authors.joinToString(", ") { it.name } }
    val tagLine = remember(entry.tags) { entry.tags.joinToString(" · ") { it.name } }
    if (listMode) {
        Column(modifier) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp, 78.dp).onGloballyPositioned { onBounds(it.boundsInRoot()) }
                    .clip(ReaderGeometry.Shape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        ?: Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BookCardTaxonomy(authorLine, tagLine)
                    Text(entry.lastChapterTitle ?: I18n.tf1("ui.chapter", "${entry.lastChapter+1}"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (managing) Checkbox(checked = selected, onCheckedChange = { onClick() })
                else BookActionsMenu(onShare, onRename, onDelete, onClassify, onDetails)
            }
            HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }
        return
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(2f / 3f)
                .onGloballyPositioned { onBounds(it.boundsInRoot()) }
                .clip(ReaderGeometry.Shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                Image(
                    it.asImageBitmap(),
                    entry.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
                ?: Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(ReaderGeometry.BlockGap),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(I18n.t("ui.cover_missing"), style = MaterialTheme.typography.bodySmall)
                }
        }
        if (managing) Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = { onClick() }); Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        }
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                entry.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(onClick = onClick),
            )
            BookActionsMenu(onShare, onRename, onDelete, onClassify, onDetails)
        }
        BookCardTaxonomy(authorLine, tagLine)
        Text(
            entry.lastChapterTitle ?: I18n.tf1("ui.chapter", "${entry.lastChapter+1}"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BookCardTaxonomy(authorLine: String, tagLine: String) {
    if (authorLine.isEmpty() && tagLine.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (authorLine.isNotEmpty()) {
            Text(authorLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (tagLine.isNotEmpty()) {
            Text(tagLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BookActionsMenu(onShare: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onClassify: () -> Unit, onDetails: () -> Unit = {}) {
    var more by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { more = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.MoreHoriz, I18n.t("ui.more"), Modifier.size(20.dp)) }
        DropdownMenu(more, { more = false }) {
            DropdownMenuItem(text = { Text(I18n.t("book.details")) }, onClick = { more = false; onDetails() })
            DropdownMenuItem(text = { Text(I18n.t("book.share")) }, onClick = { more = false; onShare() })
            DropdownMenuItem(text = { Text(I18n.t("book.rename")) }, onClick = { more = false; onRename() })
            DropdownMenuItem(text = { Text(I18n.t("category.assign")) }, onClick = { more = false; onClassify() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(I18n.t("archive.action")) }, onClick = { more = false; onDelete() })
        }
    }
}

private fun statusRank(status: String): Int = when (status) {
    "reading" -> 0
    "unread" -> 1
    "finished" -> 2
    else -> 3
}

private fun matchesSearch(entry: BookEntry, term: String): Boolean {
    if (term.isEmpty()) return true
    return entry.title.contains(term, ignoreCase = true) ||
        entry.authors.any { it.name.contains(term, ignoreCase = true) } ||
        entry.tags.any { it.name.contains(term, ignoreCase = true) } ||
        entry.publisher?.contains(term, ignoreCase = true) == true ||
        entry.series?.contains(term, ignoreCase = true) == true
}

/** Filter chips for reading status, authors, tags and smart shelves. */
@Composable
private fun LibraryFilterBar(
    taxonomy: LibraryTaxonomy,
    books: List<BookEntry>,
    authorFilter: String?,
    tagFilter: String?,
    statusFilter: String?,
    shelfFilter: String?,
    onAuthor: (String) -> Unit,
    onTag: (String) -> Unit,
    onStatus: (String) -> Unit,
    onShelf: (String) -> Unit,
    onClear: () -> Unit,
) {
    val usedAuthors = remember(taxonomy, books.toList()) { taxonomy.authors.filter { a -> books.any { b -> b.authors.any { it.id == a.id } } } }
    val usedTags = remember(taxonomy, books.toList()) { taxonomy.tags.filter { t -> books.any { b -> b.tags.any { it.id == t.id } } } }
    val shelves = taxonomy.shelves
    val active = authorFilter != null || tagFilter != null || statusFilter != null || shelfFilter != null
    if (usedAuthors.isEmpty() && usedTags.isEmpty() && shelves.isEmpty() && !active) return
    val statusOptions = listOf(
        "unread" to I18n.t("taxonomy.status_unread"),
        "reading" to I18n.t("taxonomy.status_reading"),
        "finished" to I18n.t("taxonomy.status_finished"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            statusOptions.forEach { (status, label) ->
                FilterChip(
                    selected = statusFilter == status,
                    onClick = { onStatus(status) },
                    label = { Text(label) },
                )
            }
            if (active) {
                TextButton(onClick = onClear) { Text(I18n.t("taxonomy.clear")) }
            }
        }
        if (usedAuthors.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                usedAuthors.forEach { author ->
                    FilterChip(selected = authorFilter == author.id, onClick = { onAuthor(author.id) }, label = { Text(author.name) })
                }
            }
        }
        if (usedTags.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                usedTags.forEach { tag ->
                    FilterChip(selected = tagFilter == tag.id, onClick = { onTag(tag.id) }, label = { Text(tag.name) })
                }
            }
        }
        if (shelves.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shelves.forEach { shelf ->
                    FilterChip(selected = shelfFilter == shelf.id, onClick = { onShelf(shelf.id) }, label = { Text(shelf.name) })
                }
            }
        }
    }
}
