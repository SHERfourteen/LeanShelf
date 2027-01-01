// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.LibraryShelf
import com.zhongbai233.epub.reader.model.LibraryTaxonomy
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Smart shelf create/edit/delete with guided condition builder and raw rule editing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfManagerSheet(
    taxonomy: LibraryTaxonomy,
    busy: Boolean,
    error: String?,
    onAction: (JSONObject, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var editingId by remember { mutableStateOf<String?>(null) }
    var nameDraft by remember { mutableStateOf("") }
    var ruleDraft by remember { mutableStateOf("") }
    var field by remember { mutableStateOf("tag") }
    var valueDraft by remember { mutableStateOf("") }
    var joinOp by remember { mutableStateOf("AND") }
    var deleting by remember { mutableStateOf<LibraryShelf?>(null) }

    val resetEditor: (String?, String, String) -> Unit = { id, name, rule ->
        editingId = id
        nameDraft = name
        ruleDraft = rule
        valueDraft = ""
    }

    val fields = listOf(
        "tag" to I18n.t("shelf.field_tag"),
        "author" to I18n.t("shelf.field_author"),
        "status" to I18n.t("shelf.field_status"),
        "series" to I18n.t("shelf.field_series"),
        "publisher" to I18n.t("shelf.field_publisher"),
        "year" to I18n.t("shelf.field_year"),
    )
    val statuses = listOf(
        "unread" to I18n.t("taxonomy.status_unread"),
        "reading" to I18n.t("taxonomy.status_reading"),
        "finished" to I18n.t("taxonomy.status_finished"),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.88f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(I18n.t("shelf.manage"), style = MaterialTheme.typography.titleLarge)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

            Text(I18n.t("shelf.existing"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (taxonomy.shelves.isEmpty()) {
                Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            taxonomy.shelves.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.ruleJson, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(enabled = !busy, onClick = { resetEditor(item.id, item.name, item.ruleJson) }) {
                        Text(I18n.t("shelf.edit_short"))
                    }
                    TextButton(enabled = !busy, onClick = { deleting = item }) {
                        Text(I18n.t("taxonomy.delete_tag_short"))
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(I18n.t(if (editingId == null) "shelf.create" else "shelf.edit"), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                enabled = !busy, value = nameDraft, onValueChange = { nameDraft = it }, singleLine = true,
                label = { Text(I18n.t("shelf.name")) }, modifier = Modifier.fillMaxWidth(),
            )

            Text(I18n.t("shelf.field"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.forEach { (f, label) ->
                    FilterChip(
                        selected = field == f,
                        onClick = { field = f; valueDraft = "" },
                        label = { Text(label) },
                    )
                }
            }

            when (field) {
                "tag" -> {
                    if (taxonomy.tags.isEmpty()) {
                        Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        taxonomy.tags.forEach { tag ->
                            FilterChip(selected = valueDraft == tag.name, onClick = { valueDraft = tag.name }, label = { Text(tag.name) })
                        }
                    }
                }
                "author" -> {
                    if (taxonomy.authors.isEmpty()) {
                        Text(I18n.t("taxonomy.none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        taxonomy.authors.forEach { author ->
                            FilterChip(selected = valueDraft == author.name, onClick = { valueDraft = author.name }, label = { Text(author.name) })
                        }
                    }
                }
                "status" -> {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        statuses.forEach { (value, label) ->
                            FilterChip(selected = valueDraft == value, onClick = { valueDraft = value }, label = { Text(label) })
                        }
                    }
                }
                else -> {
                    OutlinedTextField(
                        value = valueDraft, onValueChange = { valueDraft = it }, singleLine = true,
                        label = { Text(I18n.t("shelf.value")) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = joinOp == "AND",
                    onClick = { joinOp = if (joinOp == "AND") "OR" else "AND" },
                    label = { Text(joinOp) },
                )
                TextButton(
                    enabled = !busy && valueDraft.trim().isNotEmpty(),
                    onClick = {
                        val raw = valueDraft.trim()
                        val formatted = if (raw.contains(' ')) Char(34).toString() + raw + Char(34) else raw
                        val term = field + "=" + formatted
                        ruleDraft = if (ruleDraft.isBlank()) term else ruleDraft.trim() + " " + joinOp + " " + term
                        if (field == "series" || field == "publisher" || field == "year") valueDraft = ""
                    },
                ) { Text(I18n.t("shelf.add_condition")) }
            }

            OutlinedTextField(
                enabled = !busy, value = ruleDraft, onValueChange = { ruleDraft = it }, minLines = 2,
                label = { Text(I18n.t("shelf.rule")) }, modifier = Modifier.fillMaxWidth(),
            )
            Text(I18n.t("shelf.rule_help"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = !busy && nameDraft.trim().isNotEmpty() && ruleDraft.trim().isNotEmpty(),
                    onClick = {
                        val id = editingId
                        val req = JSONObject().put("name", nameDraft.trim()).put("rule", ruleDraft.trim())
                        if (id == null) req.put("action", "shelf-create") else req.put("action", "shelf-update").put("id", id)
                        onAction(req) { resetEditor(null, "", "") }
                    },
                ) { Text(I18n.t("common.save")) }
                TextButton(enabled = !busy, onClick = { resetEditor(null, "", "") }) {
                    Text(I18n.t("settings.cancel"))
                }
            }

            TextButton(
                onClick = { scope.launch { sheet.hide(); onDismiss() } },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) { Text(I18n.t("manage.done")) }
        }
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(I18n.t("shelf.delete_title")) },
            text = { Text(target.name + " — " + I18n.t("shelf.delete_note")) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        onAction(JSONObject().put("action", "shelf-delete").put("id", target.id)) {
                            deleting = null
                            if (editingId == target.id) resetEditor(null, "", "")
                        }
                    },
                ) { Text(I18n.t("taxonomy.delete_tag_short")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(I18n.t("settings.cancel")) } },
        )
    }
}
