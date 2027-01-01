// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookEntry
import com.zhongbai233.epub.reader.model.LibraryTaxonomy
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Book details and metadata editing: status, authors, tags, publisher, series and year. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookDetailSheet(
    book: BookEntry,
    taxonomy: LibraryTaxonomy,
    busy: Boolean,
    error: String?,
    onAction: (JSONObject, () -> Unit) -> Unit,
    onAddAuthor: (String, String) -> Unit,
    onAddTag: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var publisher by remember(book.id) { mutableStateOf(book.publisher ?: "") }
    var series by remember(book.id) { mutableStateOf(book.series ?: "") }
    var pubYear by remember(book.id) { mutableStateOf(book.pubYear?.toString() ?: "") }
    var newAuthor by remember(book.id) { mutableStateOf("") }
    var newTag by remember(book.id) { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(book.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

            DetailSectionLabel(I18n.t("taxonomy.status"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "unread" to I18n.t("taxonomy.status_unread"),
                    "reading" to I18n.t("taxonomy.status_reading"),
                    "finished" to I18n.t("taxonomy.status_finished"),
                ).forEach { (status, label) ->
                    FilterChip(
                        selected = book.status == status,
                        onClick = {
                            onAction(
                                JSONObject().put("action", "book-status")
                                    .put("books", JSONArray().put(book.id))
                                    .put("status", status)
                            ) {}
                        },
                        label = { Text(label) },
                    )
                }
            }

            DetailSectionLabel(I18n.t("taxonomy.authors"))
            if (book.authors.isEmpty()) {
                Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            book.authors.forEach { author ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (author.role.isNotBlank() && author.role != "aut") "${author.name} (${author.role})" else author.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = {
                        onAction(
                            JSONObject().put("action", "author-unassign").put("id", author.id)
                                .put("books", JSONArray().put(book.id))
                        ) {}
                    }) { Text(I18n.t("taxonomy.remove")) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newAuthor, onValueChange = { newAuthor = it }, singleLine = true,
                    label = { Text(I18n.t("taxonomy.add_author")) }, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = newAuthor.isNotBlank() && !busy, onClick = {
                    val name = newAuthor.trim(); newAuthor = ""; onAddAuthor(book.id, name)
                }) { Text(I18n.t("taxonomy.add")) }
            }

            DetailSectionLabel(I18n.t("taxonomy.tags"))
            if (book.tags.isEmpty()) {
                Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            book.tags.forEach { tag ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tag.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        onAction(
                            JSONObject().put("action", "tag-unassign").put("id", tag.id)
                                .put("books", JSONArray().put(book.id))
                        ) {}
                    }) { Text(I18n.t("taxonomy.remove")) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newTag, onValueChange = { newTag = it }, singleLine = true,
                    label = { Text(I18n.t("taxonomy.add_tag")) }, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = newTag.isNotBlank() && !busy, onClick = {
                    val name = newTag.trim(); newTag = ""; onAddTag(book.id, name)
                }) { Text(I18n.t("taxonomy.add")) }
            }

            DetailSectionLabel(I18n.t("taxonomy.publisher"))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = publisher, onValueChange = { publisher = it }, singleLine = true,
                    label = { Text(I18n.t("taxonomy.publisher")) }, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = !busy && publisher.trim() != (book.publisher ?: ""), onClick = {
                    onAction(
                        JSONObject().put("action", "book-metadata").put("id", book.id)
                            .put("publisher", publisher.trim())
                    ) {}
                }) { Text(I18n.t("common.save")) }
            }

            DetailSectionLabel(I18n.t("taxonomy.series"))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = series, onValueChange = { series = it }, singleLine = true,
                    label = { Text(I18n.t("taxonomy.series")) }, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = !busy && series.trim() != (book.series ?: ""), onClick = {
                    onAction(
                        JSONObject().put("action", "book-metadata").put("id", book.id)
                            .put("series", series.trim())
                    ) {}
                }) { Text(I18n.t("common.save")) }
            }

            DetailSectionLabel(I18n.t("taxonomy.pub_year"))
            val parsedYear = pubYear.trim().toIntOrNull()
            val yearValid = pubYear.isBlank() || (parsedYear != null && parsedYear in 1000..2999)
            val yearChanged = pubYear.trim() != (book.pubYear?.toString() ?: "")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pubYear, onValueChange = { input -> if (input.all { ch -> ch.isDigit() } && input.length <= 4) pubYear = input },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(I18n.t("taxonomy.pub_year")) }, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = !busy && yearValid && yearChanged, onClick = {
                    onAction(
                        JSONObject().put("action", "book-metadata").put("id", book.id)
                            .put("pub_year", if (pubYear.isBlank()) JSONObject.NULL else (parsedYear ?: JSONObject.NULL))
                    ) {}
                }) { Text(I18n.t("common.save")) }
            }
            if (!yearValid) {
                Text(I18n.t("taxonomy.year_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { scope.launch { sheet.hide(); onDismiss() } }, modifier = Modifier.fillMaxWidth()) {
                Text(I18n.t("manage.done"))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DetailSectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
