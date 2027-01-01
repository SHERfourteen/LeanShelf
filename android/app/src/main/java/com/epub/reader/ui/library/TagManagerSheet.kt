// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookEntry
import com.zhongbai233.epub.reader.model.LibraryTag
import com.zhongbai233.epub.reader.model.LibraryTaxonomy
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Manage tag registry entries: rename, merge into another tag, or delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagManagerSheet(
    taxonomy: LibraryTaxonomy,
    books: List<BookEntry>,
    busy: Boolean,
    error: String?,
    onAction: (JSONObject, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf<LibraryTag?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var merging by remember { mutableStateOf<LibraryTag?>(null) }
    var mergeTarget by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<LibraryTag?>(null) }
    val counts = HashMap<String, Int>()
    books.forEach { b -> b.tags.forEach { counts[it.id] = (counts[it.id] ?: 0) + 1 } }
    val sortedTags = remember(taxonomy.tags) { taxonomy.tags.sortedBy { it.name.lowercase() } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(I18n.t("taxonomy.manage_tags"), style = MaterialTheme.typography.titleLarge)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (sortedTags.isEmpty()) {
                Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(sortedTags, key = { it.id }) { tag ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tag.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                I18n.count("taxonomy.tag_books", counts[tag.id] ?: 0),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { renameDraft = tag.name; renaming = tag }, enabled = !busy) {
                            Text(I18n.t("taxonomy.rename"))
                        }
                        TextButton(onClick = { mergeTarget = null; merging = tag }, enabled = !busy && sortedTags.size > 1) {
                            Text(I18n.t("taxonomy.merge"))
                        }
                        TextButton(onClick = { deleting = tag }, enabled = !busy) {
                            Text(I18n.t("taxonomy.delete_tag_short"))
                        }
                    }
                }
            }
            TextButton(
                onClick = { scope.launch { sheet.hide(); onDismiss() } },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) { Text(I18n.t("manage.done")) }
        }
    }

    renaming?.let { tag ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(I18n.t("taxonomy.rename_tag_title")) },
            text = {
                OutlinedTextField(
                    value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true,
                    label = { Text(I18n.t("taxonomy.tag_name")) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && renameDraft.trim().isNotEmpty(),
                    onClick = {
                        onAction(
                            JSONObject().put("action", "tag-rename").put("id", tag.id).put("name", renameDraft.trim())
                        ) { if (renaming?.id == tag.id) renaming = null }
                    },
                ) { Text(I18n.t("common.save")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(I18n.t("settings.cancel")) } },
        )
    }

    merging?.let { source ->
        val others = sortedTags.filter { it.id != source.id }
        AlertDialog(
            onDismissRequest = { merging = null },
            title = { Text(I18n.t("taxonomy.merge_tag_title")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(source.name, style = MaterialTheme.typography.bodyLarge)
                    Text(I18n.t("taxonomy.merge_tag_note"), style = MaterialTheme.typography.bodySmall)
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        others.forEach { target ->
                            Row(
                                Modifier.fillMaxWidth().clickable { mergeTarget = target.id }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = mergeTarget == target.id, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(target.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && mergeTarget != null,
                    onClick = {
                        val target = mergeTarget ?: return@TextButton
                        onAction(
                            JSONObject().put("action", "tag-merge").put("from", source.id).put("into", target)
                        ) { if (merging?.id == source.id) merging = null }
                    },
                ) { Text(I18n.t("taxonomy.merge")) }
            },
            dismissButton = { TextButton(onClick = { merging = null }) { Text(I18n.t("settings.cancel")) } },
        )
    }

    deleting?.let { tag ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(I18n.t("taxonomy.delete_tag_title")) },
            text = { Text(tag.name + " — " + I18n.t("taxonomy.delete_tag_note")) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        onAction(JSONObject().put("action", "tag-delete").put("id", tag.id)) { if (deleting?.id == tag.id) deleting = null }
                    },
                ) { Text(I18n.t("taxonomy.delete_tag_short")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(I18n.t("settings.cancel")) } },
        )
    }
}
