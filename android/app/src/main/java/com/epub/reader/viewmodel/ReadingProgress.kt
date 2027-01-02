package com.zhongbai233.epub.reader.viewmodel

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A sync result belongs to one open session, local revision and navigation request. */
internal data class ReadingAnchor(val path: String?, val revision: Long, val navigation: Int) {
    fun accepts(current: ReadingAnchor, offeredPath: String) =
        offeredPath.isNotBlank() && offeredPath == path && this == current
}

internal fun resumeLocation(entry: BookEntry, chapter: Int, source: Chapter): ReaderLocation {
    if (entry.lastChapter != chapter) return ReaderLocation(chapter)
    if (entry.lastBlock !in source.blocks.indices) {
        return ReaderLocation(chapter, entry.lastBlock.coerceIn(0, source.blocks.lastIndex.coerceAtLeast(0)))
    }
    val text = readerSourceText(source.blocks[entry.lastBlock])
    return ReaderLocation(chapter, entry.lastBlock, utf16TextOffset(text, entry.lastCharOffset))
}

/**
 * Throttles publication of scroll-only location changes (same chapter and block, only
 * [ReaderLocation.charOffset] differs) so scrolling does not invalidate every reader
 * each frame. Block/chapter changes and navigation bypass this and reset it. The latest
 * deferred value is retained so the final position is never lost.
 */
internal class ScrollLocationThrottle(
    private val minIntervalMs: Long,
    private val now: () -> Long,
) {
    private var lastPublishedAt = Long.MIN_VALUE
    private var pending: ReaderLocation? = null

    val pendingLocation: ReaderLocation? get() = pending

    /** Milliseconds until a deferred location may be published; 0 when ready now. */
    fun delayUntilReady(): Long {
        if (lastPublishedAt == Long.MIN_VALUE) return 0L
        return (minIntervalMs - (now() - lastPublishedAt)).coerceAtLeast(0L)
    }

    /** Returns the location to publish now, or null when [next] must wait for the window. */
    fun offer(next: ReaderLocation): ReaderLocation? {
        if (delayUntilReady() > 0L) {
            pending = next
            return null
        }
        pending = null
        lastPublishedAt = now()
        return next
    }

    /** Returns the deferred location once its window elapsed, otherwise null. */
    fun takeReady(): ReaderLocation? {
        val deferred = pending ?: return null
        if (delayUntilReady() > 0L) return null
        pending = null
        lastPublishedAt = now()
        return deferred
    }

    /** Drops deferred state after an immediate publish or discard. */
    fun reset() {
        pending = null
        lastPublishedAt = now()
    }
}

/** Main-thread owner of the active book, its UTF-16 cursor, jump history and sync revisions. */
internal class ReadingProgress(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val library: Library,
    private val onEntryChanged: (BookEntry) -> Unit,
    private val onNavigate: () -> Unit,
    private val onError: (String) -> Unit,
) {
    companion object {
        private const val LAST_BOOK_URI = "last_book_uri"
        private const val LAST_BOOK_CHAPTER = "last_book_chapter"
        private const val SCROLL_LOCATION_THROTTLE_MS = 130L
        private val json = Json { ignoreUnknownKeys = true }
    }

    var book by mutableStateOf<EpubBook?>(null)
        private set
    var uri: String? = null
        private set
    var location by mutableStateOf(ReaderLocation(0))
        private set
    var pageLabel by mutableStateOf("")
    var history by mutableStateOf<List<ReaderReturnPoint>>(emptyList())
        private set
    var positionRevision by mutableIntStateOf(0)
        private set
    var navigationPulse by mutableIntStateOf(0)
        private set
    private var lastSaved: ReaderLocation? = null
    private var saving: Job? = null
    private data class Edit(val target: ReaderLocation, val editedAt: Long)
    private class SaveSession {
        val queued = AtomicReference<Edit?>(null)
        // Only Main touches the generation. A later writer may already have
        // taken its edit by the time an earlier callback returns to Main.
        var generation = 0L
    }
    private var writes = SaveSession()
    private var revision = 0L
    private val scrollThrottle = ScrollLocationThrottle(SCROLL_LOCATION_THROTTLE_MS) { System.nanoTime() / 1_000_000L }
    private var scrollFlush: Job? = null

    private fun cancelScrollFlush() {
        scrollFlush?.cancel()
        scrollFlush = null
    }

    private fun discardScrollLocation() {
        cancelScrollFlush()
        scrollThrottle.reset()
    }

    /** Publishes and saves any deferred scroll position immediately. */
    private fun flushScrollLocation() {
        cancelScrollFlush()
        val deferred = scrollThrottle.pendingLocation
        scrollThrottle.reset()
        if (deferred != null) location = deferred
        save()
    }

    private fun scheduleScrollFlush() {
        if (scrollFlush?.isActive == true) return
        scrollFlush = scope.launch {
            while (true) {
                val wait = scrollThrottle.delayUntilReady()
                if (wait > 0L) delay(wait)
                val deferred = scrollThrottle.takeReady() ?: break
                if (book != null && uri != null && location != deferred) {
                    location = deferred
                    save()
                }
                break
            }
        }
    }

    suspend fun awaitSaved() {
        flushScrollLocation()
        saving?.join()
    }

    private var generation = 0
    private var pending: Job? = null
    private var remotePending = false
    val anchor get() = ReadingAnchor(uri, revision, generation)
    val lastPath get() = prefs.getString(LAST_BOOK_URI, null)
    val lastChapter get() = prefs.getInt(LAST_BOOK_CHAPTER, 0)
    private var historyKey = ""

    private fun invalidateJump() {
        generation++
        pending?.cancel()
        pending = null
        remotePending = false
    }

    fun libraryRestored() { revision++ }

    fun open(result: OpenedBook) {
        flushScrollLocation()
        invalidateJump()
        revision++
        val entry = result.entry
        historyKey = "reading_return_history." + entry.id.ifEmpty { entry.uri }
        history = if (lastPath == entry.uri) {
            runCatching {
                json.decodeFromString<List<ReaderReturnPoint>>(prefs.getString(historyKey, null) ?: "[]").takeLast(16)
            }.getOrDefault(emptyList())
        } else emptyList()
        uri = entry.uri
        book = result.book
        location = result.position
        writes = SaveSession() // A new session must not suppress the old book's final write.
        lastSaved = location
        pageLabel = ""
        positionRevision++
        rememberChapter(entry)
    }

    fun clearLastBookIfMatches(path: String) {
        if (lastPath == path) prefs.edit().remove(LAST_BOOK_URI).remove(LAST_BOOK_CHAPTER).apply()
    }

    fun close() {
        val path = uri ?: return
        if (!remotePending) flushScrollLocation() else discardScrollLocation()
        invalidateJump()
        prefs.edit().remove(historyKey).apply()
        clearLastBookIfMatches(path)
        history = emptyList()
        book = null
        uri = null
        location = ReaderLocation(0)
        pageLabel = ""
    }

    private fun rememberChapter(entry: BookEntry) {
        if (lastPath == entry.uri && lastChapter == location.chapter) return
        prefs.edit().putString(LAST_BOOK_URI, entry.uri).putInt(LAST_BOOK_CHAPTER, location.chapter).apply()
    }

    private fun persistHistory() {
        prefs.edit().putString(historyKey, json.encodeToString(history)).apply()
    }

    fun persist() {
        if (book == null) return
        if (!remotePending) flushScrollLocation() else save()
        persistHistory()
    }

    fun back() {
        val previous = history.lastOrNull() ?: return
        jump(previous.location, remember = false, returning = true)
    }

    fun jump(
        requested: ReaderLocation,
        remember: Boolean = true,
        remote: Boolean = false,
        returning: Boolean = false,
        scalarOffset: Boolean = false,
    ) {
        val publication = book ?: return
        val chapter = requested.chapter
        if (chapter !in publication.chapters.indices) return
        flushScrollLocation()
        invalidateJump()
        val request = anchor
        remotePending = remote
        pending = scope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    val source = publication.chapters.checkedChapter(chapter)
                    val block = requested.block.coerceIn(0, source.blocks.lastIndex.coerceAtLeast(0))
                    val text = readerSourceText(source.blocks.getOrNull(block))
                    val offset = if (scalarOffset) utf16TextOffset(text, requested.charOffset)
                        else requested.charOffset.coerceIn(0, text.length)
                    ReaderLocation(chapter, block, offset)
                }
                if (generation != request.navigation || (remote && request != anchor)) return@launch
                discardScrollLocation()
                if (target == location) {
                    if (returning && history.lastOrNull()?.location == requested) {
                        history = history.dropLast(1)
                        persistHistory()
                    }
                    return@launch
                }
                if (returning) {
                    if (history.lastOrNull()?.location != requested) return@launch
                    history = history.dropLast(1)
                } else if (remember) {
                    val title = publication.chapterTitles.getOrNull(location.chapter).orEmpty()
                    history = recordReaderJump(history, ReaderReturnPoint(location, title, pageLabel), target)
                }
                location = target
                if (remember || returning || remote) {
                    positionRevision++
                    navigationPulse++
                }
                if (remote) {
                    lastSaved = target
                    library.books.firstOrNull { it.uri == uri }?.let(::rememberChapter)
                } else save()
                persistHistory()
                onNavigate()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == request.navigation) onError(failure.message ?: I18n.t("common.error_unknown"))
            } finally {
                if (generation == request.navigation) remotePending = false
            }
        }
    }

    fun applyRemote(target: ReaderLocation): Boolean {
        val current = book ?: return false
        if (target.chapter !in current.chapters.indices) return false
        val currentLocation = scrollThrottle.pendingLocation ?: location
        if (target.chapter == currentLocation.chapter && target.block == currentLocation.block) {
            val source = current.chapters[currentLocation.chapter].blocks.getOrNull(currentLocation.block)
            if (unicodeScalarOffset(readerSourceText(source), currentLocation.charOffset) == target.charOffset) {
                // A newer offer can point back at the visible page while the
                // previous remote chapter is still being decoded.
                if (remotePending) invalidateJump()
                return true
            }
        }
        jump(target, remote = true, scalarOffset = true)
        return true
    }

    fun update(block: Int, charOffset: Int) {
        val chapter = book?.chapters?.getOrNull(location.chapter) ?: return
        val next = ReaderLocation(location.chapter, block.coerceIn(0, chapter.blocks.lastIndex.coerceAtLeast(0)), charOffset.coerceAtLeast(0))
        if ((scrollThrottle.pendingLocation ?: location) == next) return
        if (remotePending) invalidateJump()
        if (next.block == location.block) {
            // Same chapter and block: only the character offset moved, so coalesce
            // rapid scroll updates while always retaining the latest position.
            val publish = scrollThrottle.offer(next)
            if (publish != null) {
                cancelScrollFlush()
                location = publish
                save()
            } else {
                scheduleScrollFlush()
            }
            return
        }
        discardScrollLocation()
        location = next
        save()
    }

    private fun save() {
        val path = uri ?: return
        val publication = book ?: return
        val target = location
        if (target == lastSaved) return
        val entry = library.books.firstOrNull { it.uri == path } ?: return
        val session = writes
        val edit = Edit(target, System.currentTimeMillis())
        lastSaved = target
        revision++
        rememberChapter(entry)
        // One active write and one replaceable slot per open session. An
        // occupied slot already has a worker queued on Library.disk.
        if (session.queued.getAndSet(edit) != null) return
        val writer = ++session.generation
        saving = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(NonCancellable + Library.disk) {
                    val latest = checkNotNull(session.queued.getAndSet(null))
                    val (chapter, block, offset) = latest.target
                    val source = publication.chapters.checkedChapter(chapter)
                    val scalar = unicodeScalarOffset(readerSourceText(source.blocks.getOrNull(block)), offset)
                    library.updatePosition(path, chapter, source.title, block, scalar, latest.editedAt)
                }
                if (session.generation == writer) library.books.firstOrNull { it.uri == path }?.let(onEntryChanged)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (session.generation == writer) {
                    if (writes === session) lastSaved = null
                    onError(I18n.t("reader.error_save_book_failed"))
                }
            }
        }
    }
}
