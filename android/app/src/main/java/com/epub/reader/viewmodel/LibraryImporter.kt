package com.zhongbai233.epub.reader.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.zhongbai233.epub.reader.RustBridge
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.Library
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/** Only files created here can be handed to the TXT editor for deferred deletion. */
internal class StagedImport(private val directory: File) {
    private var owned: File? = null

    suspend fun <T> useSource(
        extension: String,
        source: () -> InputStream,
        process: suspend (File) -> T,
    ): T {
        try {
            val file = withContext(Dispatchers.IO) {
                directory.mkdirs()
                val destination = File.createTempFile("import_", ".$extension", directory)
                // Record ownership before opening the provider. Cancellation can discard
                // the return value of withContext even after the copy succeeded.
                owned = destination
                source().use { input ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                destination
            }
            return process(file)
        } finally {
            owned?.delete()
            owned = null
        }
    }

    fun handOff() { owned = null }
}

internal class ImportSummary {
    var imported = 0
    var skippedText = 0
    var failures = 0
    var firstFailure: String? = null
        private set

    suspend fun attempt(import: suspend () -> Unit) {
        try {
            import()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            failures++
            if (firstFailure == null) firstFailure = error.message ?: I18n.t("common.error_unknown")
        }
    }

    fun message() = buildList {
        if (imported > 0) add(I18n.tf("common.imported_books_count", imported.toString()))
        if (skippedText > 0) add(I18n.tf("common.skipped_txt_count", skippedText.toString()))
        if (failures > 0) add(I18n.tf("common.failed_count", failures.toString()))
    }.joinToString("，")
}

internal typealias OpenTextDocument = (file: File, title: String, onClose: () -> Unit) -> Unit

internal enum class ImportKind { Text, Markdown, Epub }

/** Decides how a picked document is handled; extensions win over provider MIME hints. */
internal fun importKind(displayName: String, mimeType: String?): ImportKind {
    val name = displayName.lowercase()
    val mime = mimeType?.trim()?.lowercase()
    return when {
        name.endsWith(".md") || name.endsWith(".markdown") -> ImportKind.Markdown
        name.endsWith(".txt") -> ImportKind.Text
        mime == "text/markdown" || mime == "text/x-markdown" -> ImportKind.Markdown
        mime == "text/plain" -> ImportKind.Text
        else -> ImportKind.Epub
    }
}

/** Fallback for extension-less names reported as text/plain: look for Markdown structure. */
internal fun looksLikeMarkdownSample(sample: String): Boolean {
    val head = sample.trimStart()
    if (head.startsWith("---\n") || head.startsWith("---\r\n")) return true
    var score = 0
    for (line in sample.lineSequence().take(60)) {
        val t = line.trim()
        if (t.startsWith("```") || Regex("^#{1,3}\\s+\\S").containsMatchIn(t)) score += 3
        if (t.startsWith("> [!")) score += 4
        if (Regex("^([-+*]|\\d+\\.)\\s+\\S").containsMatchIn(t)) score += 1
    }
    if (sample.contains("](")) score += 2
    return score >= 3
}

/** Supported extensions when importing a whole folder via SAF ACTION_OPEN_DOCUMENT_TREE. */
internal val FOLDER_IMPORT_EXTENSIONS = setOf("epub", "md", "markdown", "txt")

/** Recursively collect document Uris under a SAF tree Uri (bounded to avoid hangs). */
internal fun collectFolderUris(context: Context, treeUri: Uri, limit: Int = 2000): List<Uri> {
    val result = ArrayList<Uri>()
    val stack = ArrayDeque<String>()
    stack.add(DocumentsContract.getTreeDocumentId(treeUri))
    val cols = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    while (stack.isNotEmpty() && result.size < limit) {
        val parentId = stack.removeFirst()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val cursor = runCatching {
            context.contentResolver.query(children, cols, null, null, null)
        }.getOrNull() ?: continue
        cursor.use { c ->
            while (c.moveToNext() && result.size < limit) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: id
                val mime = c.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    stack.addLast(id)
                } else {
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext in FOLDER_IMPORT_EXTENSIONS) {
                        result.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
                    }
                }
            }
        }
    }
    return result
}

internal class LibraryImporter(private val context: Context, private val library: Library) {
    private val dataDir = context.filesDir
    private val directory = File(context.cacheDir, "imports")
    private val resolver get() = context.contentResolver

    private data class Source(val title: String, val kind: ImportKind)

    private suspend fun describe(uri: Uri) = withContext(Dispatchers.IO) {
        val column = OpenableColumns.DISPLAY_NAME
        val displayName = runCatching {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(column)) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        var kind = importKind(displayName, mime)
        if (kind == ImportKind.Text && !displayName.endsWith(".txt", ignoreCase = true)) {
            val sample = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    val read = input.read(buffer)
                    if (read > 0) String(buffer, 0, read, Charsets.UTF_8) else ""
                }
            }.getOrNull()
            if (sample != null && looksLikeMarkdownSample(sample)) kind = ImportKind.Markdown
        }
        Source(displayName.substringAfterLast('/').substringBeforeLast('.'), kind)
    }

    private fun read(uri: Uri) = resolver.openInputStream(uri)
        ?: error(I18n.t("common.error_read_file_failed"))

    /** Only the single-document picker transfers ownership to the TXT editor. */
    private suspend fun process(
        uri: Uri, source: Source,
        text: OpenTextDocument,
        epub: suspend (File) -> Unit,
    ) {
        val staged = StagedImport(directory)
        val extension = when (source.kind) {
            ImportKind.Text -> "txt"
            ImportKind.Markdown -> "md"
            ImportKind.Epub -> "epub"
        }
        staged.useSource(extension, { read(uri) }) { file ->
            if (source.kind == ImportKind.Text) {
                text(file, source.title) { file.delete() }
                staged.handOff()
            } else epub(file)
        }
    }

    suspend fun open(uri: Uri, text: OpenTextDocument, epub: suspend (File) -> Unit) =
        process(uri, describe(uri), text, epub)

    private fun register(file: File, fallback: String): String {
        val metadata = runCatching {
            RustBridge.readEpubMetadata(file.absolutePath)?.let(::JSONObject)
        }.getOrNull()
        val title = metadata?.optString("title")?.takeIf { it.isNotBlank() }
            ?: fallback.ifBlank { "Untitled" }
        val entry = library.registerBook(title, file.absolutePath)
        // Apply Markdown frontmatter author/tags to the shelf taxonomy (idempotent).
        if (file.extension.equals("md", true) || file.extension.equals("markdown", true)) {
            runCatching {
                val request = JSONObject()
                    .put("action", "md-frontmatter")
                    .put("books", org.json.JSONArray().put(entry.id))
                    .toString()
                RustBridge.bookTaxonomy(context.filesDir.absolutePath, request)
            }
        }
        return entry.uri
    }

    /** Refresh on IO. A file that disappears during scanning must not hide the rest of the shelf. */
    suspend fun reloadAndScan(): ImportSummary {
        library.reload()
        val summary = ImportSummary()
        val dir = File(dataDir, "books")
        val files = dir.listFiles { file -> file.isFile && file.extension.equals("epub", true) } ?: return summary
        if (files.isEmpty()) return summary
        val known = library.books.mapTo(mutableSetOf()) { it.uri }
        try {
            for (file in files) {
                if (file.absolutePath in known) continue
                currentCoroutineContext().ensureActive()
                summary.attempt {
                    known.add(register(file, file.nameWithoutExtension))
                    summary.imported++
                }
            }
        } finally {
            if (summary.imported > 0) library.reload()
        }
        return summary
    }

    suspend fun importBatch(
        uris: List<Uri>,
        progress: (Int) -> Unit,
        text: OpenTextDocument,
    ): ImportSummary {
        val summary = ImportSummary()
        try {
            uris.forEachIndexed { index, uri ->
                currentCoroutineContext().ensureActive()
                progress(index + 1)
                summary.attempt {
                    val source = describe(uri)
                    if (source.kind == ImportKind.Text && uris.size > 1) {
                        summary.skippedText++
                        return@attempt
                    }
                    process(uri, source, text) { file ->
                        withContext(Library.disk) {
                            register(file, source.title)
                            summary.imported++
                        }
                    }
                }
            }
        } finally {
            if (summary.imported > 0) withContext(NonCancellable + Library.disk) { library.reload() }
        }
        return summary
    }
}
