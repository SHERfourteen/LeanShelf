//! Native Markdown reading support.
//!
//! Markdown files are parsed directly into the reader's EPUB data model
//! (chapters of \`ContentBlock\`s) without converting to EPUB or adding external
//! crates. Encoding detection reuses the TXT pipeline.

mod blocks;
pub mod frontmatter;
mod inline;
#[cfg(test)]
mod tests;

use crate::epub::chapter::{Chapter, ContentBlock, TextSpan, TocEntry};
use crate::epub::native::NativeStyle;
use crate::epub::EpubBook;
use blocks::{MdNode, ParsedDocument};
use std::collections::{HashMap, HashSet};
use std::path::Path;

/// Upper bound for a single Markdown source file.
pub const MAX_MD_BYTES: u64 = 16 * 1024 * 1024;

/// Map a Markdown error string to the stable client copy key.
pub fn error_key(raw: &str) -> Option<&'static str> {
    [
        ("MD_TOO_LARGE", "md.error_size"),
        ("MD_EMPTY", "md.error_empty"),
        ("MD_ENCODING_FAILED", "md.error_encoding"),
        ("MD_PARSE_FAILED", "md.error_parse"),
    ]
    .into_iter()
    .find_map(|(code, key)| raw.contains(code).then_some(key))
}

/// Read a Markdown file directly into the reader's book model.
pub fn open_markdown_book(path: &Path) -> Result<EpubBook, String> {
    crate::open_operation::check()?;
    let meta = std::fs::metadata(path).map_err(|e| format!("MD_PARSE_FAILED: {e}"))?;
    if !meta.is_file() {
        return Err("MD_PARSE_FAILED: not a regular file".to_string());
    }
    if meta.len() > MAX_MD_BYTES {
        return Err("MD_TOO_LARGE".to_string());
    }
    let decoded = crate::txt::detect::read_txt_file(path).map_err(map_txt_error)?;
    let normalized = normalize_newlines(&decoded.text);
    if normalized.trim().is_empty() {
        return Err("MD_EMPTY".to_string());
    }
    let fm = frontmatter::parse(&normalized);
    let body_offset = fm.body_offset;
    let body = &normalized[body_offset..];
    let book_title = fm
        .title
        .filter(|t| !t.trim().is_empty())
        .unwrap_or_else(|| file_stem(path));
    let base_dir = path
        .parent()
        .unwrap_or_else(|| Path::new("."))
        .to_path_buf();
    let doc = blocks::parse_document(body, &base_dir);
    if doc.nodes.is_empty() {
        return Err("MD_EMPTY".to_string());
    }
    crate::open_operation::check()?;
    let ParsedDocument { nodes, footnotes } = doc;
    let (chapters, toc) = build_chapters(nodes, &book_title, &footnotes);
    Ok(EpubBook {
        chapter_store: None,
        title: book_title,
        chapters,
        toc,
        cover_data: None,
        fonts: Vec::new(),
        supplemental_images: HashMap::new(),
        chapter_reviews: HashMap::new(),
        review_chapter_indices: HashSet::new(),
    })
}

/// Frontmatter metadata returned without parsing the Markdown body.
#[derive(Clone, Debug, Default)]
pub struct MarkdownMetadata {
    pub title: String,
    pub author: String,
    pub tags: Vec<String>,
}

/// Read title, author and tags for metadata-only requests without parsing the body.
pub fn read_markdown_metadata(path: &Path) -> Option<MarkdownMetadata> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_MD_BYTES {
        return None;
    }
    // Metadata lives in YAML frontmatter near the start; decode at most 64 KiB
    // instead of the whole (up to 16 MiB) document during shelf scans.
    let decoded = crate::txt::detect::read_bounded_prefix(path, 64 * 1024).ok()?;
    let normalized = normalize_newlines(&decoded.text);
    let fm = frontmatter::parse(&normalized);
    let title = fm
        .title
        .filter(|t| !t.trim().is_empty())
        .unwrap_or_else(|| file_stem(path));
    let author = fm.author.unwrap_or_default();
    Some(MarkdownMetadata {
        title,
        author,
        tags: fm.tags,
    })
}

fn map_txt_error(error: crate::txt::TxtError) -> String {
    use crate::txt::TxtError;
    match error {
        TxtError::Parse(code) if code.contains("TOO_LARGE") => "MD_TOO_LARGE".to_string(),
        TxtError::Encoding(_) => "MD_ENCODING_FAILED".to_string(),
        other => format!("MD_PARSE_FAILED: {other}"),
    }
}

fn normalize_newlines(text: &str) -> String {
    text.replace("\r\n", "\n").replace('\r', "\n")
}

fn file_stem(path: &Path) -> String {
    path.file_stem()
        .and_then(|s| s.to_str())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "未命名".to_string())
}

fn build_chapters(
    nodes: Vec<MdNode>,
    book_title: &str,
    footnotes: &[(usize, String)],
) -> (Vec<Chapter>, Vec<TocEntry>) {
    let has_h1 = nodes
        .iter()
        .any(|node| matches!(node, MdNode::Heading { level: 1, .. }));
    let has_h2 = nodes
        .iter()
        .any(|node| matches!(node, MdNode::Heading { level: 2, .. }));
    let split_level = if has_h1 {
        Some(1)
    } else if has_h2 {
        Some(2)
    } else {
        None
    };
    let mut chapters: Vec<Chapter> = Vec::new();
    let mut toc: Vec<TocEntry> = Vec::new();
    match split_level {
        None => {
            for (block, node) in nodes.iter().enumerate() {
                if let MdNode::Heading {
                    level: 2, spans, ..
                } = node
                {
                    let title: String = spans
                        .iter()
                        .map(|s| s.text.as_str())
                        .collect::<String>()
                        .trim()
                        .to_string();
                    if !title.is_empty() {
                        toc.push(TocEntry {
                            title,
                            chapter_index: 0,
                            level: 2,
                            block: Some(block),
                        });
                    }
                }
            }
            chapters.push(make_chapter(book_title.to_string(), nodes));
        }
        Some(level) => {
            let mut current_title: Option<String> = None;
            let mut current_nodes: Vec<MdNode> = Vec::new();
            for node in nodes {
                let is_split = matches!(&node, MdNode::Heading { level: l, .. } if *l == level);
                if is_split {
                    if current_title.is_some() || !current_nodes.is_empty() {
                        let title = current_title
                            .take()
                            .unwrap_or_else(|| book_title.to_string());
                        let taken = std::mem::take(&mut current_nodes);
                        chapters.push(make_chapter(title, taken));
                    }
                    let heading = heading_text(&node);
                    let title = if heading.is_empty() {
                        book_title.to_string()
                    } else {
                        heading
                    };
                    toc.push(TocEntry {
                        title: title.clone(),
                        chapter_index: chapters.len(),
                        level: 1,
                        block: None,
                    });
                    current_title = Some(title);
                } else {
                    if level == 1 {
                        if let MdNode::Heading {
                            level: 2, spans, ..
                        } = &node
                        {
                            let sub: String = spans
                                .iter()
                                .map(|s| s.text.as_str())
                                .collect::<String>()
                                .trim()
                                .to_string();
                            if !sub.is_empty() {
                                toc.push(TocEntry {
                                    title: sub,
                                    chapter_index: chapters.len(),
                                    level: 2,
                                    block: Some(current_nodes.len()),
                                });
                            }
                        }
                    }
                    current_nodes.push(node);
                }
            }
            if current_title.is_some() || !current_nodes.is_empty() {
                chapters.push(make_chapter(
                    current_title.unwrap_or_else(|| book_title.to_string()),
                    current_nodes,
                ));
            }
        }
    }
    if chapters.is_empty() {
        chapters.push(make_chapter(book_title.to_string(), Vec::new()));
    }
    place_footnotes_by_chapter(&mut chapters, footnotes);
    if toc.is_empty() {
        toc = chapters
            .iter()
            .enumerate()
            .map(|(index, chapter)| TocEntry {
                title: chapter.title.clone(),
                chapter_index: index,
                level: 1,
                block: None,
            })
            .collect();
    }
    (chapters, toc)
}

fn heading_text(node: &MdNode) -> String {
    match node {
        MdNode::Heading { spans, .. } => spans
            .iter()
            .map(|s| s.text.as_str())
            .collect::<String>()
            .trim()
            .to_string(),
        _ => String::new(),
    }
}

fn make_chapter(title: String, nodes: Vec<MdNode>) -> Chapter {
    Chapter {
        native_document: Default::default(),
        title,
        blocks: render_nodes(nodes),
        source_href: None,
    }
}

fn render_nodes(nodes: Vec<MdNode>) -> Vec<ContentBlock> {
    nodes.into_iter().map(node_to_block).collect()
}

fn node_to_block(node: MdNode) -> ContentBlock {
    match node {
        MdNode::Heading {
            level,
            spans,
            inline,
        } => ContentBlock::Heading {
            native_style: NativeStyle {
                inline,
                align: Some("left".to_string()),
                size: Some(match level {
                    1 => 1.7,
                    2 => 1.45,
                    3 => 1.25,
                    4 => 1.12,
                    5 => 1.0,
                    _ => 0.95,
                }),
                before: Some(0.9),
                after: Some(0.5),
                indent: Some(0.0),
                ..Default::default()
            },
            level: (level + 1).clamp(3, 6),
            spans,
            anchor_id: None,
        },
        MdNode::Paragraph {
            spans,
            inline,
            style,
        } => {
            let mut style = *style;
            style.inline = inline;
            ContentBlock::Paragraph {
                native_style: style,
                spans,
                anchor_id: None,
            }
        }
        MdNode::Image { data, alt } => ContentBlock::Image {
            native_style: NativeStyle::default(),
            data,
            alt,
        },
        MdNode::Separator => ContentBlock::Separator,
    }
}

/// Resolve inline footnote references to chapter-local anchors and append each
/// chapter's own definitions at the end of that chapter, with back-links.
fn place_footnotes_by_chapter(chapters: &mut [Chapter], footnotes: &[(usize, String)]) {
    if footnotes.is_empty() {
        return;
    }
    let mut references: HashMap<usize, (usize, usize)> = HashMap::new();
    let mut chapter_numbers: Vec<Vec<usize>> = vec![Vec::new(); chapters.len()];
    for (ci, chapter) in chapters.iter_mut().enumerate() {
        for (bi, block) in chapter.blocks.iter_mut().enumerate() {
            let Some(spans) = block_spans_mut(block) else {
                continue;
            };
            for span in spans.iter_mut() {
                let Some(number) = span
                    .link_url
                    .as_deref()
                    .and_then(|url| url.strip_prefix("reader-footnote-ref:"))
                    .and_then(|raw| raw.parse::<usize>().ok())
                else {
                    continue;
                };
                span.link_url = Some(format!("reader-anchor:{ci}:{bi}"));
                references.entry(number).or_insert((ci, bi));
                if !chapter_numbers[ci].contains(&number) {
                    chapter_numbers[ci].push(number);
                }
            }
        }
    }
    for (ci, numbers) in chapter_numbers.iter().enumerate() {
        if numbers.is_empty() {
            continue;
        }
        let nodes = blocks::footnote_nodes(numbers, footnotes, &references);
        chapters[ci].blocks.extend(render_nodes(nodes));
    }
}

fn block_spans_mut(block: &mut ContentBlock) -> Option<&mut Vec<TextSpan>> {
    match block {
        ContentBlock::Heading { spans, .. } | ContentBlock::Paragraph { spans, .. } => Some(spans),
        _ => None,
    }
}
