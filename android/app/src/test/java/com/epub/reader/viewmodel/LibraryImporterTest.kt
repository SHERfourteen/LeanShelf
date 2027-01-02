package com.zhongbai233.epub.reader.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class LibraryImporterTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun failedCopyIsCleanedAndLaterBooksStillImport() = runBlocking {
        val directory = temp.newFolder()
        val summary = ImportSummary()
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("provider disconnected")
        }
        summary.attempt {
            StagedImport(directory).useSource("epub", { broken }) { fail("incomplete EPUB") }
        }
        summary.attempt {
            StagedImport(directory).useSource("epub", { "second".byteInputStream() }) {
                assertEquals("second", it.readText())
                summary.imported++
            }
        }
        assertEquals("provider disconnected", summary.firstFailure)
        assertEquals(1, summary.failures)
        assertEquals(1, summary.imported)
        assertEquals(0, directory.listFiles()!!.size)
    }

    @Test fun cancellingTheConsumerDiscardsItsFileAndIsNotAnImportFailure() = runBlocking {
        val directory = temp.newFolder()
        val ready = CompletableDeferred<File>()
        val summary = ImportSummary()
        var cancelled = false
        val job = launch {
            try {
                summary.attempt {
                    StagedImport(directory).useSource("epub", { "sample".byteInputStream() }) {
                        ready.complete(it)
                        awaitCancellation()
                    }
                }
            } catch (failure: CancellationException) {
                cancelled = true
                throw failure
            }
        }
        val file = ready.await()
        assertTrue(file.isFile)
        job.cancelAndJoin()
        assertTrue(cancelled)
        assertFalse(file.exists())
        assertEquals(0, summary.failures)
    }

    @Test fun markdownDocumentsStageAsMarkdownAndAreNotTreatedAsTxt() {
        assertEquals(ImportKind.Markdown, importKind("notes.md", null))
        assertEquals(ImportKind.Markdown, importKind("Notes.MARKDOWN", "application/octet-stream"))
        assertEquals(ImportKind.Markdown, importKind("42", "text/markdown"))
        assertEquals(ImportKind.Markdown, importKind("42", "text/x-markdown"))
        assertEquals(ImportKind.Text, importKind("chapter.txt", "text/plain"))
        assertEquals(ImportKind.Text, importKind("42", "text/plain"))
        assertEquals(ImportKind.Epub, importKind("book.epub", "application/epub+zip"))
        assertEquals(ImportKind.Epub, importKind("book", null))
    }

    @Test fun textEditorOwnsOnlyTheCopyItExplicitlyAccepts() = runBlocking {
        val source = temp.newFile("original.txt").apply { writeText("chapter") }
        val directory = temp.newFolder()
        val staged = StagedImport(directory)
        val copy = staged.useSource("txt", source::inputStream) { file ->
            staged.handOff()
            file
        }
        assertEquals(source.readText(), copy.readText())
        assertTrue(copy.delete())
        assertTrue(source.isFile)
    }
}
