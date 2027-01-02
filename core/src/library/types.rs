// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
//! Essential types and data structures used by the library management.
use serde::{Deserialize, Serialize};

pub(crate) fn is_zero(v: &usize) -> bool {
    *v == 0
}

// ── Annotation / Stats types ──

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Bookmark {
    pub chapter: usize,
    pub block: usize,
    pub created_at: u64,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq, Eq)]
pub enum HighlightColor {
    #[default]
    Yellow,
    Green,
    Blue,
    Pink,
}

impl HighlightColor {
    pub fn css_class(&self) -> &'static str {
        match self {
            Self::Yellow => "highlight-yellow",
            Self::Green => "highlight-green",
            Self::Blue => "highlight-blue",
            Self::Pink => "highlight-pink",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Highlight {
    pub id: String,
    pub chapter: usize,
    pub start_block: usize,
    pub start_offset: usize,
    pub end_block: usize,
    pub end_offset: usize,
    pub color: HighlightColor,
    pub created_at: u64,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Note {
    pub highlight_id: String,
    pub content: String,
    pub created_at: u64,
    pub updated_at: u64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct CorrectionRecord {
    pub chapter: usize,
    pub block_idx: usize,
    pub char_offset: usize,
    pub original: String,
    pub corrected: String,
    pub status: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct ReadingStats {
    pub total_seconds: u64,
    #[serde(default)]
    pub sessions: Vec<ReadingSession>,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct ReadingSession {
    pub date: String,
    pub seconds: u64,
}

// ── Core types ──

// ── Library taxonomy (authors / tags / smart shelves) ──

/// Where a tag assignment on a book came from. Manual tags always win.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum TagSource {
    #[default]
    Manual,
    EpubSubject,
    Folder,
    Ai,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum ReadingStatus {
    #[default]
    Unread,
    Reading,
    Finished,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct AuthorRef {
    pub id: String,
    #[serde(default)]
    pub role: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct TagRef {
    pub id: String,
    #[serde(default)]
    pub source: TagSource,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Author {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub sort_key: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub aliases: Vec<String>,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Tag {
    pub id: String,
    pub name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub color: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub parent_id: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub aliases: Vec<String>,
}

/// Smart shelf: a saved rule such as `tag=科幻 AND status=在读`.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Shelf {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub rule_json: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct BookEntry {
    #[serde(default)]
    pub id: String,
    pub title: String,
    pub path: String,
    pub last_chapter: usize,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub last_block: usize,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub last_char_offset: usize,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_chapter_title: Option<String>,
    #[serde(deserialize_with = "deserialize_last_opened")]
    pub last_opened: u64,
    /// Multi-author with roles (role code: aut / trl / edt / ill ...).
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub authors: Vec<AuthorRef>,
    /// Multi-tag (many-to-many) with provenance.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub tags: Vec<TagRef>,
    #[serde(default)]
    pub status: ReadingStatus,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub publisher: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub series: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub pub_year: Option<i32>,
    #[serde(default)]
    pub taxonomy_backfilled: bool,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct BookSettings {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bookmark: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub theme_override: Option<String>,
}

#[derive(Clone, Copy, Default, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
pub struct ReaderLocation {
    pub chapter: usize,
    pub block: usize,
    pub char_offset: usize,
}

impl BookEntry {
    pub fn location(&self) -> ReaderLocation {
        ReaderLocation {
            chapter: self.last_chapter,
            block: self.last_block,
            char_offset: self.last_char_offset,
        }
    }
}

impl crate::sharing::ProgressEntry {
    pub fn location(&self) -> ReaderLocation {
        ReaderLocation {
            chapter: self.chapter,
            block: self.block,
            char_offset: self.char_offset,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct BookConfig {
    #[serde(
        default,
        skip_serializing_if = "crate::annotations::AnnotationState::is_empty"
    )]
    pub annotation_state: crate::annotations::AnnotationState,
    /// Loaded snapshot for field-level saves; never serialized or sent to peers.
    #[serde(skip)]
    pub(crate) persisted: Option<std::sync::Arc<serde_json::Value>>,
    pub id: String,
    pub title: String,
    pub epub_path: String,
    pub last_chapter: usize,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub last_block: usize,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub last_char_offset: usize,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_chapter_title: Option<String>,
    #[serde(deserialize_with = "deserialize_last_opened")]
    pub last_opened: u64,
    /// Actual locator edit time, independent from reopening the same page.
    /// Zero means the older format did not record this clock.
    #[serde(default, skip_serializing_if = "is_zero_u64")]
    pub position_modified_ms: u64,
    /// Original author/precision; absent in older local snapshots.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub position_version: Option<crate::cloud_progress::ProgressVersion>,
    pub created_at: u64,
    pub updated_at: u64,
    #[serde(default)]
    pub settings: BookSettings,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_hash: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub metadata: Option<crate::epub::EpubMetadata>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub bookmarks: Vec<Bookmark>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub highlights: Vec<Highlight>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub notes: Vec<Note>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub corrections: Vec<CorrectionRecord>,
    /// Number of resolved corrections at last contribution prompt.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub last_contribute_prompt_count: usize,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reading_stats: Option<ReadingStats>,
}

impl BookConfig {
    pub fn reading_version(&self) -> Option<crate::cloud_progress::ProgressVersion> {
        self.position_version.clone().or_else(|| {
            (self.position_modified_ms > 0).then(|| crate::cloud_progress::ProgressVersion {
                modified_ms: self.position_modified_ms,
                device: String::new(),
                legacy: false,
            })
        })
    }

    pub fn save(&mut self, data_dir: &str) -> Result<(), String> {
        crate::annotations::save_config(data_dir, self)
    }
}

// Old catalogs stored Unix seconds; the reading clock now has millisecond precision.
fn deserialize_last_opened<'de, D: serde::Deserializer<'de>>(d: D) -> Result<u64, D::Error> {
    u64::deserialize(d).map(crate::cloud_recent::timestamp_millis)
}

fn is_zero_u64(value: &u64) -> bool {
    *value == 0
}
