// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.viewmodel

import android.app.Application
import android.net.Uri
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zhongbai233.epub.reader.model.*
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.RustBridge
import com.zhongbai233.epub.reader.BuildConfig
import com.zhongbai233.epub.reader.util.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import android.util.Base64
import org.json.JSONObject
import kotlinx.coroutines.CancellationException

private const val ACTION_VIEW_INTENT = "android.intent.action.VIEW"
private const val EPUB_MIME_TYPE = "application/epub+zip"
private val MARKDOWN_MIME_TYPES = setOf("text/markdown", "text/x-markdown")
private const val UPDATE_CHECK_DELAY_MS = 2500L
private val BUILTIN_FONT_NAMES = setOf("Sans", "Serif", "Monospace")

/** Pure check for external ACTION_VIEW EPUB intents (content:// or file://). Kept JVM-only for unit tests. */
internal fun isExternalEpubView(
    action: String?,
    scheme: String?,
    mimeType: String?,
    uriString: String?,
): Boolean {
    if (action != ACTION_VIEW_INTENT) return false
    if (scheme != "content" && scheme != "file") return false
    if (uriString.isNullOrBlank()) return false
    val mime = mimeType?.trim()?.lowercase()
    if (mime == EPUB_MIME_TYPE || mime in MARKDOWN_MIME_TYPES) return true
    val decoded = runCatching {
        java.net.URLDecoder.decode(uriString.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(uriString)
    val lastSegment = decoded.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return lastSegment.endsWith(".epub", ignoreCase = true) ||
        lastSegment.endsWith(".md", ignoreCase = true) ||
        lastSegment.endsWith(".markdown", ignoreCase = true)
}

class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    val activityTracker by lazy { com.zhongbai233.epub.reader.util.ReadingActivityTracker(dataDir) }
    var showStatistics by mutableStateOf(false)
    var statisticsCurrentBook = false
    fun openStatistics(current: Boolean) { activityTracker.flush(); statisticsCurrentBook=current; showStatistics=true }
    suspend fun loadStatistics(current: Boolean): com.zhongbai233.epub.reader.ui.reader.ActivityReport = withContext(Dispatchers.IO) {
        val request=JSONObject().put("op","activity_report").put("today",java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.ROOT).format(java.util.Date()))
        if(current) currentBookId?.let {request.put("id",it)}
        val envelope=JSONObject(RustBridge.readingActivity(dataDir,request.toString()) ?: error(I18n.t("common.error_activity_load")))
        if(!envelope.optBoolean("ok")) error(envelope.optString("error"))
        jsonParser.decodeFromString<com.zhongbai233.epub.reader.ui.reader.ActivityReport>(envelope.getJSONObject("result").toString())
    }
    internal var pageVisible = false
        private set

    internal fun showReadingPage(visible: Boolean) {
        if (pageVisible == visible) return
        pageVisible = visible
        sampleActivity()
    }

    private fun sampleActivity() {
        activityTracker.sample(currentBookId, pageVisible, false)
    }

    private val context get() = getApplication<Application>()
    private val library = Library(context, loadImmediately = false)
    private var libraryStartup: Job? = null
    private var libraryRefresh: Job? = null
    private val currentBookUri get() = progress.uri
    val originalBookPath: String get() = currentBookUri.orEmpty()
    val currentBookId: String?
        get() = currentBookUri?.let { uri -> library.books.firstOrNull { it.uri == uri }?.id }
    private val prefs by lazy {
        context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
    }
    private val importer = LibraryImporter(context, library)

    // ---- 书库状态 ----
    val books = mutableStateListOf<BookEntry>()
    var classification by mutableStateOf(com.zhongbai233.epub.reader.model.BookClassification()); private set
    var taxonomy by mutableStateOf(com.zhongbai233.epub.reader.model.LibraryTaxonomy()); private set
    var taxonomyBusy by mutableStateOf(false); private set
    var taxonomyError by mutableStateOf<String?>(null); private set
    var categoriesBusy by mutableStateOf(false); private set
    var categoriesError by mutableStateOf<String?>(null); private set
    private val shelfCovers by lazy {
        ShelfCoverLoader(viewModelScope, {uri->books.any {it.uri==uri}},
            {uri->libraryRenderObserver?.coverRequested(uri)},
            {uri->RustBridge.getShelfCover(dataDir, uri)?.let {Base64.decode(it, Base64.DEFAULT)}})
    }
    val coverCache get() = shelfCovers.cache
    internal var libraryRenderObserver: com.zhongbai233.epub.reader.ui.library.LibraryRenderObserver? = null
    internal var readerSelectionObserver: com.zhongbai233.epub.reader.ui.reader.ReaderSelectionObserver? = null

    // ---- 阅读状态 ----
    internal val progress = ReadingProgress(
        viewModelScope, prefs, library,
        onEntryChanged = { entry ->
            val index = books.indexOfFirst { it.uri == entry.uri }
            if (index >= 0) books[index] = entry
        },
        onNavigate = { closeReviewPanel(); selectChapter() },
        onError = { errorMessage = it },
    )
    private val opener = BookOpener(
        viewModelScope, library, dataDir,
        awaitStartup = { libraryStartup?.join() },
        reportError = { errorMessage = it },
        publish = ::showBook,
    )
    val currentBook get() = progress.book
    val currentChapter get() = progress.location.chapter
    val currentBlock get() = progress.location.block
    val currentCharOffset get() = progress.location.charOffset
    val currentPageLabel get() = progress.pageLabel
    val returnHistory get() = progress.history

    fun persistReadingSession() = progress.persist()
    fun goToPosition(chapter: Int, block: Int = 0, charOffset: Int = 0, remember: Boolean = true, scalarOffset: Boolean = false) {
        progress.jump(ReaderLocation(chapter, block, charOffset), remember = remember, scalarOffset = scalarOffset)
    }

    // ---- 阅读设置 ----
    var errorMessage by mutableStateOf<String?>(null)
        private set
    internal val settings = ReaderSettings(context, prefs, hasPreviousBook = progress.lastPath != null) {
        errorMessage = it
    }

    internal val annotations = ReaderAnnotations(context, viewModelScope) { errorMessage = it }
    internal val corrections = ReaderCorrections(context, prefs, viewModelScope) {
        errorMessage = I18n.t("csc.download_failed")
    }
    internal val contribution = CorrectionContribution(viewModelScope, dataDir)

    private fun selectChapter() {
        corrections.select(currentBook, currentChapter)
    }

    // ---- 段评状态 ----
    var reviewChapterIndices by mutableStateOf<Set<Int>>(emptySet())
        private set
    var chapterReviews by mutableStateOf<Map<Int, Int>>(emptyMap())
        private set
    var showReviewPanel by mutableStateOf(false)
    var reviewPanelChapter by mutableStateOf<Int?>(null)
    var reviewPanelAnchor by mutableStateOf<String?>(null)
    var reviewPanelShowAll by mutableStateOf(false)

    // ---- 加载与备份状态 ----
    val isLoading get() = opener.busy
    val loadingMessage get() = opener.message
    var backupBusy by mutableStateOf(false)
        private set
    val backupAvailable: Boolean get() = !backupBusy && !isLoading && currentBook == null && !github.running && !nearby.connecting
    suspend fun <T> backupFileOperation(block: suspend ()->T): T {
        check(backupAvailable) { I18n.t("backup.wait") }
        backupBusy=true
        try { return withContext(kotlinx.coroutines.NonCancellable) {block()} }
        finally {backupBusy=false}
    }
    suspend fun backupOperation(action: String, path: String, expected: String?=null): JSONObject = backupFileOperation {
            libraryStartup?.join()
            val result=withContext(Library.disk) {
                val request=JSONObject().put("action",action).put("path",path)
                if(expected!=null) request.put("expected_manifest",expected)
                val envelope=JSONObject(RustBridge.backupTools(dataDir,request.toString()) ?: error("Missing backup result"))
                check(envelope.optBoolean("ok")) {envelope.optString("error")}
                if(action=="restore") library.reload()
                envelope.getJSONObject("result")
            }
            if(action=="restore") { loadLibrary(); progress.libraryRestored() }
            result
    }
    suspend fun backupProgress(): JSONObject? = withContext(Dispatchers.IO) {
        runCatching { JSONObject(RustBridge.backupTools(dataDir,"{\"action\":\"status\"}") ?: return@runCatching null).optJSONObject("result") }.getOrNull()
    }
    // ---- 局域网共享 ----
    var autoStartSharing by mutableStateOf(prefs.getBoolean("auto_start_sharing", false))
        private set
    val sharingLogs = mutableStateListOf<String>()

    // ---- 更新状态 ----
    var updateInfo by mutableStateOf<UpdateChecker.UpdateInfo?>(null)
        private set
    var showUpdateDialog by mutableStateOf(false)
        private set
    var updateChecking by mutableStateOf(false)
        private set
    var updateCheckMessage by mutableStateOf<String?>(null)
        private set
    var updateDownloading by mutableStateOf(false)
        private set
    var updateDownloadProgress by mutableStateOf(0)
        private set
    var updateDownloadError by mutableStateOf<String?>(null)
        private set

    fun checkForUpdatesManually() {
        if (updateChecking) return
        updateChecking = true
        updateCheckMessage = null
        viewModelScope.launch {
            val outcome = UpdateChecker.check(BuildConfig.APP_VERSION_NAME)
            updateChecking = false
            if (outcome.info != null) {
                updateInfo = outcome.info
                // Verified in-app install is offered from AboutScreen; do not expose the browser-only dialog.
                showUpdateDialog = false
            } else {
                updateCheckMessage = if (outcome.failed) I18n.t("update.check_failed") else I18n.t("update.up_to_date")
            }
        }
    }

    fun consumeUpdateCheckMessage() {
        updateCheckMessage = null
    }

    /** Download, verify checksum + signer certificate, then hand the APK to the system installer. */
    fun downloadAndInstallUpdate(info: UpdateChecker.UpdateInfo) {
        if (updateDownloading) return
        updateDownloading = true
        updateDownloadProgress = 0
        updateDownloadError = null
        viewModelScope.launch {
            try {
                val verifiedApk = withContext(Dispatchers.IO) {
                    UpdateChecker.downloadAndVerify(context, info) { progress ->
                        updateDownloadProgress = progress
                    }
                }
                updateDownloadError = null
                UpdateChecker.installVerifiedApk(context, verifiedApk)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                updateDownloadError = I18n.tf1("update.failed", e.message ?: I18n.t("update.check_failed"))
            } finally {
                updateDownloading = false
            }
        }
    }

    internal val textImport = TextImportSession(viewModelScope, booksDir) { openFromPath(it) }

    // ---- 搜索状态 ----
    var showSearch by mutableStateOf(false)
    internal val search = BookSearch(viewModelScope) { path, query ->
        withContext(Dispatchers.IO) {
            val json = RustBridge.searchBook(path, query) ?: return@withContext null
            try {
                jsonParser.decodeFromString<List<SearchResult>>(json)
            } catch (_: kotlinx.serialization.SerializationException) {
                null
            }
        }
    }
    val bookSharing by lazy {
        com.zhongbai233.epub.reader.ui.library.BookShareModel(
            dataDir, beforeImport = { github.cancelWork() },
        ) { refreshLibrary() }
    }
    var receivingSharedBooks by mutableStateOf(false)
    internal val github: GithubSync = GithubSync(
        context, prefs, viewModelScope,
        library = object : GithubSyncLibrary {
            override val busy get() = isLoading || backupBusy
            override val anchor get() = progress.anchor
            override suspend fun awaitStartup() { libraryStartup?.join(); progress.awaitSaved() }
            override val catalog = this@ReaderViewModel.library
            override fun refresh() = refreshAfterSync()
            override fun applyPosition(position: ReaderLocation) = progress.applyRemote(position)
            override suspend fun reloadAnnotations() = annotations.reload()
        },
        onAccountChanged = { bookSharing.cancelAuthenticatedWork() },
        onLoginError = contribution::loginFailed,
    )

    internal val nearby = NearbySync(
        context, viewModelScope, busy = { backupBusy || isLoading }, log = ::addLog,
        refreshLibrary = ::refreshLibrary,
    )

    private fun addLog(msg: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val entry = "[$ts] $msg"
        android.util.Log.d("SHARE-DBG", entry)
        viewModelScope.launch(Dispatchers.Main) {
            sharingLogs.add(entry)
            if (sharingLogs.size > 200) sharingLogs.removeAt(0)
        }
    }

    private val jsonParser = Json { 
        ignoreUnknownKeys = true 
        classDiscriminator = "type" 
    }

    /** 已选自定义字体才需要启动期发现系统字体；内置字体无需扫描。 */
    private fun needsSystemFontDiscovery(): Boolean {
        val selected = listOf(settings.layout.fontFamily, settings.layout.latinFontFamily)
        return selected.any { it.isNotEmpty() && it !in BUILTIN_FONT_NAMES }
    }

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(1000)
                sampleActivity()
            }
        }
        // 默认内置字体不在启动期扫描系统字体；字体列表在选择器打开时按需发现。
        if (needsSystemFontDiscovery()) {
            settings.discoverFonts(viewModelScope)
        }
        if (autoStartSharing) {
            nearby.startServer()
        }
        // Dispatch rather than running Main.immediate inside this constructor:
        // cached IO can otherwise return inline before later fields are ready.
        libraryStartup = viewModelScope.launch(Dispatchers.Main) {
            try {
                withContext(Library.disk) { refreshShelfFromDisk() }
                loadLibrary()
                val lastUri = progress.lastPath
                // A book explicitly opened during startup is waiting for this job.
                // Resuming the old book here would cancel that pending request.
                if (lastUri != null && opener.canResumeAtStartup) {
                    openFromPath(lastUri, progress.lastChapter)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                addLog("Library load failed: ${failure.message}")
                errorMessage = I18n.t("library.error_read_failed")
            }
        }
        nearby.discovery.start()
        // 启动时检查更新：延后到首屏稳定后再请求，避免与书库首屏加载争抢资源
        viewModelScope.launch {
            delay(UPDATE_CHECK_DELAY_MS)
            val info = UpdateChecker.checkForUpdate(BuildConfig.APP_VERSION_NAME)
            if (info != null) {
                updateInfo = info
                showUpdateDialog = false
            }
        }

    }

    // ---- 书库管理 ----

    private suspend fun refreshShelfFromDisk() {
        val summary = importer.reloadAndScan()
        if (summary.failures > 0) addLog("Library scan: ${summary.failures} file(s) unavailable")
        val backfilled = backfillTaxonomyAfterImport()
        if (summary.imported > 0 || backfilled) library.reload()
    }

    /** Idempotent metadata backfill for newly imported books; call on Library.disk. */
    private fun backfillTaxonomyAfterImport(): Boolean = runCatching {
        val incompleteIds = library.books
            .filter { !it.taxonomyBackfilled }
            .map { it.id }
            .filter { it.isNotBlank() }
        if (incompleteIds.isEmpty()) return false
        val ids = org.json.JSONArray()
        incompleteIds.forEach { ids.put(it) }
        val request = JSONObject().put("action", "backfill").put("ids", ids).toString()
        val reply = JSONObject(RustBridge.bookTaxonomy(dataDir, request) ?: return false)
        if (!reply.getBoolean("ok")) {
            addLog("Taxonomy backfill failed: ${reply.optString("error")}")
            return false
        }
        reply.optJSONObject("result")?.optInt("updated", 0)?.let { it > 0 } ?: false
    }.getOrDefault(false)

    private fun loadLibrary() {
        val snapshot = library.shelf
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            classification = snapshot.classification
            taxonomy = snapshot.taxonomy
            if (books != snapshot.books) {
                books.clear()
                books.addAll(snapshot.books)
            }
        }
    }

    /** Public refresh: scan books dir for new files + apply progress + reload library UI */
    fun refreshLibrary(): Job {
        libraryRefresh?.takeIf { it.isActive }?.let { return it }
        return viewModelScope.launch {
            try {
                libraryStartup?.join()
                val original = progress.anchor
                val target = withContext(Library.disk) {
                    refreshShelfFromDisk()
                    syncedPosition(original.path)
                }
                loadLibrary()
                if (original == progress.anchor && target != null) progress.applyRemote(target)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { errorMessage = failure.message ?: I18n.t("common.error_unknown") }
        }.also { libraryRefresh = it }
    }

    /** Rust validates and commits selected records before notifying the native viewport. */
    private fun syncedPosition(openPath: String?): ReaderLocation? {
        val arr = org.json.JSONArray(RustBridge.getSyncedProgress(dataDir) ?: return null)
        if (arr.length() == 0) return null
        library.reload()
        for (i in 0 until arr.length()) {
            val remote = arr.getJSONObject(i)
            if (remote.getString("path") == openPath) {
                return ReaderLocation(remote.getInt("chapter"), remote.getInt("block"), remote.getInt("char_offset"))
            }
        }
        return null
    }

    /** Evaluate a smart shelf rule (call off the main thread, e.g. on Library.disk). */
    fun evaluateShelf(id: String): Set<String> = library.evaluateShelf(id)

    fun requestCover(uri: String) { shelfCovers.request(uri) }

    fun reportExportFailure(detail: String = "") { errorMessage = I18n.tf1("book.export_failed", detail) }

    fun renameBook(uri: String, title: String) = viewModelScope.launch {
        try {
            withContext(Library.disk) { library.rename(uri, title) }
            loadLibrary()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { errorMessage = error.message ?: I18n.t("common.error_unknown") }
    }

    fun categoriesAction(request: JSONObject, done: () -> Unit = {}) {
        if (categoriesBusy) return
        categoriesBusy = true; categoriesError = null
        viewModelScope.launch {
            try {
                withContext(Library.disk) {
                    val response = JSONObject(RustBridge.bookCategories(dataDir, request.toString()) ?: error("Missing category result"))
                    check(response.getBoolean("ok")) { response.optString("error") }
                    library.reload()
                }
                loadLibrary(); done()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val message = failure.message.orEmpty()
                categoriesError = if (message.startsWith("category.error_")) I18n.t(message) else message
            } finally { categoriesBusy = false }
        }
    }

    private fun taxonomyRun(done: () -> Unit = {}, block: () -> Unit) {
        if (taxonomyBusy) return
        taxonomyBusy = true; taxonomyError = null
        viewModelScope.launch {
            try {
                withContext(Library.disk) {
                    block()
                    library.reload()
                }
                loadLibrary(); done()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val msg = failure.message.orEmpty()
                taxonomyError = if (msg.startsWith("taxonomy.error_")) I18n.t(msg) else msg.ifEmpty { I18n.t("common.error_unknown") }
            } finally { taxonomyBusy = false }
        }
    }

    private fun taxonomyCall(request: JSONObject) {
        val response = JSONObject(RustBridge.bookTaxonomy(dataDir, request.toString()) ?: error("Missing taxonomy result"))
        check(response.getBoolean("ok")) { response.optString("error") }
    }

    fun taxonomyAction(request: JSONObject, done: () -> Unit = {}) = taxonomyRun(done) { taxonomyCall(request) }

    fun addAuthorToBook(bookId: String, name: String) = addAuthorToBooks(listOf(bookId), name)

    /** Create (or reuse) the author, then assign it to every selected book. */
    fun addAuthorToBooks(bookIds: List<String>, name: String) = taxonomyRun {
        val created = JSONObject(RustBridge.bookTaxonomy(dataDir, JSONObject().put("action", "author-create").put("name", name).toString()) ?: error("Missing taxonomy result"))
        check(created.getBoolean("ok")) { created.optString("error") }
        val authorId = created.getJSONObject("result").getString("id")
        val books = org.json.JSONArray(); bookIds.forEach { books.put(it) }
        taxonomyCall(JSONObject().put("action", "author-assign").put("id", authorId).put("books", books))
    }

    fun addTagToBook(bookId: String, name: String) = addTagToBooks(listOf(bookId), name)

    /** Create (or reuse by name) the tag, then assign it to every selected book. */
    fun addTagToBooks(bookIds: List<String>, name: String) = taxonomyRun {
        val create = JSONObject(RustBridge.bookTaxonomy(dataDir, JSONObject().put("action", "tag-create").put("name", name).toString()) ?: error("Missing taxonomy result"))
        val tagId: String = if (create.getBoolean("ok")) create.getJSONObject("result").getString("id") else {
            val list = JSONObject(RustBridge.bookTaxonomy(dataDir, JSONObject().put("action", "list").toString()) ?: error("Missing taxonomy result"))
            check(list.getBoolean("ok")) { list.optString("error") }
            val tags = list.getJSONObject("result").getJSONArray("tags")
            (0 until tags.length()).map { tags.getJSONObject(it) }.firstOrNull { it.optString("name").equals(name, ignoreCase = true) }?.optString("id")
                ?: error(create.optString("error"))
        }
        val books = org.json.JSONArray(); bookIds.forEach { books.put(it) }
        taxonomyCall(JSONObject().put("action", "tag-assign").put("id", tagId).put("books", books))
    }

    fun removeBook(entry: BookEntry) {
        removeBookByUri(entry.uri)
    }

    fun removeBookByUri(uri: String) {
        github.cancelWork()
        github.libraryChanged()
        viewModelScope.launch {
            try {
                if (withContext(Library.disk) { library.removeByUri(uri) }) {
                    coverCache.remove(uri)
                    progress.clearLastBookIfMatches(uri)
                    loadLibrary()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { errorMessage = failure.message ?: I18n.t("common.error_unknown") }
        }
    }

    fun removeBookByIndex(index: Int) {
        if (index in books.indices) {
            removeBookByUri(books[index].uri)
        }
    }

    fun importBooksFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val message = if (uris.size == 1) I18n.t("common.importing_book")
            else I18n.tf("common.importing_batch_books", uris.size.toString())
        opener.run(message, "common.error_import_failed_detail") {
            val summary = importer.importBatch(uris, progress = { index ->
                opener.showImportProgress(index, uris.size)
            }, text = textImport::open)
            withContext(Library.disk) {
                if (backfillTaxonomyAfterImport()) library.reload()
            }
            loadLibrary()
            val notice = summary.message()
            if (notice.isNotBlank()) Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
            if (summary.imported == 0) summary.firstFailure?.let {
                errorMessage = I18n.tf("common.error_import_failed_detail", it)
            }
        }
    }

    fun importFolderFromTree(treeUri: Uri) = viewModelScope.launch {
        val uris = withContext(Library.disk) {
            collectFolderUris(context, treeUri)
        }
        if (uris.isEmpty()) {
            Toast.makeText(context, I18n.t("ui.no_results"), Toast.LENGTH_SHORT).show()
        } else {
            importBooksFromUris(uris)
        }
    }

    fun openFromUri(uri: Uri) = opener.run {
        importer.open(uri, textImport::open) { opener.open(it) }
    }

    /** External ACTION_VIEW EPUB: stage via the importer, register into managed files/books (deduped by Rust), then open the private copy. */
    fun openExternalEpub(uri: Uri) = opener.run(
        label = I18n.t("common.importing_book"),
        failureKey = "common.error_import_failed_detail",
    ) {
        importer.open(uri, textImport::open) { staged ->
            opener.open(staged)
            withContext(Library.disk) {
                if (backfillTaxonomyAfterImport()) library.reload()
            }
            loadLibrary()
        }
    }

    fun performSearch() {
        currentBookUri?.let(search::submit)
    }

    private fun resetBookTools() {
        search.reset()
        showSearch = false
    }

    fun cancelPendingBookOpen() = opener.cancel()

    fun openFromPath(filePath: String, chapter: Int = 0) = opener.run {
        opener.open(File(filePath), chapter)
    }

    private fun showBook(result: OpenedBook) {
        resetBookTools()
        closeReviewPanel()
        reviewChapterIndices = result.reviewIndices
        chapterReviews = result.reviews
        progress.open(result)
        if (result.book.coverData != null) requestCover(result.entry.uri)
        loadLibrary()
        annotations.attach(result.entry, result.book)
        contribution.select(result.entry.id, result.entry.uri)
        selectChapter()
    }

    fun goToChapter(index: Int, remember: Boolean = true) {
        if (reviewChapterIndices.contains(index)) { openReviewPanel(index); return }
        goToPosition(index, remember = remember)
    }

    fun goBackChapter() = progress.back()
    fun nextChapter() = stepChapter(forward = true)
    fun prevChapter() = stepChapter(forward = false)

    private fun stepChapter(forward: Boolean) {
        val book = currentBook ?: return
        val next = adjacentChapter(currentChapter, forward, book.chapters.indices, reviewChapterIndices)
        if (next == null) {
            val message = if (forward) I18n.t("reader.at_last_chapter") else I18n.t("reader.at_first_chapter")
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return
        }
        progress.jump(ReaderLocation(next), remember = false)
        contribution.checkPrompt()
    }

    fun openReviewPanel(chapterIndex: Int, anchorId: String? = null) {
        showReviewPanel = true
        reviewPanelChapter = chapterIndex
        reviewPanelAnchor = anchorId
        reviewPanelShowAll = false
    }

    fun openReviewPanelForCurrentChapter() {
        val reviewCh = chapterReviews[currentChapter] ?: return
        showReviewPanel = true
        reviewPanelChapter = reviewCh
        reviewPanelAnchor = null
    }

    fun closeReviewPanel() {
        showReviewPanel = false
        reviewPanelChapter = null
        reviewPanelAnchor = null
        reviewPanelShowAll = false
    }


    fun updateAutoStartSharing(start: Boolean) {
        autoStartSharing = start
        prefs.edit().putBoolean("auto_start_sharing", start).apply()
    }

    fun closeBook() {
        opener.cancel()
        progress.close()
        annotations.detach()
        contribution.select(null, null)
        selectChapter()
        closeReviewPanel()
        reviewChapterIndices = emptySet()
        chapterReviews = emptyMap()
        resetBookTools()
    }

    fun dismissError() {
        errorMessage = null
    }

    fun dismissUpdateDialog() {
        showUpdateDialog = false
    }

    // ---- 存储路径 ----

    private val booksDir: String
        get() = File(context.filesDir, "books").also { it.mkdirs() }.absolutePath

    private val dataDir: String
        get() = context.filesDir.absolutePath

    fun exportFeedbackLogs(): String? {
        return try {
            val outDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "feedback_logs")
            outDir.mkdirs()
            val outFile = File(outDir, "feedback_log_${System.currentTimeMillis()}.txt")

            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val logsSnapshot = sharingLogs.toList()
            val booksSnapshot = books.toList()

            val report = buildString {
                appendLine("RustEpubReader Android Feedback Log")
                appendLine("generated_at=${java.util.Date()}")
                appendLine("package=${context.packageName}")
                appendLine("version_name=${pkgInfo.versionName ?: "unknown"}")
                appendLine("version_code=${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkgInfo)}")
                appendLine("device=${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                appendLine("android=${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
                appendLine("data_dir=$dataDir")
                appendLine("books_dir=$booksDir")
                appendLine("books_count=${booksSnapshot.size}")
                appendLine("sharing_server_running=${nearby.serverRunning}")
                appendLine("sharing_server_addr=${nearby.serverAddr}")
                appendLine("language=${settings.readerLanguage}")
                appendLine("----")
                appendLine("Books:")
                booksSnapshot.forEach {
                    appendLine("- ${it.title} | ${it.uri} | chapter=${it.lastChapter} | lastOpened=${it.lastOpened}")
                }
                appendLine("----")
                appendLine("Sharing Logs:")
                logsSnapshot.forEach { appendLine(it) }
            }

            outFile.writeText(report, Charsets.UTF_8)
            addLog("exportFeedbackLogs: ${outFile.absolutePath}")
            outFile.absolutePath
        } catch (e: Exception) {
            addLog("exportFeedbackLogs failed: ${e.message}")
            null
        }
    }

    private fun refreshAfterSync() {
        viewModelScope.launch {
            withContext(Library.disk) {
                if (backfillTaxonomyAfterImport()) library.reload()
            }
            loadLibrary()
            if (currentBookUri != null && library.books.none { it.uri == currentBookUri }) closeBook()
        }
    }

    override fun onCleared() {
        libraryRenderObserver = null
        cancelPendingBookOpen()
        bookSharing.close()
        activityTracker.close()
        github.close()
        super.onCleared()
        corrections.close()
        nearby.close()
        textImport.close()
    }
}
