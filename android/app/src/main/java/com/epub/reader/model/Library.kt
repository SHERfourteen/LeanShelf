// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.model

import android.content.Context
import com.zhongbai233.epub.reader.RustBridge
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject

/**
 * Android 端书库管理器（Rust 驱动版）
 * - 所有持久化/迁移/去重/uuid.json 写入均交由 Rust core 统一处理
 * - Kotlin 仅保留轻量状态与 UI 友好接口
 */
class Library(private val context: Context, loadImmediately: Boolean = true) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val dataDir: String
        get() = context.filesDir.absolutePath

    companion object {
        // One FIFO for local writes, sync application and shelf reads, including
        // across activity recreation. Never put network work on this dispatcher.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        internal val disk = Dispatchers.IO.limitedParallelism(1)

        @Volatile private var taxonomyBackfilled = false
    }

    internal data class Shelf(
        val books: List<BookEntry> = emptyList(),
        val classification: BookClassification = BookClassification(),
        val taxonomy: LibraryTaxonomy = LibraryTaxonomy(),
    )

    @Volatile internal var shelf = Shelf()
        private set
    val books get() = shelf.books

    init {
        if (loadImmediately) load()
    }

    fun reload() { load() }

    /** One-shot backfill of author/tag registries from per-book metadata after upgrade. */
    private fun backfillTaxonomyOnce() {
        if (taxonomyBackfilled) return
        taxonomyBackfilled = true
        runCatching { RustBridge.bookTaxonomy(dataDir, "{\"action\":\"backfill\"}") }
    }

    private fun load() {
        backfillTaxonomyOnce()
        // Idempotently apply Obsidian frontmatter author/tags on every shelf load;
        // ACTION_VIEW imports and restores can otherwise leave some Markdown books untagged.
        // Pass explicit ids so Rust cores that require `books` also process the full shelf.
        runCatching {
            val entries = org.json.JSONArray(
                checkNotNull(RustBridge.loadLibrary(dataDir)) { "Unable to read library" }
            )
            val ids = org.json.JSONArray()
            for (i in 0 until entries.length()) {
                entries.getJSONObject(i).optString("id").takeIf { it.isNotEmpty() }?.let { ids.put(it) }
            }
            if (ids.length() == 0) return@runCatching
            val request = JSONObject().put("action", "md-frontmatter").put("books", ids).toString()
            val reply = JSONObject(RustBridge.bookTaxonomy(dataDir, request) ?: return@runCatching)
            check(reply.optBoolean("ok")) { reply.optString("error") }
        }
        // Re-read library.json after frontmatter updates so the shelf shows new authors/tags.
        val payload = checkNotNull(RustBridge.loadLibrary(dataDir)) { "Unable to read library" }
        // Parse before publishing: failed loads retain the currently displayed shelf.
        val loaded = json.decodeFromString<List<BookEntry>>(payload).sortedByDescending { it.lastOpened }
        val reply = org.json.JSONObject(RustBridge.bookCategories(dataDir, "{}") ?: error("Missing categories"))
        check(reply.getBoolean("ok")) { reply.optString("error") }
        val taxonomy = runCatching {
            val reply = JSONObject(RustBridge.bookTaxonomy(dataDir, "{\"action\":\"list\"}") ?: error("Missing taxonomy"))
            check(reply.getBoolean("ok")) { reply.optString("error") }
            json.decodeFromString<LibraryTaxonomy>(reply.getJSONObject("result").toString())
        }.getOrDefault(LibraryTaxonomy())
        shelf = Shelf(
            loaded, BookClassification.parse(reply.getJSONObject("result")),
            taxonomy,
        )
    }

    /** Evaluate a smart shelf rule through the Rust core and return matching book ids. */
    fun evaluateShelf(id: String): Set<String> {
        val request = JSONObject().put("action", "shelf-evaluate").put("id", id).toString()
        val reply = JSONObject(RustBridge.bookTaxonomy(dataDir, request) ?: return emptySet())
        if (!reply.optBoolean("ok")) return emptySet()
        val books = reply.optJSONObject("result")?.optJSONArray("books") ?: return emptySet()
        return (0 until books.length()).mapNotNull { i -> books.optString(i).takeIf { it.isNotEmpty() } }.toSet()
    }

    /** Batch callers reload the shelf once after all native commits. */
    internal fun registerBook(
        title: String,
        uri: String,
        chapter: Int = 0,
        chapterTitle: String? = null,
    ): BookEntry {
        val result = RustBridge.addOrUpdateBook(
            dataDir,
            title,
            uri,
            chapter,
            chapterTitle ?: ""
        )

        return json.decodeFromString<BookEntry>(
            checkNotNull(result) { "Cannot save book" }
        )
    }

    fun rename(uri: String, title: String) {
        val result = org.json.JSONObject(RustBridge.renameBook(dataDir, uri, title) ?: error("Reader core returned no result"))
        check(result.optBoolean("ok")) { result.optString("error") }
        load()
    }

    fun removeByUri(uri: String): Boolean {
        val removed = RustBridge.removeBookByPath(dataDir, uri)
        if (removed) {
            load()
        }
        return removed
    }

    fun updatePosition(
        uri: String,
        chapter: Int,
        chapterTitle: String? = null,
        block: Int = 0,
        charOffset: Int,
        editedAt: Long,
    ) {
        val safeBlock = block.coerceAtLeast(0)
        val safeOffset = charOffset.coerceAtLeast(0)
        val recorded = RustBridge.updatePosition(
            dataDir,
            uri,
            chapter,
            chapterTitle ?: "",
            safeBlock,
            safeOffset,
            editedAt,
        )
        // Rust rejects an older event when a remote edit won during the queue wait.
        // Do not manufacture an in-memory position that was never committed.
        if (!recorded) return
        val idx = books.indexOfFirst { it.uri == uri }
        if (idx >= 0) {
            val previous = books[idx]
            val updated = previous.copy(
                lastChapter = chapter,
                lastBlock = safeBlock,
                lastCharOffset = safeOffset,
                lastChapterTitle = chapterTitle ?: previous.lastChapterTitle,
                lastOpened = if (previous.lastChapter != chapter || previous.lastBlock != safeBlock || previous.lastCharOffset != safeOffset) editedAt else previous.lastOpened
            )
            shelf = shelf.copy(books = books.toMutableList().also { it[idx] = updated })
        }
    }
}
