// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.model.BookClassification
import com.zhongbai233.epub.reader.model.BookEntry
import com.zhongbai233.epub.reader.model.LibraryTaxonomy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryFilterSheet(
    classification: BookClassification,
    taxonomy: LibraryTaxonomy,
    books: List<BookEntry>,
    filters: LibraryFilterSelection,
    matchedCount: Int? = null,
    onCategoryChange: (String?) -> Unit,
    onAuthorChange: (String?) -> Unit,
    onTagChange: (String?) -> Unit,
    onStatusChange: (String?) -> Unit,
    onShelfChange: (String?) -> Unit,
    onClear: () -> Unit,
    onManageCategories: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    @Suppress("UNUSED_VARIABLE") val languageVersion = I18n.version
    val usedAuthors = remember(taxonomy, books) { taxonomy.authors.filter { a -> books.any { b -> b.authors.any { it.id == a.id } } } }
    val usedTags = remember(taxonomy, books) { taxonomy.tags.filter { t -> books.any { b -> b.tags.any { it.id == t.id } } } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(I18n.t("ui.filter"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (matchedCount != null) {
                    Text(I18n.tf1("ui.filter_matched", matchedCount.toString()), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            FilterSectionTitle(I18n.t("taxonomy.status"))
            ChipScrollRow {
                listOf(
                    "unread" to I18n.t("taxonomy.status_unread"),
                    "reading" to I18n.t("taxonomy.status_reading"),
                    "finished" to I18n.t("taxonomy.status_finished"),
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = filters.status == value,
                        onClick = { onStatusChange(if (filters.status == value) null else value) },
                        label = { Text(label) },
                    )
                }
            }

            FilterSectionTitle(I18n.t("category.title"))
            ChipScrollRow {
                val categoryOptions = listOf(
                    I18n.t("ui.all_books") to (null as String?),
                    I18n.t("category.uncategorized") to "",
                ) + classification.categories.map { it.name to it.id }
                categoryOptions.forEach { (label, value) ->
                    FilterChip(
                        selected = filters.category == value,
                        onClick = { onCategoryChange(if (filters.category == value && value != null) null else value) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            TextButton(onClick = onManageCategories, modifier = Modifier.padding(bottom = 4.dp)) {
                Text(I18n.t("category.manage"))
            }

            if (usedAuthors.isNotEmpty()) {
                FilterSectionTitle(I18n.t("taxonomy.authors"))
                ChipScrollRow {
                    usedAuthors.forEach { author ->
                        FilterChip(
                            selected = filters.author == author.id,
                            onClick = { onAuthorChange(if (filters.author == author.id) null else author.id) },
                            label = { Text(author.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            if (usedTags.isNotEmpty()) {
                FilterSectionTitle(I18n.t("taxonomy.tags"))
                ChipScrollRow {
                    usedTags.forEach { tag ->
                        FilterChip(
                            selected = filters.tag == tag.id,
                            onClick = { onTagChange(if (filters.tag == tag.id) null else tag.id) },
                            label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            if (taxonomy.shelves.isNotEmpty()) {
                FilterSectionTitle(I18n.t("taxonomy.shelves"))
                ChipScrollRow {
                    taxonomy.shelves.forEach { shelf ->
                        FilterChip(
                            selected = filters.shelf == shelf.id,
                            onClick = { onShelfChange(if (filters.shelf == shelf.id) null else shelf.id) },
                            label = { Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onClear, enabled = filters.isActive) {
                    Text(I18n.t("taxonomy.clear"))
                }
                TextButton(onClick = onDismiss) { Text(I18n.t("manage.done")) }
            }
        }
    }
}

@Composable
private fun FilterSectionTitle(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
    )
}

@Composable
private fun ChipScrollRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
