// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
//! Library taxonomy: author/tag registries, smart shelves and reading status.
//!
//! Everything lives in the same `library.json` catalog as `categories`, so the
//! existing root lease (`access::lock`) and atomic save keep taxonomy consistent
//! with reading progress and imports.

use super::{
    access, Author, AuthorRef, BookConfig, BookEntry, Library, ReadingStatus, Shelf, Tag, TagRef,
    TagSource,
};
use serde_json::{json, Value};
use std::collections::HashSet;
use unicode_normalization::UnicodeNormalization;

const MAX_ENTRIES: usize = 10_000;

/// Normalise a display name: NFKC, trim and collapse whitespace.
pub fn normalize_name(raw: &str) -> String {
    raw.nfkc()
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

/// Sort key: plain pinyin for Han characters, lowercased otherwise.
pub fn sort_key(name: &str) -> String {
    use pinyin::ToPinyin;
    let mut out = String::with_capacity(name.len() * 2);
    for ch in name.chars() {
        match ch.to_pinyin() {
            Some(py) => out.push_str(py.plain()),
            None => out.extend(ch.to_lowercase()),
        }
    }
    out
}

/// Find or create an author registry entry, returning its id.
pub fn ensure_author(library: &mut Library, raw: &str) -> Option<String> {
    let name = normalize_name(&crate::epub::parser::clean_author_name(raw));
    if name.is_empty() {
        return None;
    }
    let lower = name.to_lowercase();
    if let Some(existing) = library.authors.iter().find(|a| {
        a.name.to_lowercase() == lower || a.aliases.iter().any(|al| al.to_lowercase() == lower)
    }) {
        return Some(existing.id.clone());
    }
    if library.authors.len() >= MAX_ENTRIES {
        return None;
    }
    let id = uuid::Uuid::new_v4().to_string();
    library.authors.push(Author {
        id: id.clone(),
        name: name.clone(),
        sort_key: sort_key(&name),
        aliases: Vec::new(),
    });
    Some(id)
}

/// Find or create a tag registry entry (case-insensitive name/alias match).
pub fn ensure_tag(library: &mut Library, raw: &str) -> Option<String> {
    let name = normalize_name(raw);
    if name.is_empty() {
        return None;
    }
    let lower = name.to_lowercase();
    if let Some(existing) = library.tags.iter().find(|t| {
        t.name.to_lowercase() == lower || t.aliases.iter().any(|a| a.to_lowercase() == lower)
    }) {
        return Some(existing.id.clone());
    }
    if library.tags.len() >= MAX_ENTRIES {
        return None;
    }
    let id = uuid::Uuid::new_v4().to_string();
    library.tags.push(Tag {
        id: id.clone(),
        name,
        color: None,
        parent_id: None,
        aliases: Vec::new(),
    });
    Some(id)
}

fn require_id(request: &Value) -> Result<String, String> {
    request["id"]
        .as_str()
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .ok_or_else(|| "taxonomy.error_missing".to_string())
}

fn valid_name(raw: &str) -> Result<String, String> {
    let name = normalize_name(raw);
    if name.is_empty() || name.chars().count() > 60 || name.chars().any(char::is_control) {
        return Err("taxonomy.error_name".into());
    }
    Ok(name)
}

fn requested_books(library: &Library, request: &Value) -> Result<Vec<String>, String> {
    let ids = request["books"].as_array().ok_or("taxonomy.error_books")?;
    let mut out = Vec::with_capacity(ids.len());
    for value in ids {
        let id = value.as_str().ok_or("taxonomy.error_books")?;
        if !library.books.iter().any(|b| b.id == id) {
            return Err("taxonomy.error_books".into());
        }
        out.push(id.to_string());
    }
    Ok(out)
}

fn parse_status(value: &str) -> Option<ReadingStatus> {
    match value {
        "unread" => Some(ReadingStatus::Unread),
        "reading" => Some(ReadingStatus::Reading),
        "finished" => Some(ReadingStatus::Finished),
        _ => None,
    }
}

fn status_str(status: ReadingStatus) -> &'static str {
    match status {
        ReadingStatus::Unread => "unread",
        ReadingStatus::Reading => "reading",
        ReadingStatus::Finished => "finished",
    }
}

/// One locked read/modify/write for authors, tags, smart shelves, status and
/// metadata edits. Mirrors `categories::command` so callers share one pattern.
pub fn command(root: &str, request: &Value) -> Result<Value, String> {
    let _lease = access::lock(root)?;
    let mut library = Library::load_from(root)?;
    let action = request["action"].as_str().unwrap_or("list");
    let mut dirty = false;

    let result = match action {
        "list" => json!({
            "authors": &library.authors,
            "tags": &library.tags,
            "shelves": &library.shelves,
        }),
        "backfill" => {
            let only_ids: Option<Vec<String>> = match request.get("ids") {
                Some(value) if !value.is_null() => Some(
                    value
                        .as_array()
                        .ok_or("taxonomy.error_books")?
                        .iter()
                        .filter_map(|v| v.as_str().map(str::to_string))
                        .collect(),
                ),
                _ => None,
            };
            let outcome = backfill_selected(&mut library, root, only_ids.as_deref())?;
            dirty = outcome.metadata_updated > 0 || outcome.newly_marked > 0;
            json!({ "updated": outcome.metadata_updated })
        }
        "md-frontmatter" => {
            let ids = match request.get("books") {
                Some(value) if !value.is_null() => requested_books(&library, request)?,
                _ => Vec::new(),
            };
            let updated = apply_md_frontmatter(&mut library, &ids);
            dirty = updated > 0;
            json!({ "updated": updated })
        }
        "author-rename" => {
            let id = require_id(request)?;
            let name = valid_name(request["name"].as_str().unwrap_or_default())?;
            let lower = name.to_lowercase();
            if library.authors.iter().any(|a| {
                a.id != id
                    && (a.name.to_lowercase() == lower
                        || a.aliases.iter().any(|al| al.to_lowercase() == lower))
            }) {
                return Err("taxonomy.error_duplicate".into());
            }
            let author = library
                .authors
                .iter_mut()
                .find(|a| a.id == id)
                .ok_or("taxonomy.error_missing")?;
            let old_name = std::mem::replace(&mut author.name, name.clone());
            author.sort_key = sort_key(&name);
            author.aliases.retain(|a| a.to_lowercase() != lower);
            if !old_name.eq_ignore_ascii_case(&name)
                && !author
                    .aliases
                    .iter()
                    .any(|a| a.to_lowercase() == old_name.to_lowercase())
            {
                author.aliases.push(old_name);
            }
            dirty = true;
            json!({ "id": id, "name": name })
        }
        "author-merge" => {
            let from = request["from"].as_str().ok_or("taxonomy.error_missing")?;
            let into = request["into"].as_str().ok_or("taxonomy.error_missing")?;
            if from == into {
                return Err("taxonomy.error_duplicate".into());
            }
            if !library.authors.iter().any(|a| a.id == into)
                || !library.authors.iter().any(|a| a.id == from)
            {
                return Err("taxonomy.error_missing".into());
            }
            for book in &mut library.books {
                if book.authors.iter().any(|r| r.id == from) {
                    for r in &mut book.authors {
                        if r.id == from {
                            r.id = into.to_string();
                        }
                    }
                    let mut seen = HashSet::new();
                    book.authors.retain(|r| seen.insert(r.id.clone()));
                    book.taxonomy_backfilled = true;
                }
            }
            let from_names: Vec<String> = library
                .authors
                .iter()
                .find(|a| a.id == from)
                .map(|a| {
                    std::iter::once(a.name.clone())
                        .chain(a.aliases.iter().cloned())
                        .collect()
                })
                .unwrap_or_default();
            if let Some(into_author) = library.authors.iter_mut().find(|a| a.id == into) {
                for alias in from_names {
                    if alias.to_lowercase() != into_author.name.to_lowercase()
                        && !into_author
                            .aliases
                            .iter()
                            .any(|a| a.to_lowercase() == alias.to_lowercase())
                    {
                        into_author.aliases.push(alias);
                    }
                }
            }
            library.authors.retain(|a| a.id != from);
            dirty = true;
            json!({ "into": into })
        }
        "author-remove" => {
            let id = require_id(request)?;
            library.authors.retain(|a| a.id != id);
            for book in &mut library.books {
                if book.authors.iter().any(|r| r.id == id) {
                    book.authors.retain(|r| r.id != id);
                    book.taxonomy_backfilled = true;
                }
            }
            dirty = true;
            json!({ "id": id })
        }
        "author-assign" => {
            let id = require_id(request)?;
            if !library.authors.iter().any(|a| a.id == id) {
                return Err("taxonomy.error_missing".into());
            }
            let role = request["role"].as_str().unwrap_or("aut").to_string();
            let books = requested_books(&library, request)?;
            for book in &mut library.books {
                if books.iter().any(|b| b == &book.id) {
                    if !book.authors.iter().any(|r| r.id == id) {
                        book.authors.push(AuthorRef {
                            id: id.clone(),
                            role: role.clone(),
                        });
                    }
                    book.taxonomy_backfilled = true;
                }
            }
            dirty = true;
            json!({ "id": id, "books": books.len() })
        }
        "author-create" => {
            let name = valid_name(request["name"].as_str().unwrap_or_default())?;
            let lower = name.to_lowercase();
            let existing = library
                .authors
                .iter()
                .find(|a| {
                    a.name.to_lowercase() == lower
                        || a.aliases.iter().any(|al| al.to_lowercase() == lower)
                })
                .map(|a| (a.id.clone(), a.name.clone()));
            if let Some((id, existing_name)) = existing {
                json!({ "id": id, "name": existing_name, "existing": true })
            } else {
                let id = ensure_author(&mut library, &name).ok_or("taxonomy.error_limit")?;
                dirty = true;
                json!({ "id": id, "name": name })
            }
        }
        "author-unassign" => {
            let id = require_id(request)?;
            let books = requested_books(&library, request)?;
            for book in &mut library.books {
                if books.iter().any(|b| b == &book.id) {
                    book.authors.retain(|r| r.id != id);
                    book.taxonomy_backfilled = true;
                }
            }
            dirty = true;
            json!({ "id": id, "books": books.len() })
        }
        "tag-create" => {
            let name = valid_name(request["name"].as_str().unwrap_or_default())?;
            if library
                .tags
                .iter()
                .any(|t| t.name.to_lowercase() == name.to_lowercase())
            {
                return Err("taxonomy.error_duplicate".into());
            }
            let id = ensure_tag(&mut library, &name).ok_or("taxonomy.error_limit")?;
            dirty = true;
            json!({ "id": id, "name": name })
        }
        "tag-rename" => {
            let id = require_id(request)?;
            let name = valid_name(request["name"].as_str().unwrap_or_default())?;
            if library
                .tags
                .iter()
                .any(|t| t.id != id && t.name.to_lowercase() == name.to_lowercase())
            {
                return Err("taxonomy.error_duplicate".into());
            }
            let tag = library
                .tags
                .iter_mut()
                .find(|t| t.id == id)
                .ok_or("taxonomy.error_missing")?;
            let old_name = tag.name.clone();
            tag.name = name.clone();
            if old_name.to_lowercase() != name.to_lowercase()
                && !tag
                    .aliases
                    .iter()
                    .any(|a| a.eq_ignore_ascii_case(&old_name))
            {
                tag.aliases.push(old_name);
            }
            dirty = true;
            json!({ "id": id, "name": name })
        }
        "tag-delete" => {
            let id = require_id(request)?;
            library.tags.retain(|t| t.id != id);
            for book in &mut library.books {
                if book.tags.iter().any(|r| r.id == id) {
                    book.tags.retain(|r| r.id != id);
                    book.taxonomy_backfilled = true;
                }
            }
            dirty = true;
            json!({ "id": id })
        }
        "tag-merge" => {
            let from = request["from"].as_str().ok_or("taxonomy.error_missing")?;
            let into = request["into"].as_str().ok_or("taxonomy.error_missing")?;
            if from == into {
                return Err("taxonomy.error_duplicate".into());
            }
            if !library.tags.iter().any(|t| t.id == into)
                || !library.tags.iter().any(|t| t.id == from)
            {
                return Err("taxonomy.error_missing".into());
            }
            for book in &mut library.books {
                if book.tags.iter().any(|r| r.id == from) {
                    for r in &mut book.tags {
                        if r.id == from {
                            r.id = into.to_string();
                        }
                    }
                    let mut seen = HashSet::new();
                    book.tags.retain(|r| seen.insert(r.id.clone()));
                    book.taxonomy_backfilled = true;
                }
            }
            let from_names: Vec<String> = library
                .tags
                .iter()
                .find(|t| t.id == from)
                .map(|t| {
                    std::iter::once(t.name.clone())
                        .chain(t.aliases.iter().cloned())
                        .collect()
                })
                .unwrap_or_default();
            if let Some(into_tag) = library.tags.iter_mut().find(|t| t.id == into) {
                for alias in from_names {
                    if !alias.eq_ignore_ascii_case(&into_tag.name)
                        && !into_tag
                            .aliases
                            .iter()
                            .any(|a| a.eq_ignore_ascii_case(&alias))
                    {
                        into_tag.aliases.push(alias);
                    }
                }
            }
            library.tags.retain(|t| t.id != from);
            dirty = true;
            json!({ "into": into })
        }
        "tag-assign" => {
            let id = require_id(request)?;
            if !library.tags.iter().any(|t| t.id == id) {
                return Err("taxonomy.error_missing".into());
            }
            let source = match request["source"].as_str().unwrap_or("manual") {
                "epub_subject" => TagSource::EpubSubject,
                "folder" => TagSource::Folder,
                "ai" => TagSource::Ai,
                _ => TagSource::Manual,
            };
            let books = requested_books(&library, request)?;
            for book in &mut library.books {
                if !books.iter().any(|b| b == &book.id) {
                    continue;
                }
                if let Some(existing) = book.tags.iter_mut().find(|r| r.id == id) {
                    if source == TagSource::Manual {
                        existing.source = TagSource::Manual;
                    }
                } else {
                    book.tags.push(TagRef {
                        id: id.clone(),
                        source,
                    });
                }
                book.taxonomy_backfilled = true;
            }
            dirty = true;
            json!({ "id": id, "books": books.len() })
        }
        "tag-unassign" => {
            let id = require_id(request)?;
            let books = requested_books(&library, request)?;
            for book in &mut library.books {
                if books.iter().any(|b| b == &book.id) {
                    book.tags.retain(|r| r.id != id);
                    book.taxonomy_backfilled = true;
                }
            }
            dirty = true;
            json!({ "id": id, "books": books.len() })
        }
        "tag-recompute" => {
            let updated = recompute_auto(&mut library, root)?;
            dirty = updated > 0;
            json!({ "updated": updated })
        }
        "book-status" => {
            let status = parse_status(request["status"].as_str().unwrap_or_default())
                .ok_or("taxonomy.error_status")?;
            let books = requested_books(&library, request)?;
            for book in &mut library.books {
                if books.iter().any(|b| b == &book.id) {
                    book.status = status;
                }
            }
            dirty = true;
            json!({ "books": books.len(), "status": status_str(status) })
        }
        "book-metadata" => {
            let id = require_id(request)?;
            let idx = library
                .books
                .iter()
                .position(|b| b.id == id)
                .ok_or("taxonomy.error_missing")?;
            let book = &mut library.books[idx];
            if let Some(v) = request.get("publisher") {
                book.publisher = v
                    .as_str()
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());
            }
            if let Some(v) = request.get("series") {
                book.series = v
                    .as_str()
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());
            }
            if let Some(v) = request.get("pub_year") {
                book.pub_year = v
                    .as_i64()
                    .and_then(|y| i32::try_from(y).ok())
                    .filter(|y| (1000..=2999).contains(y));
            }
            book.taxonomy_backfilled = true;
            dirty = true;
            json!({
                "id": id,
                "publisher": &book.publisher,
                "series": &book.series,
                "pub_year": book.pub_year,
            })
        }
        "shelf-create" => {
            let name = valid_name(request["name"].as_str().unwrap_or_default())?;
            let rule = request["rule"]
                .as_str()
                .unwrap_or_default()
                .trim()
                .to_string();
            if rule.is_empty() {
                return Err("taxonomy.error_rule".into());
            }
            validate_rule(&rule)?;
            if library.shelves.len() >= 200 {
                return Err("taxonomy.error_limit".into());
            }
            if library.shelves.iter().any(|s| s.name == name) {
                return Err("taxonomy.error_duplicate".into());
            }
            let id = uuid::Uuid::new_v4().to_string();
            library.shelves.push(Shelf {
                id: id.clone(),
                name: name.clone(),
                rule_json: rule.clone(),
            });
            dirty = true;
            json!({ "id": id, "name": name, "rule": rule })
        }
        "shelf-update" => {
            let id = require_id(request)?;
            let shelf = library
                .shelves
                .iter_mut()
                .find(|s| s.id == id)
                .ok_or("taxonomy.error_missing")?;
            if let Some(name) = request["name"].as_str() {
                shelf.name = valid_name(name)?;
            }
            if let Some(rule) = request["rule"].as_str() {
                let rule = rule.trim();
                if rule.is_empty() {
                    return Err("taxonomy.error_rule".into());
                }
                validate_rule(rule)?;
                shelf.rule_json = rule.to_string();
            }
            dirty = true;
            json!({ "id": id })
        }
        "shelf-delete" => {
            let id = require_id(request)?;
            library.shelves.retain(|s| s.id != id);
            dirty = true;
            json!({ "id": id })
        }
        "shelf-evaluate" => {
            let id = require_id(request)?;
            let shelf = library
                .shelves
                .iter()
                .find(|s| s.id == id)
                .ok_or("taxonomy.error_missing")?;
            let rule = shelf.rule_json.clone();
            let books: Vec<String> = library
                .books
                .iter()
                .filter(|b| rule_matches(&library, b, &rule))
                .map(|b| b.id.clone())
                .collect();
            json!({ "id": id, "books": books })
        }
        "shelves-evaluate" => {
            let shelves: Vec<Value> = library
                .shelves
                .iter()
                .map(|s| {
                    let books: Vec<String> = library
                        .books
                        .iter()
                        .filter(|b| rule_matches(&library, b, &s.rule_json))
                        .map(|b| b.id.clone())
                        .collect();
                    json!({ "id": &s.id, "name": &s.name, "books": books })
                })
                .collect();
            json!({ "shelves": shelves })
        }
        _ => return Err("Unknown taxonomy action".into()),
    };

    if dirty {
        library.save_to(root)?;
    }
    Ok(result)
}

// ── Backfill from per-book metadata ──

fn config_authors(config: &BookConfig) -> Vec<(String, String)> {
    let Some(meta) = &config.metadata else {
        return Vec::new();
    };
    if !meta.authors.is_empty() {
        return meta
            .authors
            .iter()
            .map(|a| {
                (
                    a.name.clone(),
                    if a.role.is_empty() {
                        "aut".to_string()
                    } else {
                        a.role.clone()
                    },
                )
            })
            .collect();
    }
    meta.author
        .clone()
        .map(|name| vec![(name, "aut".to_string())])
        .unwrap_or_default()
}

fn config_subjects(config: &BookConfig) -> Vec<String> {
    let Some(meta) = &config.metadata else {
        return Vec::new();
    };
    if !meta.subjects.is_empty() {
        return meta.subjects.clone();
    }
    meta.subject.clone().into_iter().collect()
}

fn year_from_date(date: &str) -> Option<i32> {
    let year = date.trim().get(0..4)?.parse::<i32>().ok()?;
    (1000..=2999).contains(&year).then_some(year)
}

/// Number of metadata updates and newly processed books from one backfill pass.
struct BackfillOutcome {
    metadata_updated: usize,
    newly_marked: usize,
}

/// Fill author/tag registries and publisher/year fields from per-book
/// `BookConfig.metadata`. Idempotent: existing (manual) data is never overwritten
/// and books already marked `taxonomy_backfilled` are skipped without reading disk.
pub fn backfill(library: &mut Library, root: &str) -> Result<usize, String> {
    Ok(backfill_selected(library, root, None)?.metadata_updated)
}

/// Apply `author`/`author_moc` and `tags` from Markdown YAML frontmatter to the
/// shelf taxonomy. Idempotent: existing references are never duplicated; this is
/// invoked right after registering a Markdown book.
fn apply_md_frontmatter(library: &mut Library, ids: &[String]) -> usize {
    let mut updated = 0usize;
    for idx in 0..library.books.len() {
        if !ids.is_empty() && !ids.iter().any(|id| id == &library.books[idx].id) {
            continue;
        }
        let path = library.books[idx].path.clone();
        // Read raw bytes directly: txt::detect can reject a 64 KiB prefix ending
        // mid-character, silently skipping frontmatter author/tags on those books.
        use std::io::Read;
        let Ok(file) = std::fs::File::open(&path) else {
            continue;
        };
        let mut raw = Vec::new();
        if file.take(64 * 1024).read_to_end(&mut raw).is_err() {
            continue;
        }
        let text = String::from_utf8_lossy(&raw)
            .replace("\r\n", "\n")
            .replace('\r', "\n");
        let fm = crate::markdown::frontmatter::parse(&text);
        if fm.body_offset == 0 {
            continue;
        }
        let mut changed = false;
        if let Some(name) = fm.author.filter(|s| !s.trim().is_empty()) {
            if let Some(id) = ensure_author(library, &name) {
                if !library.books[idx].authors.iter().any(|r| r.id == id) {
                    library.books[idx].authors.push(AuthorRef {
                        id,
                        role: "aut".to_string(),
                    });
                    changed = true;
                }
            }
        }
        for raw in fm.tags {
            if let Some(id) = ensure_tag(library, &raw) {
                if !library.books[idx].tags.iter().any(|r| r.id == id) {
                    library.books[idx].tags.push(TagRef {
                        id,
                        source: TagSource::Manual,
                    });
                    changed = true;
                }
            }
        }
        if changed {
            library.books[idx].taxonomy_backfilled = true;
            updated += 1;
        }
    }
    updated
}

fn backfill_selected(
    library: &mut Library,
    root: &str,
    only_ids: Option<&[String]>,
) -> Result<BackfillOutcome, String> {
    let mut selected: Vec<String> = Vec::new();
    let mut seen_ids: HashSet<String> = HashSet::new();
    for book in &library.books {
        let matches_selection = match only_ids {
            Some(ids) => ids.iter().any(|id| id == &book.id),
            None => true,
        };
        if matches_selection && seen_ids.insert(book.id.clone()) {
            selected.push(book.id.clone());
        }
    }
    // Markdown frontmatter carries author/tags outside BookConfig.metadata; apply
    // it before the backfilled short-circuit so existing books also pick it up.
    let mut metadata_updated = apply_md_frontmatter(library, &selected);
    let mut newly_marked = 0usize;
    for id in selected {
        let Some(idx) = library.books.iter().position(|b| b.id == id) else {
            continue;
        };
        if library.books[idx].taxonomy_backfilled {
            continue;
        }
        if let Some(config) = Library::load_book_config(root, &id)? {
            let mut changed = false;

            if library.books[idx].authors.is_empty() {
                let authors = config_authors(&config);
                let mut refs = Vec::new();
                for (name, role) in authors {
                    if let Some(author_id) = ensure_author(library, &name) {
                        if !refs.iter().any(|r: &AuthorRef| r.id == author_id) {
                            refs.push(AuthorRef {
                                id: author_id,
                                role,
                            });
                        }
                    }
                }
                if !refs.is_empty() {
                    library.books[idx].authors = refs;
                    changed = true;
                }
            }

            if library.books[idx].tags.is_empty() {
                let subjects = config_subjects(&config);
                let mut refs: Vec<TagRef> = Vec::new();
                for subject in subjects {
                    if let Some(tag_id) = ensure_tag(library, &subject) {
                        if !refs.iter().any(|r| r.id == tag_id) {
                            refs.push(TagRef {
                                id: tag_id,
                                source: TagSource::EpubSubject,
                            });
                        }
                    }
                }
                if !refs.is_empty() {
                    library.books[idx].tags = refs;
                    changed = true;
                }
            }

            if library.books[idx].publisher.is_none() {
                if let Some(publisher) = config
                    .metadata
                    .as_ref()
                    .and_then(|m| m.publisher.clone())
                    .map(|p| p.trim().to_string())
                    .filter(|p| !p.is_empty())
                {
                    library.books[idx].publisher = Some(publisher);
                    changed = true;
                }
            }

            if library.books[idx].pub_year.is_none() {
                if let Some(year) = config
                    .metadata
                    .as_ref()
                    .and_then(|m| m.date.as_deref())
                    .and_then(year_from_date)
                {
                    library.books[idx].pub_year = Some(year);
                    changed = true;
                }
            }

            if changed {
                metadata_updated += 1;
            }
        }
        // Mark processed even when config is missing or nothing new was filled.
        library.books[idx].taxonomy_backfilled = true;
        newly_marked += 1;
    }
    Ok(BackfillOutcome {
        metadata_updated,
        newly_marked,
    })
}

/// Drop auto (EpubSubject) tags and re-derive them from metadata, keeping manual tags.
pub fn recompute_auto(library: &mut Library, root: &str) -> Result<usize, String> {
    let ids: Vec<String> = library.books.iter().map(|b| b.id.clone()).collect();
    let mut updated = 0usize;
    for id in ids {
        let Some(idx) = library.books.iter().position(|b| b.id == id) else {
            continue;
        };
        let had_auto = library.books[idx]
            .tags
            .iter()
            .any(|r| r.source == TagSource::EpubSubject);
        library.books[idx]
            .tags
            .retain(|r| r.source != TagSource::EpubSubject);
        let Some(config) = Library::load_book_config(root, &id)? else {
            if had_auto {
                updated += 1;
            }
            continue;
        };
        let mut added = false;
        for subject in config_subjects(&config) {
            if let Some(tag_id) = ensure_tag(library, &subject) {
                let has_manual = library.books[idx]
                    .tags
                    .iter()
                    .any(|r| r.id == tag_id && r.source == TagSource::Manual);
                if !has_manual && !library.books[idx].tags.iter().any(|r| r.id == tag_id) {
                    library.books[idx].tags.push(TagRef {
                        id: tag_id,
                        source: TagSource::EpubSubject,
                    });
                    added = true;
                }
            }
        }
        if had_auto || added {
            updated += 1;
        }
    }
    Ok(updated)
}

// ── Smart shelf rule evaluation ──

/// Split on whitespace outside single or double quotes so quoted values may
/// contain spaces or the literal words AND / OR.
fn tokenize_rule(rule: &str) -> Vec<String> {
    let mut tokens = Vec::new();
    let mut current = String::new();
    let mut quote: Option<char> = None;
    for ch in rule.chars() {
        match quote {
            Some(q) => {
                current.push(ch);
                if ch == q {
                    quote = None;
                }
            }
            None => {
                if ch == '"' || ch == '\'' {
                    quote = Some(ch);
                    current.push(ch);
                } else if ch.is_whitespace() {
                    if !current.is_empty() {
                        tokens.push(std::mem::take(&mut current));
                    }
                } else {
                    current.push(ch);
                }
            }
        }
    }
    if !current.is_empty() {
        tokens.push(current);
    }
    tokens
}

fn validate_rule(rule: &str) -> Result<(), String> {
    let is_op = |t: &str| t.eq_ignore_ascii_case("and") || t.eq_ignore_ascii_case("or");
    let raw_tokens = tokenize_rule(rule);
    if raw_tokens.first().is_none_or(|t| is_op(t)) || raw_tokens.last().is_some_and(|t| is_op(t)) {
        return Err("taxonomy.error_rule".into());
    }
    for pair in raw_tokens.windows(2) {
        if is_op(&pair[0]) && is_op(&pair[1]) {
            return Err("taxonomy.error_rule".into());
        }
    }
    let groups = split_keyword(rule, "or");
    if groups.is_empty() {
        return Err("taxonomy.error_rule".into());
    }
    for group in &groups {
        let terms = split_keyword(group, "and");
        if terms.is_empty() {
            return Err("taxonomy.error_rule".into());
        }
        for term in &terms {
            let Some((field, raw_value)) = term.split_once('=') else {
                return Err("taxonomy.error_rule".into());
            };
            let field = field.trim().to_ascii_lowercase();
            let value = raw_value.trim().trim_matches('"').trim_matches('\'').trim();
            if value.is_empty() {
                return Err("taxonomy.error_rule".into());
            }
            match field.as_str() {
                "tag" | "author" | "series" | "publisher" | "format" => {}
                "status" => {
                    let v = value.to_lowercase();
                    if !matches!(
                        v.as_str(),
                        "unread"
                            | "reading"
                            | "finished"
                            | "read"
                            | "想读"
                            | "未读"
                            | "在读"
                            | "已读"
                    ) {
                        return Err("taxonomy.error_rule".into());
                    }
                }
                "year" => {
                    if value
                        .parse::<i32>()
                        .ok()
                        .filter(|y| (1000..=2999).contains(y))
                        .is_none()
                    {
                        return Err("taxonomy.error_rule".into());
                    }
                }
                _ => return Err("taxonomy.error_rule".into()),
            }
        }
    }
    Ok(())
}

fn split_keyword(rule: &str, keyword: &str) -> Vec<String> {
    let mut parts = Vec::new();
    let mut current = String::new();
    for token in tokenize_rule(rule) {
        let token = token.as_str();
        if token.eq_ignore_ascii_case(keyword) {
            parts.push(std::mem::take(&mut current));
        } else {
            if !current.is_empty() {
                current.push(' ');
            }
            current.push_str(token);
        }
    }
    parts.push(current);
    parts
        .into_iter()
        .map(|p| p.trim().to_string())
        .filter(|p| !p.is_empty())
        .collect()
}

fn status_matches(status: ReadingStatus, value: &str) -> bool {
    match value {
        "unread" | "想读" | "未读" => status == ReadingStatus::Unread,
        "reading" | "在读" => status == ReadingStatus::Reading,
        "finished" | "read" | "已读" => status == ReadingStatus::Finished,
        _ => false,
    }
}

fn term_matches(library: &Library, book: &BookEntry, term: &str) -> bool {
    let Some((field, value)) = term.split_once('=') else {
        return false;
    };
    let field = field.trim().to_ascii_lowercase();
    let value = value
        .trim()
        .trim_matches('"')
        .trim_matches('\'')
        .to_lowercase();
    if value.is_empty() {
        return false;
    }
    match field.as_str() {
        "tag" => book.tags.iter().any(|r| {
            library.tags.iter().any(|t| {
                t.id == r.id
                    && (t.id == value
                        || t.name.to_lowercase() == value
                        || t.aliases.iter().any(|a| a.to_lowercase() == value))
            })
        }),
        "author" => book.authors.iter().any(|r| {
            library.authors.iter().any(|a| {
                a.id == r.id
                    && (a.name.to_lowercase().contains(&value)
                        || a.sort_key.contains(&value)
                        || a.aliases
                            .iter()
                            .any(|al| al.to_lowercase().contains(&value)))
            })
        }),
        "status" => status_matches(book.status, &value),
        "series" => book
            .series
            .as_deref()
            .is_some_and(|s| s.to_lowercase().contains(&value)),
        "publisher" => book
            .publisher
            .as_deref()
            .is_some_and(|s| s.to_lowercase().contains(&value)),
        "year" => book.pub_year.is_some_and(|y| y.to_string() == value),
        "format" => value == "epub",
        _ => false,
    }
}

/// Evaluate a smart-shelf rule such as `tag=科幻 AND status=在读`.
pub fn rule_matches(library: &Library, book: &BookEntry, rule: &str) -> bool {
    let rule = rule.trim();
    if rule.is_empty() {
        return false;
    }
    for group in split_keyword(rule, "or") {
        let mut ok = true;
        for term in split_keyword(&group, "and") {
            if !term_matches(library, book, &term) {
                ok = false;
                break;
            }
        }
        if ok {
            return true;
        }
    }
    false
}

// ── Search & sort helpers ──

/// Search across title, authors, tags, publisher and series.
pub fn matches_query(library: &Library, book: &BookEntry, query: &str) -> bool {
    let norm = |s: &str| s.nfkc().collect::<String>().to_lowercase();
    let q = norm(query.trim());
    if q.is_empty() {
        return true;
    }
    if norm(&book.title).contains(&q) {
        return true;
    }
    if book
        .publisher
        .as_deref()
        .is_some_and(|p| norm(p).contains(&q))
    {
        return true;
    }
    if book.series.as_deref().is_some_and(|s| norm(s).contains(&q)) {
        return true;
    }
    if book.authors.iter().any(|r| {
        library.authors.iter().any(|a| {
            a.id == r.id
                && (norm(&a.name).contains(&q) || a.aliases.iter().any(|al| norm(al).contains(&q)))
        })
    }) {
        return true;
    }
    if book.tags.iter().any(|r| {
        library
            .tags
            .iter()
            .any(|t| t.id == r.id && norm(&t.name).contains(&q))
    }) {
        return true;
    }
    false
}

fn status_rank(status: ReadingStatus) -> u8 {
    match status {
        ReadingStatus::Reading => 0,
        ReadingStatus::Unread => 1,
        ReadingStatus::Finished => 2,
    }
}

fn author_sort(library: &Library, book: &BookEntry) -> String {
    book.authors
        .iter()
        .filter_map(|r| library.authors.iter().find(|a| a.id == r.id))
        .map(|a| a.sort_key.clone())
        .min()
        .unwrap_or_default()
}

/// Sorted indices for the library shelf: `title` (pinyin), `recent`, `author`,
/// `publisher`, `year`, `status`.
pub fn sorted_indices(library: &Library, sort: &str) -> Vec<usize> {
    let mut indices: Vec<usize> = (0..library.books.len()).collect();
    match sort {
        "recent" => indices.sort_by(|&a, &b| {
            library.books[b]
                .last_opened
                .cmp(&library.books[a].last_opened)
                .then_with(|| library.books[a].title.cmp(&library.books[b].title))
        }),
        "author" => {
            let keys: Vec<String> = library
                .books
                .iter()
                .map(|b| author_sort(library, b))
                .collect();
            indices.sort_by(|&a, &b| {
                keys[a]
                    .cmp(&keys[b])
                    .then_with(|| library.books[a].title.cmp(&library.books[b].title))
            });
        }
        "publisher" => indices.sort_by(|&a, &b| {
            library.books[a]
                .publisher
                .cmp(&library.books[b].publisher)
                .then_with(|| library.books[a].title.cmp(&library.books[b].title))
        }),
        "year" => indices.sort_by(|&a, &b| {
            library.books[b]
                .pub_year
                .cmp(&library.books[a].pub_year)
                .then_with(|| library.books[a].title.cmp(&library.books[b].title))
        }),
        "status" => indices.sort_by_key(|&i| status_rank(library.books[i].status)),
        _ => {
            let keys: Vec<String> = library.books.iter().map(|b| sort_key(&b.title)).collect();
            indices.sort_by(|&a, &b| {
                keys[a]
                    .cmp(&keys[b])
                    .then_with(|| library.books[a].title.cmp(&library.books[b].title))
            });
        }
    }
    indices
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::epub::EpubMetadata;

    fn temp_root() -> (tempfile::TempDir, String) {
        let dir = tempfile::tempdir().unwrap();
        let root = dir.path().to_str().unwrap().to_string();
        (dir, root)
    }

    fn add_book(library: &mut Library, root: &str, title: &str) -> BookEntry {
        library
            .add_or_update_from_bytes(root, title.into(), title.as_bytes(), 0, None)
            .unwrap()
    }

    #[test]
    fn md_frontmatter_action_applies_inline_tags_and_wiki_author() {
        let (_dir, root) = temp_root();
        let md = "---\ntitle: 测试书\nauthor_moc: \"[[MOC-作者-Kars|Kars]]\"\ntags: [现代, 同人, 岳母]\n---\n# 第一章\n\n正文\n";
        let source = std::path::Path::new(&root).join("source.md");
        std::fs::write(&source, md).unwrap();
        let mut library = Library::default();
        let book = library
            .import_epub(&root, &source, None, 0, None)
            .unwrap()
            .0;
        library.save_to(&root).unwrap();
        let reply = command(
            &root,
            &json!({"action": "md-frontmatter", "books": [book.id]}),
        )
        .unwrap();
        assert_eq!(reply["updated"], 1);
        let library = Library::load_from(&root).unwrap();
        let entry = library.books.iter().find(|b| b.id == book.id).unwrap();
        assert_eq!(
            library
                .authors
                .iter()
                .find(|a| a.id == entry.authors[0].id)
                .unwrap()
                .name,
            "Kars"
        );
        let mut names: Vec<&str> = entry
            .tags
            .iter()
            .map(|r| {
                library
                    .tags
                    .iter()
                    .find(|t| t.id == r.id)
                    .unwrap()
                    .name
                    .as_str()
            })
            .collect();
        names.sort();
        assert_eq!(names, vec!["同人", "岳母", "现代"]);
        // Backfill on already-marked books must still pick up frontmatter tags/author.
        library.save_to(&root).unwrap();
        command(&root, &json!({"action": "backfill"})).unwrap();
        let all = command(&root, &json!({"action": "md-frontmatter"})).unwrap();
        assert_eq!(all["updated"], 0);
        let library = Library::load_from(&root).unwrap();
        assert_eq!(
            library
                .books
                .iter()
                .find(|b| b.id == book.id)
                .unwrap()
                .tags
                .len(),
            3
        );
    }

    #[test]
    fn md_frontmatter_covers_all_real_kars_files() {
        let dir = std::env::temp_dir().join("kars-md-local");
        if !dir.exists() {
            return; // real files only available on dev machine
        }
        let (_tmp, root) = temp_root();
        let mut library = Library::default();
        for entry in std::fs::read_dir(&dir).unwrap() {
            let path = entry.unwrap().path();
            if path.extension().and_then(|e| e.to_str()) != Some("md") {
                continue;
            }
            let name = path.file_stem().unwrap().to_string_lossy().to_string();
            let (book, _) = library
                .import_epub(&root, &path, None, 0, Some(name))
                .unwrap();
            let _ = book;
        }
        library.save_to(&root).unwrap();
        let reply = command(&root, &json!({"action": "md-frontmatter"})).unwrap();
        assert_eq!(
            reply["updated"], 7,
            "full md-frontmatter must cover all 7 real files"
        );
        let library = Library::load_from(&root).unwrap();
        for b in &library.books {
            assert!(!b.tags.is_empty(), "book {} has no tags", b.title);
            assert!(!b.authors.is_empty(), "book {} has no author", b.title);
        }
        // Re-importing the same folder must be deduplicated by Rust content hash.
        let mut library = library;
        let before = library.books.len();
        for entry in std::fs::read_dir(&dir).unwrap() {
            let path = entry.unwrap().path();
            if path.extension().and_then(|e| e.to_str()) != Some("md") {
                continue;
            }
            library.import_epub(&root, &path, None, 0, None).unwrap();
        }
        assert_eq!(
            library.books.len(),
            before,
            "duplicate folder import must be idempotent"
        );
    }

    #[test]
    fn pinyin_sort_key_and_name_normalisation() {
        assert_eq!(sort_key("红楼梦"), "hongloumeng");
        assert_eq!(sort_key("鲁迅"), "luxun");
        assert_eq!(sort_key("Abc"), "abc");
        assert_eq!(normalize_name("  张  三 "), "张 三");
        assert_eq!(normalize_name("ＡＢＣ"), "ABC");
    }

    #[test]
    fn author_registry_dedupes_and_merges() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let book = add_book(&mut library, &root, "Book");
        let a = ensure_author(&mut library, "[中] 张三").unwrap();
        let b = ensure_author(&mut library, "李四").unwrap();
        assert_eq!(a, ensure_author(&mut library, "张三").unwrap());
        library.save_to(&root).unwrap();

        command(
            &root,
            &json!({"action":"author-assign","id":a,"books":[book.id],"role":"aut"}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"author-assign","id":b,"books":[book.id],"role":"trl"}),
        )
        .unwrap();
        let state = command(&root, &json!({"action":"list"})).unwrap();
        assert_eq!(state["authors"].as_array().unwrap().len(), 2);
        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(loaded.books[0].authors.len(), 2);

        command(&root, &json!({"action":"author-merge","from":b,"into":a})).unwrap();
        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(loaded.authors.len(), 1);
        assert_eq!(loaded.books[0].authors.len(), 1);
        assert_eq!(loaded.books[0].authors[0].id, a);
    }

    #[test]
    fn tags_are_many_to_many_with_rename_merge_and_delete() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "One");
        let b2 = add_book(&mut library, &root, "Two");
        library.save_to(&root).unwrap();

        let sci = command(&root, &json!({"action":"tag-create","name":"科幻"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        let fantasy = command(&root, &json!({"action":"tag-create","name":"奇幻"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(
            &root,
            &json!({"action":"tag-assign","id":sci,"books":[b1.id,b2.id]}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"tag-assign","id":fantasy,"books":[b1.id]}),
        )
        .unwrap();

        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(
            loaded
                .books
                .iter()
                .find(|b| b.id == b1.id)
                .unwrap()
                .tags
                .len(),
            2
        );
        assert_eq!(
            loaded
                .books
                .iter()
                .find(|b| b.id == b2.id)
                .unwrap()
                .tags
                .len(),
            1
        );

        command(
            &root,
            &json!({"action":"tag-rename","id":sci,"name":"科幻小说"}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"tag-merge","from":fantasy,"into":sci}),
        )
        .unwrap();
        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(loaded.tags.len(), 1);
        assert_eq!(loaded.tags[0].name, "科幻小说");
        assert_eq!(
            loaded
                .books
                .iter()
                .find(|b| b.id == b1.id)
                .unwrap()
                .tags
                .len(),
            1
        );

        command(&root, &json!({"action":"tag-delete","id":sci})).unwrap();
        let loaded = Library::load_from(&root).unwrap();
        assert!(loaded.tags.is_empty());
        assert!(loaded.books.iter().all(|b| b.tags.is_empty()));
    }

    #[test]
    fn backfill_reads_book_config_metadata_once() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let book = add_book(&mut library, &root, "红楼梦");
        library.save_to(&root).unwrap();

        let mut config = BookConfig {
            id: book.id.clone(),
            title: book.title.clone(),
            epub_path: book.path.clone(),
            metadata: Some(EpubMetadata {
                author: Some("[清] 曹雪芹".into()),
                subject: Some("古典文学".into()),
                publisher: Some("人民文学出版社".into()),
                date: Some("2008-01-12".into()),
                ..Default::default()
            }),
            ..Default::default()
        };
        crate::annotations::save_config(&root, &mut config).unwrap();

        let first = command(&root, &json!({"action":"backfill"})).unwrap();
        assert_eq!(first["updated"], 1);
        let loaded = Library::load_from(&root).unwrap();
        let b = loaded.books.iter().find(|b| b.id == book.id).unwrap();
        assert_eq!(b.authors.len(), 1);
        assert_eq!(loaded.authors[0].name, "曹雪芹");
        assert_eq!(b.tags.len(), 1);
        assert_eq!(loaded.tags[0].name, "古典文学");
        assert_eq!(loaded.tags[0].id, b.tags[0].id);
        assert_eq!(b.tags[0].source, TagSource::EpubSubject);
        assert_eq!(b.publisher.as_deref(), Some("人民文学出版社"));
        assert_eq!(b.pub_year, Some(2008));

        let second = command(&root, &json!({"action":"backfill"})).unwrap();
        assert_eq!(second["updated"], 0);
        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(loaded.books[0].authors.len(), 1);
    }

    #[test]
    fn smart_shelves_evaluate_rules_and_search_sort_cover_authors_and_tags() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let a = add_book(&mut library, &root, "三体");
        let b = add_book(&mut library, &root, "红楼梦");
        library.save_to(&root).unwrap();

        let sci = command(&root, &json!({"action":"tag-create","name":"科幻"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(
            &root,
            &json!({"action":"tag-assign","id":sci,"books":[a.id]}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"book-status","books":[a.id],"status":"reading"}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"book-status","books":[b.id],"status":"finished"}),
        )
        .unwrap();

        let shelf = command(
            &root,
            &json!({"action":"shelf-create","name":"在读科幻","rule":"tag=科幻 AND status=在读"}),
        )
        .unwrap();
        let id = shelf["id"].as_str().unwrap();
        let eval = command(&root, &json!({"action":"shelf-evaluate","id":id})).unwrap();
        let books = eval["books"].as_array().unwrap();
        assert_eq!(books.len(), 1);
        assert_eq!(books[0].as_str().unwrap(), a.id);

        command(
            &root,
            &json!({"action":"shelf-update","id":id,"rule":"tag=科幻 OR status=finished"}),
        )
        .unwrap();
        let eval = command(&root, &json!({"action":"shelf-evaluate","id":id})).unwrap();
        assert_eq!(eval["books"].as_array().unwrap().len(), 2);

        let loaded = Library::load_from(&root).unwrap();
        let book = loaded.books.iter().find(|x| x.id == a.id).unwrap();
        assert!(matches_query(&loaded, book, "科幻"));
        assert!(!matches_query(&loaded, book, "红楼梦"));

        let order = sorted_indices(&loaded, "title");
        assert_eq!(loaded.books[order[0]].title, "红楼梦");

        let err = command(
            &root,
            &json!({"action":"book-status","books":[a.id],"status":"nope"}),
        );
        assert!(err.is_err());
    }

    #[test]
    fn author_create_is_idempotent_and_unassign_removes_the_reference() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let book = add_book(&mut library, &root, "Book");
        library.save_to(&root).unwrap();

        let created = command(&root, &json!({"action":"author-create","name":"  鲁迅 "})).unwrap();
        let id = created["id"].as_str().unwrap().to_string();
        assert_eq!(created["name"], "鲁迅");
        let again = command(&root, &json!({"action":"author-create","name":"鲁迅"})).unwrap();
        assert_eq!(again["id"].as_str().unwrap(), id);
        assert_eq!(again["existing"], true);

        command(
            &root,
            &json!({"action":"author-assign","id":id,"books":[book.id]}),
        )
        .unwrap();
        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(loaded.books[0].authors.len(), 1);

        command(
            &root,
            &json!({"action":"author-unassign","id":id,"books":[book.id]}),
        )
        .unwrap();
        let loaded = Library::load_from(&root).unwrap();
        assert!(loaded.books[0].authors.is_empty());
        assert_eq!(loaded.authors.len(), 1, "registry entry stays for reuse");
    }

    #[test]
    fn smart_shelf_rules_respect_quotes_validate_and_survive_tag_rename() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "BookOne");
        let b2 = add_book(&mut library, &root, "BookTwo");
        library.save_to(&root).unwrap();

        let t1 = command(
            &root,
            &json!({"action":"tag-create","name":"Rock and Roll"}),
        )
        .unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        let t2 = command(&root, &json!({"action":"tag-create","name":"War OR Peace"})).unwrap()
            ["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(
            &root,
            &json!({"action":"tag-assign","id":t1,"books":[b1.id]}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"tag-assign","id":t2,"books":[b2.id]}),
        )
        .unwrap();

        let s1 = command(
            &root,
            &json!({"action":"shelf-create","name":"RockShelf","rule":"tag=\"Rock and Roll\""}),
        )
        .unwrap();
        let s1_id = s1["id"].as_str().unwrap().to_string();
        let eval = command(&root, &json!({"action":"shelf-evaluate","id":s1_id})).unwrap();
        assert_eq!(eval["books"].as_array().unwrap().len(), 1);
        assert_eq!(eval["books"][0].as_str().unwrap(), b1.id);

        // Renaming keeps old name in aliases so existing shelf rules still match.
        command(
            &root,
            &json!({"action":"tag-rename","id":t1,"name":"Rock Classics"}),
        )
        .unwrap();
        let eval = command(&root, &json!({"action":"shelf-evaluate","id":s1_id})).unwrap();
        assert_eq!(eval["books"][0].as_str().unwrap(), b1.id);

        // Quoted OR inside value must not split the rule.
        let s2 = command(
            &root,
            &json!({"action":"shelf-create","name":"WarShelf","rule":"tag=\"War OR Peace\""}),
        )
        .unwrap();
        let s2_id = s2["id"].as_str().unwrap();
        let eval = command(&root, &json!({"action":"shelf-evaluate","id":s2_id})).unwrap();
        assert_eq!(eval["books"].as_array().unwrap().len(), 1);
        assert_eq!(eval["books"][0].as_str().unwrap(), b2.id);

        for bad in [
            "tag=",
            "foo=bar",
            "status=nope",
            "year=abc",
            "tag",
            "OR tag=x",
        ] {
            assert!(
                command(
                    &root,
                    &json!({"action":"shelf-create","name":"Bad","rule":bad})
                )
                .is_err(),
                "should reject {bad}"
            );
        }
    }

    #[test]
    fn tag_merge_preserves_smart_shelf_rules_via_aliases() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "奇幻之书");
        let b2 = add_book(&mut library, &root, "其他书");
        library.save_to(&root).unwrap();

        let into_id = command(&root, &json!({"action":"tag-create","name":"科幻小说"})).unwrap()
            ["id"]
            .as_str()
            .unwrap()
            .to_string();
        let from_id = command(&root, &json!({"action":"tag-create","name":"奇幻"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(
            &root,
            &json!({"action":"tag-assign","id":from_id,"books":[b1.id]}),
        )
        .unwrap();

        let shelf = command(
            &root,
            &json!({"action":"shelf-create","name":"奇幻架","rule":"tag=奇幻"}),
        )
        .unwrap();
        let shelf_id = shelf["id"].as_str().unwrap();
        let before = command(&root, &json!({"action":"shelf-evaluate","id":shelf_id})).unwrap();
        assert_eq!(before["books"].as_array().unwrap().len(), 1);

        command(
            &root,
            &json!({"action":"tag-merge","from":from_id,"into":into_id}),
        )
        .unwrap();
        let after = command(&root, &json!({"action":"shelf-evaluate","id":shelf_id})).unwrap();
        assert_eq!(after["books"].as_array().unwrap().len(), 1);
        assert_eq!(after["books"][0].as_str().unwrap(), b1.id);

        let list = command(&root, &json!({"action":"list"})).unwrap();
        let tags = list["tags"].as_array().unwrap();
        assert_eq!(tags.len(), 1);
        let aliases: Vec<&str> = tags[0]["aliases"]
            .as_array()
            .unwrap()
            .iter()
            .filter_map(|v| v.as_str())
            .collect();
        assert!(
            aliases.contains(&"奇幻"),
            "aliases should contain 奇幻: {aliases:?}"
        );
        assert!(!aliases.contains(&"科幻小说"));
        let _ = b2;
    }

    #[test]
    fn author_rename_and_merge_preserve_author_rules() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "作品一");
        let b2 = add_book(&mut library, &root, "作品二");
        library.save_to(&root).unwrap();

        let a_old = command(&root, &json!({"action":"author-create","name":"旧笔名"})).unwrap()
            ["id"]
            .as_str()
            .unwrap()
            .to_string();
        let a_merge_from = command(&root, &json!({"action":"author-create","name":"合并源"}))
            .unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(
            &root,
            &json!({"action":"author-assign","id":a_old,"books":[b1.id]}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"author-assign","id":a_merge_from,"books":[b2.id]}),
        )
        .unwrap();

        let shelf = command(
            &root,
            &json!({"action":"shelf-create","name":"作者架","rule":"author=旧笔名"}),
        )
        .unwrap();
        let shelf_id = shelf["id"].as_str().unwrap().to_string();
        assert_eq!(
            command(&root, &json!({"action":"shelf-evaluate","id":shelf_id})).unwrap()["books"]
                .as_array()
                .unwrap()
                .len(),
            1
        );

        command(
            &root,
            &json!({"action":"author-rename","id":a_old,"name":"新笔名"}),
        )
        .unwrap();
        let after_rename =
            command(&root, &json!({"action":"shelf-evaluate","id":shelf_id})).unwrap();
        assert_eq!(after_rename["books"].as_array().unwrap().len(), 1);
        assert_eq!(after_rename["books"][0].as_str().unwrap(), b1.id);

        let shelf2 = command(
            &root,
            &json!({"action":"shelf-create","name":"合并架","rule":"author=合并源"}),
        )
        .unwrap();
        let shelf2_id = shelf2["id"].as_str().unwrap().to_string();
        command(
            &root,
            &json!({"action":"author-merge","from":a_merge_from,"into":a_old}),
        )
        .unwrap();
        let after_merge =
            command(&root, &json!({"action":"shelf-evaluate","id":shelf2_id})).unwrap();
        let merged_books: Vec<&str> = after_merge["books"]
            .as_array()
            .unwrap()
            .iter()
            .filter_map(|v| v.as_str())
            .collect();
        assert_eq!(merged_books.len(), 2);
        assert!(merged_books.contains(&b1.id.as_str()));
        assert!(merged_books.contains(&b2.id.as_str()));

        let list = command(&root, &json!({"action":"list"})).unwrap();
        let authors = list["authors"].as_array().unwrap();
        let target = authors
            .iter()
            .find(|a| a["id"].as_str() == Some(a_old.as_str()))
            .unwrap();
        let aliases: Vec<&str> = target["aliases"]
            .as_array()
            .unwrap()
            .iter()
            .filter_map(|v| v.as_str())
            .collect();
        assert!(aliases.contains(&"旧笔名"));
        assert!(aliases.contains(&"合并源"));

        let loaded = Library::load_from(&root).unwrap();
        let book1 = loaded.books.iter().find(|b| b.id == b1.id).unwrap();
        assert!(matches_query(&loaded, book1, "旧笔名"));
        assert!(matches_query(&loaded, book1, "合并源"));
    }

    #[test]
    fn backfill_ids_only_processes_requested_books() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "书一");
        let b2 = add_book(&mut library, &root, "书二");
        library.save_to(&root).unwrap();

        for book in [&b1, &b2] {
            let mut config = BookConfig {
                id: book.id.clone(),
                title: book.title.clone(),
                epub_path: book.path.clone(),
                metadata: Some(EpubMetadata {
                    author: Some("某作者".into()),
                    subject: Some("标签甲".into()),
                    publisher: Some("某出版社".into()),
                    date: Some("2020-05-01".into()),
                    ..Default::default()
                }),
                ..Default::default()
            };
            crate::annotations::save_config(&root, &mut config).unwrap();
        }

        let res = command(&root, &json!({"action":"backfill","ids":[b1.id, b1.id]})).unwrap();
        assert_eq!(res["updated"], 1);
        let loaded = Library::load_from(&root).unwrap();
        let lb1 = loaded.books.iter().find(|b| b.id == b1.id).unwrap();
        let lb2 = loaded.books.iter().find(|b| b.id == b2.id).unwrap();
        assert_eq!(lb1.authors.len(), 1);
        assert_eq!(lb1.tags.len(), 1);
        assert_eq!(lb1.publisher.as_deref(), Some("某出版社"));
        assert_eq!(lb1.pub_year, Some(2020));
        assert!(lb2.authors.is_empty());
        assert!(lb2.tags.is_empty());
        assert!(lb2.publisher.is_none());
        assert!(lb2.pub_year.is_none());

        let none_res = command(&root, &json!({"action":"backfill","ids":[]})).unwrap();
        assert_eq!(none_res["updated"], 0);
        let loaded = Library::load_from(&root).unwrap();
        let lb2 = loaded.books.iter().find(|b| b.id == b2.id).unwrap();
        assert!(lb2.authors.is_empty());
    }

    #[test]
    fn matches_query_normalizes_fullwidth_nfkc() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let book = add_book(&mut library, &root, "ABC 测试");
        assert!(matches_query(&library, &book, "ａｂｃ"));
        assert!(matches_query(&library, &book, "abc"));
        assert!(matches_query(&library, &book, "测试"));
    }

    #[test]
    fn sorted_indices_order_matches_expected() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let _b1 = add_book(&mut library, &root, "B 标题");
        let _b2 = add_book(&mut library, &root, "A 标题");
        let _b3 = add_book(&mut library, &root, "C 标题");
        let a1 = ensure_author(&mut library, "张三").unwrap();
        let a2 = ensure_author(&mut library, "李四").unwrap();
        library.books[0].authors.push(AuthorRef {
            id: a1,
            role: "aut".into(),
        });
        library.books[1].authors.push(AuthorRef {
            id: a2,
            role: "aut".into(),
        });

        let title_order = sorted_indices(&library, "title");
        assert_eq!(title_order, vec![1, 0, 2]);

        let author_order = sorted_indices(&library, "author");
        assert_eq!(author_order, vec![2, 1, 0]);
    }

    fn author_id_by_name(library: &Library, name: &str) -> String {
        library
            .authors
            .iter()
            .find(|a| a.name == name)
            .unwrap()
            .id
            .clone()
    }

    #[test]
    fn ensure_author_matches_aliases_and_case_for_ingestion() {
        let (_dir, root) = temp_root();
        command(&root, &json!({"action":"author-create","name":"旧笔名A"})).unwrap();
        let target_id = command(&root, &json!({"action":"author-create","name":"主笔名B"}))
            .unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        let from_id = author_id_by_name(&Library::load_from(&root).unwrap(), "旧笔名A");
        command(
            &root,
            &json!({"action":"author-merge","from":from_id,"into":target_id}),
        )
        .unwrap();

        let mut library = Library::load_from(&root).unwrap();
        assert_eq!(library.authors.len(), 1);
        assert_eq!(
            ensure_author(&mut library, "旧笔名A"),
            Some(target_id.clone())
        );
        assert_eq!(
            ensure_author(&mut library, "旧笔名a"),
            Some(target_id.clone())
        );
        assert_eq!(
            ensure_author(&mut library, "主笔名b"),
            Some(target_id.clone())
        );
        assert_eq!(
            library.authors.len(),
            1,
            "alias/case hits never create duplicates"
        );

        let created = command(&root, &json!({"action":"author-create","name":"旧笔名a"})).unwrap();
        assert_eq!(created["id"].as_str(), Some(target_id.as_str()));
        assert_eq!(created["name"].as_str(), Some("主笔名B"));
        assert_eq!(created["existing"], true);
        assert_eq!(Library::load_from(&root).unwrap().authors.len(), 1);
    }

    #[test]
    fn author_rename_rejects_other_authors_alias_collision() {
        let (_dir, root) = temp_root();
        let jia = command(&root, &json!({"action":"author-create","name":"甲作者"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        command(&root, &json!({"action":"author-create","name":"旧笔名A"})).unwrap();
        let from = author_id_by_name(&Library::load_from(&root).unwrap(), "旧笔名A");
        command(
            &root,
            &json!({"action":"author-merge","from":from,"into":jia}),
        )
        .unwrap();

        let yi = command(&root, &json!({"action":"author-create","name":"乙作者"})).unwrap()["id"]
            .as_str()
            .unwrap()
            .to_string();
        let err = command(
            &root,
            &json!({"action":"author-rename","id":yi,"name":"旧笔名a"}),
        )
        .unwrap_err();
        assert_eq!(err, "taxonomy.error_duplicate");

        let loaded = Library::load_from(&root).unwrap();
        assert_eq!(
            loaded.authors.iter().find(|a| a.id == yi).unwrap().name,
            "乙作者"
        );
        assert!(loaded
            .authors
            .iter()
            .find(|a| a.id == jia)
            .unwrap()
            .aliases
            .iter()
            .any(|al| al == "旧笔名A"));

        // Renaming to one's own alias is allowed and keeps canonical name unique.
        let ok = command(
            &root,
            &json!({"action":"author-rename","id":jia,"name":"旧笔名a"}),
        )
        .unwrap();
        assert_eq!(ok["name"].as_str(), Some("旧笔名a"));
    }

    #[test]
    fn backfill_marks_books_processed_without_publisher_and_never_reads_again() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let b1 = add_book(&mut library, &root, "无出版社之书");
        let b2 = add_book(&mut library, &root, "无配置之书");
        library.save_to(&root).unwrap();

        let mut config = BookConfig {
            id: b1.id.clone(),
            title: b1.title.clone(),
            epub_path: b1.path.clone(),
            metadata: Some(EpubMetadata {
                author: Some("缺社作者".into()),
                subject: Some("缺社标签".into()),
                publisher: None,
                date: None,
                ..Default::default()
            }),
            ..Default::default()
        };
        crate::annotations::save_config(&root, &mut config).unwrap();
        // b2 has no per-book config on disk: it must also get marked once processed.
        let b2_config = std::path::Path::new(&root)
            .join("books")
            .join(format!("{}.json", b2.id));
        std::fs::remove_file(&b2_config).unwrap();

        let first = command(&root, &json!({"action":"backfill"})).unwrap();
        assert_eq!(first["updated"], 1);
        let raw =
            std::fs::read_to_string(std::path::Path::new(&root).join("library.json")).unwrap();
        let json_val: Value = serde_json::from_str(&raw).unwrap();
        assert!(json_val["books"]
            .as_array()
            .unwrap()
            .iter()
            .all(|b| b["taxonomy_backfilled"] == true));

        let loaded = Library::load_from(&root).unwrap();
        for b in &loaded.books {
            assert!(b.taxonomy_backfilled);
            assert!(b.publisher.is_none());
            assert!(b.pub_year.is_none());
        }
        let lb1 = loaded.books.iter().find(|b| b.id == b1.id).unwrap();
        assert_eq!(lb1.authors.len(), 1);
        assert_eq!(lb1.tags.len(), 1);
        assert!(loaded
            .books
            .iter()
            .find(|b| b.id == b2.id)
            .unwrap()
            .authors
            .is_empty());

        // Zero disk-read proof: corrupt primary config AND its .bak fallback so any
        // load_book_config call for b1 would return Err. Skip must happen before load.
        let config_dir = std::path::Path::new(&root).join("books");
        std::fs::write(config_dir.join(format!("{}.json", b1.id)), b"corrupt").unwrap();
        std::fs::write(config_dir.join(format!("{}.json.bak", b1.id)), b"corrupt").unwrap();
        assert!(Library::load_book_config(&root, &b1.id).is_err());

        let lib_path = std::path::Path::new(&root).join("library.json");
        let before_bytes = std::fs::read(&lib_path).unwrap();
        let second = command(&root, &json!({"action":"backfill"})).unwrap();
        assert_eq!(second["updated"], 0);
        assert_eq!(
            std::fs::read(&lib_path).unwrap(),
            before_bytes,
            "library.json must not be rewritten"
        );
        let none_res = command(&root, &json!({"action":"backfill","ids":[b1.id]})).unwrap();
        assert_eq!(none_res["updated"], 0);
    }

    #[test]
    fn manual_clear_authors_or_tags_never_resurrected_by_backfill() {
        let (_dir, root) = temp_root();
        let mut library = Library::default();
        let book = add_book(&mut library, &root, "手动清空之书");
        library.save_to(&root).unwrap();

        let mut config = BookConfig {
            id: book.id.clone(),
            title: book.title.clone(),
            epub_path: book.path.clone(),
            metadata: Some(EpubMetadata {
                author: Some("原作者".into()),
                subject: Some("原标签".into()),
                ..Default::default()
            }),
            ..Default::default()
        };
        crate::annotations::save_config(&root, &mut config).unwrap();

        let filled = command(&root, &json!({"action":"backfill"})).unwrap();
        assert_eq!(filled["updated"], 1);
        let loaded = Library::load_from(&root).unwrap();
        let author_ref = loaded.books[0].authors[0].id.clone();
        let tag_ref = loaded.books[0].tags[0].id.clone();

        command(
            &root,
            &json!({"action":"author-unassign","id":author_ref,"books":[book.id]}),
        )
        .unwrap();
        command(
            &root,
            &json!({"action":"tag-unassign","id":tag_ref,"books":[book.id]}),
        )
        .unwrap();

        let cleared = Library::load_from(&root).unwrap();
        assert!(cleared.books[0].authors.is_empty());
        assert!(cleared.books[0].tags.is_empty());
        assert!(cleared.books[0].taxonomy_backfilled);

        // Full-library and targeted backfill must both skip the cleared book.
        let ids = vec![book.id.clone()];
        let mut in_memory = Library::load_from(&root).unwrap();
        backfill_selected(&mut in_memory, &root, Some(&ids)).unwrap();
        backfill_selected(&mut in_memory, &root, None).unwrap();
        command(&root, &json!({"action":"backfill","ids":[book.id]})).unwrap();
        command(&root, &json!({"action":"backfill"})).unwrap();

        let reloaded = Library::load_from(&root).unwrap();
        assert!(
            reloaded.books[0].authors.is_empty(),
            "cleared authors must not resurrect"
        );
        assert!(
            reloaded.books[0].tags.is_empty(),
            "cleared tags must not resurrect"
        );
        assert!(reloaded.books[0].taxonomy_backfilled);
    }
}
