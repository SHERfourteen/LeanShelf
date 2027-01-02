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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookEntry
import com.zhongbai233.epub.reader.model.LibraryTaxonomy
import com.zhongbai233.epub.reader.ui.theme.ReaderGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val filterSelection = LibraryFilterSelection(categoryFilter, authorFilter, tagFilter, statusFilter, shelfFilter)
    val anyFilterActive = filterSelection.isActive
    val clearFilters: () -> Unit = { categoryFilter = null; authorFilter = null; tagFilter = null; statusFilter = null; shelfFilter = null }
    var categoryTargets by remember { mutableStateOf<List<String>?>(null) }
    var categoryLayoutActive by remember { mutableStateOf(false) }
    LaunchedEffect(classification.categories) { if (categoryFilter?.let { it.isNotEmpty() && classification.categories.none { c -> c.id == it } } == true) categoryFilter = null }
    val gridState = rememberLazyGridState()
    LaunchedEffect(categoryTargets) { if (categoryTargets != null) gridState.animateScrollToItem(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSingleDelete by remember { mutableStateOf<String?>(null) }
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
    var showMore by remember { mutableStateOf(false) }
    var showSortDisplay by rememberSaveable { mutableStateOf(false) }
    var showTagManager by rememberSaveable { mutableStateOf(false) }
    var showShelfManager by rememberSaveable { mutableStateOf(false) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var manageCategoriesRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(taxonomy.shelves) {
        if (shelfFilter?.let { id -> taxonomy.shelves.none { it.id == id } } == true) shelfFilter = null
    }
    LaunchedEffect(taxonomy.tags) {
        if (tagFilter?.let { id -> taxonomy.tags.none { it.id == id } } == true) tagFilter = null
    }
    val preferences = LocalContext.current.getSharedPreferences("library-display", android.content.Context.MODE_PRIVATE)
    var sortKey by rememberSaveable { mutableStateOf(preferences.getString("sort-key", null) ?: if (preferences.getBoolean("sort-title", false)) "title" else "recent") }
    var listMode by rememberSaveable { mutableStateOf(preferences.getBoolean("list", false)) }
    var showRecentBar by rememberSaveable { mutableStateOf(preferences.getBoolean("show-recent-bar", true)) }
    val chooseSort: (String) -> Unit = { value -> sortKey = value; shelfOrder.reset(); preferences.edit().putString("sort-key", value).putBoolean("sort-title", value == "title").apply() }
    val chooseDisplay: (Boolean) -> Unit = { value -> listMode = value; preferences.edit().putBoolean("list", value).apply() }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // books 是快照列表；派生快照仅在书库内容变化时更新，避免无关重组（弹窗、封面缓存等）
    // 重新生成列表而让下面的 ranked/ranks/filtered remember 全部失效重算。
    val shelfBooks by remember(books) { derivedStateOf { books.toList() } }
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
    // 输入框仍即时显示 query；仅对过滤用的关键字做 150ms 短防抖，清空时立即生效。
    var debouncedSearchTerm by remember { mutableStateOf(searchTerm) }
    LaunchedEffect(searchTerm) {
        if (searchTerm.isEmpty()) debouncedSearchTerm = ""
        else {
            delay(150)
            debouncedSearchTerm = searchTerm
        }
    }
    val filtered = remember(ranked, ranks, debouncedSearchTerm, categoryFilter, classification, authorFilter, tagFilter, statusFilter, shelfFilter, shelfMatches, taxonomy) {
        ranked.sortedBy { ranks[it.uri] ?: Int.MAX_VALUE }.filter { entry ->
            matchesSearch(entry, debouncedSearchTerm) &&
                classification.matches(entry.id, categoryFilter) &&
                (authorFilter == null || entry.authors.any { it.id == authorFilter }) &&
                (tagFilter == null || entry.tags.any { it.id == tagFilter }) &&
                (statusFilter == null || entry.status == statusFilter) &&
                (shelfFilter == null || shelfMatches?.let { entry.id in it } != false)
        }
    }
    val recent = remember(shelfBooks) { shelfBooks.sortedWith(compareBy({ -it.lastOpened }, { it.title })).firstOrNull()?.takeIf { it.lastOpened > 0 } }
    val closeSearch: () -> Unit = {
        onSearchActiveChange(false)
        onQueryChange("")
        focusManager.clearFocus()
        keyboard?.hide()
    }
    BackHandler(enabled = searchActive) { closeSearch() }
    LaunchedEffect(manageCategoriesRequest) { if (manageCategoriesRequest > 0) gridState.animateScrollToItem(0) }
    val libraryHeader: @Composable () -> Unit = {
        when {
            searchActive -> {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    placeholder = { Text(I18n.t("ui.search_books")) },
                    leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(20.dp)) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { onQueryChange("") }) {
                                    Icon(Icons.Default.Close, I18n.t("ui.clear_search"), Modifier.size(20.dp))
                                }
                            }
                            IconButton(onClick = closeSearch) {
                                Icon(Icons.Default.Close, I18n.t("settings.close"), Modifier.size(20.dp))
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            managing -> {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { managing = false; selected = emptyList() }) {
                        Text(I18n.t("manage.done"), maxLines = 1)
                    }
                    Text(
                        I18n.tf1("manage.count", selected.size.toString()),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                    TextButton(onClick = { selected = (selected + filtered.map { it.uri }).distinct() }) {
                        Text(I18n.t("manage.all"), maxLines = 1)
                    }
                }
            }
            else -> {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(I18n.t("library.title"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        I18n.count("ui.library_count", books.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp).semantics { contentDescription = I18n.t("cloud.syncing") },
                            strokeWidth = 1.5.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                }
            }
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize()) {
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
            // Floating bottom action bar is overlaid; content reserves room below the last row.
            modifier = Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(layoutDirection),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(layoutDirection),
            ),
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(100.dp),
                contentPadding = PaddingValues(
                    start = ReaderGeometry.PageInset,
                    top = ReaderGeometry.PageInset,
                    end = ReaderGeometry.PageInset,
                    bottom = ReaderGeometry.PageInset + padding.calculateBottomPadding() + 76.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(ReaderGeometry.BlockGap),
                verticalArrangement = Arrangement.spacedBy(if (listMode) 8.dp else 14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { libraryHeader() }
                if (managing) item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { selected = emptyList() }) { Text(I18n.t("manage.clear"), maxLines = 1) }
                        TextButton(onClick = { categoryLayoutActive = true; categoryTargets = books.filter { it.uri in selected }.map { it.id } }, enabled = selected.isNotEmpty()) { Text(I18n.t("category.assign"), maxLines = 1) }
                        TextButton(onClick = { shareTargets = selected.toList() }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.share"), maxLines = 1) }
                        TextButton(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.delete"), maxLines = 1) }
                        TextButton(onClick = { batchStatus = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_status"), maxLines = 1) }
                        TextButton(onClick = { batchName = ""; batchTag = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_tag"), maxLines = 1) }
                        TextButton(onClick = { batchName = ""; batchAuthor = true }, enabled = selected.isNotEmpty()) { Text(I18n.t("manage.batch_author"), maxLines = 1) }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        BookCategoriesSection(
                            state = classification, filter = categoryFilter,
                            onFilter = { value -> categoryFilter = value; selected = emptyList(); categoryTargets = null },
                            targets = categoryTargets, busy = categoriesBusy, failure = categoriesError, onAction = onCategoryAction,
                            reduceMotion = reduceShelfMotion, onPanelActivity = { categoryLayoutActive = it },
                            showFilterRow = false, manageRequest = manageCategoriesRequest,
                        ) { categoryTargets = null }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { showFilterSheet = true }) {
                                Text(if (filterSelection.isActive) I18n.t("ui.filter") + " (" + filterSelection.activeCount + ")" else I18n.t("ui.all_books"), maxLines = 1)
                                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
                            }
                        }
                        if (filterSelection.isActive) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                categoryFilter?.let { value ->
                                    val label = if (value.isEmpty()) I18n.t("category.uncategorized") else classification.categories.firstOrNull { it.id == value }?.name ?: I18n.t("category.title")
                                    ActiveFilterChip(label) { categoryFilter = null }
                                }
                                statusFilter?.let { value ->
                                    val label = when (value) {
                                        "unread" -> I18n.t("taxonomy.status_unread")
                                        "reading" -> I18n.t("taxonomy.status_reading")
                                        "finished" -> I18n.t("taxonomy.status_finished")
                                        else -> value
                                    }
                                    ActiveFilterChip(label) { statusFilter = null }
                                }
                                authorFilter?.let { value ->
                                    ActiveFilterChip(taxonomy.authors.firstOrNull { it.id == value }?.name ?: I18n.t("txt.author")) { authorFilter = null }
                                }
                                tagFilter?.let { value ->
                                    ActiveFilterChip(taxonomy.tags.firstOrNull { it.id == value }?.name ?: I18n.t("taxonomy.tags")) { tagFilter = null }
                                }
                                shelfFilter?.let { value ->
                                    ActiveFilterChip(taxonomy.shelves.firstOrNull { it.id == value }?.name ?: I18n.t("taxonomy.shelves")) { shelfFilter = null }
                                }
                                TextButton(onClick = clearFilters) { Text(I18n.t("taxonomy.clear"), maxLines = 1) }
                            }
                        }
                    }
                }
                if (!managing && query.isEmpty() && !anyFilterActive && recent != null && showRecentBar)
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        RecentBookBar(
                            entry = recent,
                            coverBytes = coverCache[recent.uri],
                            onOpen = {
                                focusManager.clearFocus()
                                keyboard?.hide()
                                onCoverBounds(recent.uri, Rect.Zero)
                                onOpenBook(recent.uri, recent.lastChapter)
                            },
                        )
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
                items(filtered, key = { it.uri }) { entry ->
                    DisposableEffect(entry.uri) { onDispose { onCoverBounds(entry.uri, Rect.Zero) } }
                    LaunchedEffect(entry.uri) {
                        if (!coverCache.containsKey(entry.uri)) onRequestCover(entry.uri)
                    }
                    BookCard(
                        entry,
                        coverCache[entry.uri],
                        { if (managing) selected = if (entry.uri in selected) selected - entry.uri else selected + entry.uri else { focusManager.clearFocus(); keyboard?.hide(); onOpenBook(entry.uri, entry.lastChapter) } },
                        { confirmSingleDelete = entry.uri },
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
        Row(
            modifier = Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp, start = 20.dp, end = 20.dp)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val itemModifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable { onSearchActiveChange(true) }
            Column(itemModifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Search, contentDescription = I18n.t("ui.search_books"))
                Text(I18n.t("ui.search_books"), fontSize = 10.sp, maxLines = 1)
            }
            val importModifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpenFilePicker)
            Column(importModifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Add, contentDescription = I18n.t("ui.import"))
                Text(I18n.t("ui.import"), fontSize = 10.sp, maxLines = 1)
            }
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { showMore = true }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = I18n.t("ui.more"))
                    Text(I18n.t("ui.more"), fontSize = 10.sp, maxLines = 1)
                }
                DropdownMenu(showMore, { showMore = false }) {
                    DropdownMenuItem(text = { Text(I18n.t("transfer.receive")) }, onClick = { showMore = false; onReceiveBooks() })
                    DropdownMenuItem(text = { Text(I18n.t("manage.books")) }, enabled = books.isNotEmpty(), onClick = { showMore = false; managing = true; selected = emptyList() })
                    DropdownMenuItem(text = { Text(I18n.t("library.sort_display")) }, onClick = { showMore = false; showSortDisplay = true })
                    DropdownMenuItem(text = { Text(I18n.t("taxonomy.manage_tags")) }, onClick = { showMore = false; showTagManager = true })
                    DropdownMenuItem(text = { Text(I18n.t("shelf.manage")) }, onClick = { showMore = false; showShelfManager = true })
                    DropdownMenuItem(text = { Text(I18n.t("sync.multiplatform")) }, onClick = { showMore = false; onOpenSync() })
                    DropdownMenuItem(text = { Text(I18n.t("stats.title")) }, onClick = { showMore = false; onOpenStatistics() })
                    DropdownMenuItem(text = { Text(I18n.t("settings.title")) }, onClick = { showMore = false; onOpenSettings() })
                }
            }
        }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(I18n.t("manage.delete")) }, text = { Text(I18n.t("manage.delete_note")) }, confirmButton = {
        TextButton(onClick = { val deleting = selected; confirmDelete = false; selected = emptyList(); deleting.forEach(onRemoveBook) }) { Text(I18n.t("manage.delete")) }
    }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(I18n.t("settings.cancel")) } })
    confirmSingleDelete?.let { uri ->
        AlertDialog(onDismissRequest = { confirmSingleDelete = null }, title = { Text(I18n.t("manage.delete")) }, text = { Text(I18n.t("manage.delete_note")) }, confirmButton = {
            TextButton(onClick = { confirmSingleDelete = null; onRemoveBook(uri) }) { Text(I18n.t("manage.delete")) }
        }, dismissButton = { TextButton(onClick = { confirmSingleDelete = null }) { Text(I18n.t("settings.cancel")) } })
    }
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
        showRecentBar = showRecentBar,
        onShowRecentBarChange = { showRecentBar = it; preferences.edit().putBoolean("show-recent-bar", it).apply() },
    )
    if (showFilterSheet) LibraryFilterSheet(
        classification = classification, taxonomy = taxonomy, books = books, filters = filterSelection,
        onCategoryChange = { value -> categoryFilter = value; selected = emptyList(); categoryTargets = null },
        onAuthorChange = { authorFilter = it },
        onTagChange = { tagFilter = it },
        onStatusChange = { statusFilter = it },
        onShelfChange = { shelfFilter = it },
        onClear = clearFilters,
        onManageCategories = { showFilterSheet = false; manageCategoriesRequest += 1 },
        onDismiss = { showFilterSheet = false },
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
    val density = LocalDensity.current
    val targetWidth = with(density) { (if (listMode) LIST_COVER_WIDTH else GRID_COVER_WIDTH).roundToPx() }
    val targetHeight = with(density) { (if (listMode) LIST_COVER_HEIGHT else GRID_COVER_HEIGHT).roundToPx() }
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, coverBytes, targetWidth, targetHeight) {
            value =
                withContext(Dispatchers.IO) {
                    coverBytes?.let { decodeCoverBitmap(it, targetWidth, targetHeight) }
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
                        ?: GeneratedBookCover(entry.title, modifier = Modifier.fillMaxSize(), compact = true)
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
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                ?: GeneratedBookCover(
                    title = entry.title,
                    modifier = Modifier.fillMaxSize(),
                )
        }
        if (managing) Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = { onClick() }); Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        }
        else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(onClick = onClick),
                )
                BookActionsMenu(onShare, onRename, onDelete, onClassify, onDetails, compact = true)
            }
            Text(
                authorLine.ifEmpty { entry.lastChapterTitle ?: I18n.tf1("ui.chapter", "${entry.lastChapter+1}") },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
private fun BookActionsMenu(onShare: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onClassify: () -> Unit, onDetails: () -> Unit = {}, compact: Boolean = false) {
    var more by remember { mutableStateOf(false) }
    Box {
        if (compact) {
            Box(
                Modifier.size(30.dp).clickable(onClick = { more = true }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MoreHoriz, I18n.t("ui.more"), Modifier.size(18.dp))
            }
        } else {
            IconButton(onClick = { more = true }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.MoreHoriz, I18n.t("ui.more"), Modifier.size(20.dp))
            }
        }
        DropdownMenu(more, { more = false }) {
            DropdownMenuItem(text = { Text(I18n.t("book.details")) }, onClick = { more = false; onDetails() })
            DropdownMenuItem(text = { Text(I18n.t("book.share")) }, onClick = { more = false; onShare() })
            DropdownMenuItem(text = { Text(I18n.t("book.rename")) }, onClick = { more = false; onRename() })
            DropdownMenuItem(text = { Text(I18n.t("category.assign")) }, onClick = { more = false; onClassify() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(I18n.t("library.delete")) }, onClick = { more = false; onDelete() })
        }
    }
}

private val GRID_COVER_WIDTH = 140.dp
private val GRID_COVER_HEIGHT = 210.dp
private val LIST_COVER_WIDTH = 52.dp
private val LIST_COVER_HEIGHT = 78.dp
private val RECENT_COVER_WIDTH = 32.dp
private val RECENT_COVER_HEIGHT = 44.dp

/** Smallest power-of-two inSampleSize keeping both decoded dimensions >= requested target. */
internal fun coverSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var sample = 1
    while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) sample *= 2
    return sample
}

private fun decodeCoverBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val sample = coverSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
    return runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }.getOrNull()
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

@Composable
private fun ActiveFilterChip(label: String, onRemove: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Default.Close, I18n.t("category.clear"), Modifier.size(14.dp)) },
    )
}

@Composable
private fun RecentBookBar(entry: BookEntry, coverBytes: ByteArray?, onOpen: () -> Unit) {
    val density = LocalDensity.current
    val targetWidth = with(density) { RECENT_COVER_WIDTH.roundToPx() }
    val targetHeight = with(density) { RECENT_COVER_HEIGHT.roundToPx() }
    val bitmap by produceState<android.graphics.Bitmap?>(null, coverBytes, targetWidth, targetHeight) {
        value = withContext(Dispatchers.IO) {
            coverBytes?.let { decodeCoverBitmap(it, targetWidth, targetHeight) }
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(ReaderGeometry.Shape).clickable(onClick = onOpen).padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(32.dp, 44.dp).clip(ReaderGeometry.Shape), contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: GeneratedBookCover(entry.title, modifier = Modifier.fillMaxSize(), compact = true)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                entry.lastChapterTitle ?: I18n.tf1("ui.chapter", "${entry.lastChapter+1}"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(I18n.t("ui.continue"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
