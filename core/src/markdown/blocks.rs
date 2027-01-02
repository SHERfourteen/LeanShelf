//! Block-level Markdown parsing and rendering into reader nodes.

use super::inline::{self, BangKind, InlineResult, ParseContext};
use crate::epub::chapter::{InlineStyle, TextSpan};
use crate::epub::native::{InlinePresentation, ListLine, NativeStyle, TableCell, TableRow};
use std::collections::HashMap;
use std::path::{Component, Path};
use std::sync::Arc;

const MAX_IMAGE_BYTES: u64 = 8 * 1024 * 1024;

pub enum MdNode {
    Heading {
        level: u8,
        spans: Vec<TextSpan>,
        inline: Vec<InlinePresentation>,
    },
    Paragraph {
        spans: Vec<TextSpan>,
        inline: Vec<InlinePresentation>,
        style: Box<NativeStyle>,
    },
    Image {
        data: Arc<Vec<u8>>,
        alt: Option<String>,
    },
    Separator,
}

enum Block {
    Heading {
        level: u8,
        raw: String,
    },
    Paragraph {
        raw: String,
    },
    Code {
        text: String,
    },
    Quote {
        lines: Vec<String>,
    },
    List {
        items: Vec<ListItem>,
    },
    Table {
        header: Vec<String>,
        aligns: Vec<Option<String>>,
        rows: Vec<Vec<String>>,
    },
    Separator,
}

struct ListItem {
    depth: usize,
    marker: String,
    raw: String,
    indent: usize,
}

pub struct ParsedDocument {
    pub nodes: Vec<MdNode>,
    pub footnotes: Vec<(usize, String)>,
}

pub fn parse_document(body: &str, base_dir: &Path) -> ParsedDocument {
    let cleaned = strip_comments(body);
    let (blocks, refs, footnote_defs, footnote_order) = tokenize(&cleaned);
    drop(cleaned);
    let mut ctx = ParseContext {
        refs,
        footnote_defs,
        footnote_numbers: HashMap::new(),
        footnotes: Vec::new(),
    };
    let mut nodes = Vec::new();
    for block in blocks {
        render_block(block, base_dir, &mut ctx, &mut nodes);
    }
    for id in footnote_order {
        if !ctx.footnote_numbers.contains_key(&id) {
            ctx.footnote_number(&id);
        }
    }
    ParsedDocument {
        nodes,
        footnotes: ctx.footnotes,
    }
}

pub fn strip_comments(text: &str) -> String {
    #[derive(Clone, Copy, PartialEq)]
    enum State {
        Normal,
        Percent,
        Html,
    }
    let mut out = String::with_capacity(text.len());
    let mut state = State::Normal;
    let mut fence: Option<(char, usize)> = None;
    for raw_line in text.split_inclusive('\n') {
        let (line, newline) = match raw_line.strip_suffix('\n') {
            Some(l) => (l, "\n"),
            None => (raw_line, ""),
        };
        if let Some((ch, len)) = fence {
            out.push_str(line);
            out.push_str(newline);
            if is_fence_close(line.trim_start(), ch, len) {
                fence = None;
            }
            continue;
        }
        if state == State::Normal {
            if let Some((ch, len)) = fence_open(line.trim_start()) {
                fence = Some((ch, len));
                out.push_str(line);
                out.push_str(newline);
                continue;
            }
        }
        let chars: Vec<char> = line.chars().collect();
        let mut i = 0;
        let mut kept = String::new();
        while i < chars.len() {
            match state {
                State::Normal => {
                    if chars[i] == '%' && i + 1 < chars.len() && chars[i + 1] == '%' {
                        state = State::Percent;
                        i += 2;
                    } else if chars[i] == '<'
                        && i + 3 < chars.len()
                        && chars[i + 1] == '!'
                        && chars[i + 2] == '-'
                        && chars[i + 3] == '-'
                    {
                        state = State::Html;
                        i += 4;
                    } else {
                        kept.push(chars[i]);
                        i += 1;
                    }
                }
                State::Percent => {
                    if chars[i] == '%' && i + 1 < chars.len() && chars[i + 1] == '%' {
                        state = State::Normal;
                        i += 2;
                    } else {
                        i += 1;
                    }
                }
                State::Html => {
                    if chars[i] == '-'
                        && i + 2 < chars.len()
                        && chars[i + 1] == '-'
                        && chars[i + 2] == '>'
                    {
                        state = State::Normal;
                        i += 3;
                    } else {
                        i += 1;
                    }
                }
            }
        }
        out.push_str(&kept);
        out.push_str(newline);
    }
    out
}

type Tokenized = (
    Vec<Block>,
    HashMap<String, String>,
    HashMap<String, String>,
    Vec<String>,
);

fn tokenize(body: &str) -> Tokenized {
    let lines: Vec<&str> = body.split('\n').collect();
    let mut blocks = Vec::new();
    let mut refs: HashMap<String, String> = HashMap::new();
    let mut footnote_defs: HashMap<String, String> = HashMap::new();
    let mut footnote_order: Vec<String> = Vec::new();
    let n = lines.len();
    let mut i = 0;
    while i < n {
        let line = lines[i];
        if line.trim().is_empty() {
            i += 1;
            continue;
        }
        let trimmed = line.trim_start();
        if let Some((id, text)) = parse_footnote_def(line) {
            let key = id.trim().to_ascii_lowercase();
            let mut body_text = text.trim().to_string();
            let mut j = i + 1;
            while j < n
                && !lines[j].trim().is_empty()
                && (lines[j].starts_with("    ")
                    || lines[j].starts_with('\t')
                    || lines[j].starts_with("  "))
            {
                let cont = lines[j].trim();
                if !body_text.is_empty() {
                    body_text.push('\n');
                }
                body_text.push_str(cont);
                j += 1;
            }
            if !footnote_defs.contains_key(&key) {
                footnote_defs.insert(key.clone(), body_text);
                footnote_order.push(key);
            }
            i = j;
            continue;
        }
        if let Some((label, url)) = parse_ref_def(line) {
            refs.entry(label).or_insert(url);
            i += 1;
            continue;
        }
        if let Some((ch, len)) = fence_open(trimmed) {
            let mut content: Vec<&str> = Vec::new();
            let mut j = i + 1;
            while j < n {
                if is_fence_close(lines[j].trim_start(), ch, len) {
                    j += 1;
                    break;
                }
                content.push(lines[j]);
                j += 1;
            }
            blocks.push(Block::Code {
                text: content.join("\n"),
            });
            i = j;
            continue;
        }
        if let Some(rest) = trimmed.strip_prefix("$$") {
            let mut content: Vec<String> = Vec::new();
            let next;
            if let Some(inner) = rest.strip_suffix("$$") {
                let inner = inner.trim();
                if !inner.is_empty() {
                    content.push(inner.to_string());
                }
                next = i + 1;
            } else {
                let first = rest.trim();
                if !first.is_empty() {
                    content.push(first.to_string());
                }
                let mut j = i + 1;
                while j < n {
                    let l = lines[j].trim();
                    if let Some(inner) = l.strip_suffix("$$") {
                        let inner = inner.trim();
                        if !inner.is_empty() {
                            content.push(inner.to_string());
                        }
                        j += 1;
                        break;
                    }
                    content.push(lines[j].to_string());
                    j += 1;
                }
                next = j;
            }
            blocks.push(Block::Code {
                text: content.join("\n"),
            });
            i = next;
            continue;
        }
        if let Some((level, text)) = atx_heading(trimmed) {
            blocks.push(Block::Heading { level, raw: text });
            i += 1;
            continue;
        }
        if is_thematic_break(trimmed) {
            blocks.push(Block::Separator);
            i += 1;
            continue;
        }
        if trimmed.starts_with('>') {
            let mut qlines: Vec<String> = Vec::new();
            let mut j = i;
            while j < n {
                let l = lines[j];
                let t = l.trim_start();
                if let Some(rest) = t.strip_prefix('>') {
                    let rest = rest.strip_prefix(' ').unwrap_or(rest);
                    qlines.push(rest.trim_end().to_string());
                    j += 1;
                } else if l.trim().is_empty() {
                    let mut k = j + 1;
                    while k < n && lines[k].trim().is_empty() {
                        k += 1;
                    }
                    if k < n && lines[k].trim_start().starts_with('>') {
                        qlines.push(String::new());
                        j += 1;
                    } else {
                        break;
                    }
                } else {
                    break;
                }
            }
            blocks.push(Block::Quote { lines: qlines });
            i = j;
            continue;
        }
        if parse_list_item(trimmed).is_some() {
            let (block, next) = collect_list(&lines, i);
            blocks.push(block);
            i = next;
            continue;
        }
        if line.contains('|') && i + 1 < n && parse_delimiter_row(lines[i + 1]).is_some() {
            let header = split_table_row(line);
            let aligns = parse_delimiter_row(lines[i + 1]).unwrap_or_default();
            let mut rows = Vec::new();
            let mut j = i + 2;
            while j < n && !lines[j].trim().is_empty() && lines[j].contains('|') {
                rows.push(split_table_row(lines[j]));
                j += 1;
            }
            blocks.push(Block::Table {
                header,
                aligns,
                rows,
            });
            i = j;
            continue;
        }
        if is_indented_code(line) {
            let mut content: Vec<String> = Vec::new();
            let mut j = i;
            while j < n {
                let l = lines[j];
                if l.trim().is_empty() {
                    content.push(String::new());
                    j += 1;
                    continue;
                }
                if is_indented_code(l) {
                    content.push(strip_indent_code(l));
                    j += 1;
                } else {
                    break;
                }
            }
            while content.last().is_some_and(|l| l.is_empty()) {
                content.pop();
            }
            blocks.push(Block::Code {
                text: content.join("\n"),
            });
            i = j;
            continue;
        }
        let mut para: Vec<String> = Vec::new();
        let mut heading_level: Option<u8> = None;
        while i < n {
            let l = lines[i];
            if l.trim().is_empty() {
                break;
            }
            let t = l.trim_start();
            if !para.is_empty() {
                if let Some(lvl) = setext_level(t.trim()) {
                    heading_level = Some(lvl);
                    i += 1;
                    break;
                }
                if is_block_start(&lines, i) {
                    break;
                }
            }
            para.push(l.to_string());
            i += 1;
        }
        let raw = join_paragraph_lines(&para);
        if let Some(level) = heading_level {
            blocks.push(Block::Heading { level, raw });
        } else if !raw.trim().is_empty() {
            blocks.push(Block::Paragraph { raw });
        }
    }
    (blocks, refs, footnote_defs, footnote_order)
}

fn collect_list(lines: &[&str], start: usize) -> (Block, usize) {
    let n = lines.len();
    let mut items: Vec<ListItem> = Vec::new();
    let mut indent_stack: Vec<usize> = Vec::new();
    let mut i = start;
    while i < n {
        let line = lines[i];
        if line.trim().is_empty() {
            let mut k = i + 1;
            while k < n && lines[k].trim().is_empty() {
                k += 1;
            }
            if k < n
                && parse_list_item(lines[k].trim_start()).is_some()
                && !is_thematic_break(lines[k].trim_start())
            {
                i = k;
                continue;
            }
            break;
        }
        let trimmed = line.trim_start();
        let indent = indent_width(line);
        if is_thematic_break(trimmed) {
            break;
        }
        if let Some(parsed) = parse_list_item(trimmed) {
            while indent_stack.last().is_some_and(|&x| x > indent) {
                indent_stack.pop();
            }
            if indent_stack.last() != Some(&indent) {
                indent_stack.push(indent);
            }
            let depth = indent_stack.len().clamp(1, 8);
            items.push(ListItem {
                depth,
                marker: parsed.marker,
                raw: parsed.rest,
                indent,
            });
            i += 1;
        } else if let Some(last) = items.last_mut() {
            if indent > last.indent && !is_block_start(lines, i) {
                let cont = trimmed.trim_end();
                if !cont.is_empty() {
                    if !last.raw.is_empty() {
                        last.raw.push(' ');
                    }
                    last.raw.push_str(cont);
                }
                i += 1;
            } else {
                break;
            }
        } else {
            break;
        }
    }
    (Block::List { items }, i)
}

struct ParsedItem {
    marker: String,
    rest: String,
}

fn parse_list_item(trimmed: &str) -> Option<ParsedItem> {
    for bullet in ['-', '*', '+'] {
        if let Some(rest) = trimmed.strip_prefix(bullet) {
            if rest.is_empty() || rest.starts_with(' ') || rest.starts_with('\t') {
                let rest = rest.trim_start();
                if let Some(after) = rest.strip_prefix("[ ]") {
                    if after.is_empty() || after.starts_with(' ') || after.starts_with('\t') {
                        return Some(ParsedItem {
                            marker: "☐".to_string(),
                            rest: after.trim_start().to_string(),
                        });
                    }
                }
                if let Some(after) = rest
                    .strip_prefix("[x]")
                    .or_else(|| rest.strip_prefix("[X]"))
                {
                    if after.is_empty() || after.starts_with(' ') || after.starts_with('\t') {
                        return Some(ParsedItem {
                            marker: "☑".to_string(),
                            rest: after.trim_start().to_string(),
                        });
                    }
                }
                return Some(ParsedItem {
                    marker: "•".to_string(),
                    rest: rest.to_string(),
                });
            }
        }
    }
    let digits_end = trimmed.chars().take_while(|c| c.is_ascii_digit()).count();
    if digits_end > 0 && digits_end <= 9 {
        let after = &trimmed[digits_end..];
        if let Some(rest) = after.strip_prefix('.').or_else(|| after.strip_prefix(')')) {
            if rest.is_empty() || rest.starts_with(' ') || rest.starts_with('\t') {
                let number = trimmed[..digits_end].parse::<u32>().unwrap_or(1);
                return Some(ParsedItem {
                    marker: format!("{number}."),
                    rest: rest.trim_start().to_string(),
                });
            }
        }
    }
    None
}

fn indent_width(line: &str) -> usize {
    let mut width = 0;
    for c in line.chars() {
        match c {
            ' ' => width += 1,
            '\t' => width += 4,
            _ => break,
        }
    }
    width
}

fn is_indented_code(line: &str) -> bool {
    line.starts_with("    ") || line.starts_with('\t')
}

fn strip_indent_code(line: &str) -> String {
    if let Some(rest) = line.strip_prefix('\t') {
        return rest.to_string();
    }
    let mut rest = line;
    for _ in 0..4 {
        if let Some(r) = rest.strip_prefix(' ') {
            rest = r;
        } else {
            break;
        }
    }
    rest.to_string()
}

fn atx_heading(trimmed: &str) -> Option<(u8, String)> {
    let hashes = trimmed.chars().take_while(|&c| c == '#').count();
    if hashes == 0 || hashes > 6 {
        return None;
    }
    let rest = &trimmed[hashes..];
    if !rest.is_empty() && !rest.starts_with(' ') && !rest.starts_with('\t') {
        return None;
    }
    let mut text = rest.trim();
    let stripped = text.trim_end_matches('#');
    if stripped.len() != text.len() && (stripped.is_empty() || stripped.ends_with(' ')) {
        text = stripped.trim_end();
    }
    Some((hashes as u8, text.to_string()))
}

fn setext_level(trimmed: &str) -> Option<u8> {
    let mut chars = trimmed.chars();
    let first = chars.next()?;
    if !matches!(first, '=' | '-') {
        return None;
    }
    if chars.all(|c| c == first) {
        Some(if first == '=' { 1 } else { 2 })
    } else {
        None
    }
}

fn is_thematic_break(trimmed: &str) -> bool {
    let compact: String = trimmed.chars().filter(|c| !c.is_whitespace()).collect();
    if compact.len() < 3 {
        return false;
    }
    let mut chars = compact.chars();
    let Some(first) = chars.next() else {
        return false;
    };
    matches!(first, '-' | '*' | '_') && chars.all(|c| c == first)
}

fn fence_open(trimmed: &str) -> Option<(char, usize)> {
    let ch = trimmed.chars().next()?;
    if ch != '`' && ch != '~' {
        return None;
    }
    let len = trimmed.chars().take_while(|&c| c == ch).count();
    if len < 3 {
        return None;
    }
    Some((ch, len))
}

fn is_fence_close(trimmed: &str, ch: char, len: usize) -> bool {
    let run = trimmed.chars().take_while(|&c| c == ch).count();
    run >= len && trimmed[run..].trim().is_empty()
}

fn parse_footnote_def(line: &str) -> Option<(String, String)> {
    let t = line.trim_start();
    let rest = t.strip_prefix("[^")?;
    let close = rest.find("]:")?;
    let id = &rest[..close];
    if id.is_empty() || id.contains(']') || id.contains('[') {
        return None;
    }
    let text = &rest[close + 2..];
    Some((id.to_string(), text.to_string()))
}

fn parse_ref_def(line: &str) -> Option<(String, String)> {
    let t = line.trim_start();
    if !t.starts_with('[') || t.starts_with("[^") {
        return None;
    }
    let rest = &t[1..];
    let close = rest.find("]:")?;
    let label = &rest[..close];
    if label.is_empty() || label.contains('[') || label.contains(']') {
        return None;
    }
    let after = rest[close + 2..].trim();
    if after.is_empty() {
        return None;
    }
    let url = if let Some(stripped) = after.strip_prefix('<') {
        stripped.split('>').next().unwrap_or(stripped).to_string()
    } else {
        after.split_whitespace().next().unwrap_or("").to_string()
    };
    if url.is_empty() {
        return None;
    }
    Some((inline::normalize_label(label), url))
}

fn split_table_row(line: &str) -> Vec<String> {
    let t = line.trim();
    let t = t.strip_prefix('|').unwrap_or(t);
    let t = t.strip_suffix('|').unwrap_or(t);
    let mut cells = Vec::new();
    let mut cur = String::new();
    let mut chars = t.chars().peekable();
    while let Some(c) = chars.next() {
        if c == '\\' {
            if let Some(&next) = chars.peek() {
                if next == '|' {
                    cur.push('|');
                    chars.next();
                    continue;
                }
            }
            cur.push(c);
        } else if c == '|' {
            cells.push(cur.trim().to_string());
            cur.clear();
        } else {
            cur.push(c);
        }
    }
    cells.push(cur.trim().to_string());
    cells
}

fn parse_delimiter_row(line: &str) -> Option<Vec<Option<String>>> {
    let t = line.trim();
    if !t.contains('|') {
        return None;
    }
    let cells = split_table_row(t);
    if cells.is_empty() {
        return None;
    }
    let mut aligns = Vec::with_capacity(cells.len());
    for cell in &cells {
        let c = cell.trim();
        let left = c.starts_with(':');
        let right = c.ends_with(':');
        let core = c.trim_start_matches(':').trim_end_matches(':');
        if core.is_empty() || !core.chars().all(|ch| ch == '-') {
            return None;
        }
        aligns.push(match (left, right) {
            (true, true) => Some("center".to_string()),
            (true, false) => Some("left".to_string()),
            (false, true) => Some("right".to_string()),
            (false, false) => None,
        });
    }
    Some(aligns)
}

fn is_block_start(lines: &[&str], idx: usize) -> bool {
    let n = lines.len();
    if idx >= n {
        return false;
    }
    let line = lines[idx];
    let trimmed = line.trim_start();
    if trimmed.is_empty() {
        return true;
    }
    if fence_open(trimmed).is_some() {
        return true;
    }
    if trimmed.starts_with("$$") {
        return true;
    }
    if atx_heading(trimmed).is_some() {
        return true;
    }
    if is_thematic_break(trimmed) {
        return true;
    }
    if trimmed.starts_with('>') {
        return true;
    }
    if parse_footnote_def(line).is_some() || parse_ref_def(line).is_some() {
        return true;
    }
    if parse_list_item(trimmed).is_some() {
        return true;
    }
    if line.contains('|') && idx + 1 < n && parse_delimiter_row(lines[idx + 1]).is_some() {
        return true;
    }
    false
}

fn join_paragraph_lines(lines: &[String]) -> String {
    let mut out = String::new();
    let mut prev_hard = false;
    let mut prev_last: Option<char> = None;
    for (idx, raw) in lines.iter().enumerate() {
        let trailing_spaces = raw
            .chars()
            .rev()
            .take_while(|&c| c == ' ' || c == '\t')
            .count();
        let mut hard = trailing_spaces >= 2;
        let mut content = raw.trim_end().to_string();
        if content.ends_with('\\') {
            let backslashes = content.chars().rev().take_while(|&c| c == '\\').count();
            if backslashes % 2 == 1 {
                hard = true;
                content.pop();
            }
        }
        let content = content.trim().to_string();
        if idx > 0 {
            if prev_hard {
                out.push('\n');
            } else {
                let next_first = content.chars().next();
                let cjk_prev = prev_last.is_some_and(|c| !c.is_ascii());
                let cjk_next = next_first.is_some_and(|c| !c.is_ascii());
                if !(cjk_prev && cjk_next) && !out.is_empty() && !content.is_empty() {
                    out.push(' ');
                }
            }
        }
        out.push_str(&content);
        prev_hard = hard;
        prev_last = content.chars().last();
    }
    out
}

fn render_block(block: Block, base_dir: &Path, ctx: &mut ParseContext, out: &mut Vec<MdNode>) {
    match block {
        Block::Heading { level, raw } => {
            let result = inline::parse_inline(&raw, ctx);
            out.push(MdNode::Heading {
                level,
                spans: result.spans,
                inline: result.inline,
            });
        }
        Block::Paragraph { raw } => render_paragraph(&raw, base_dir, ctx, out),
        Block::Code { text } => {
            let style = NativeStyle {
                pre: true,
                family: Some("monospace".to_string()),
                size: Some(0.92),
                indent: Some(0.0),
                line: Some(1.35),
                before: Some(0.7),
                after: Some(0.7),
                ..Default::default()
            };
            out.push(MdNode::Paragraph {
                spans: vec![plain_span(&text)],
                inline: Vec::new(),
                style: Box::new(style),
            });
        }
        Block::Quote { lines } => render_quote(&lines, ctx, out),
        Block::List { items } => render_list(&items, ctx, out),
        Block::Table {
            header,
            aligns,
            rows,
        } => render_table(&header, &aligns, &rows, ctx, out),
        Block::Separator => out.push(MdNode::Separator),
    }
}

fn render_paragraph(raw: &str, base_dir: &Path, ctx: &mut ParseContext, out: &mut Vec<MdNode>) {
    let chars: Vec<char> = raw.chars().collect();
    let end = chars.len();
    let mut i = 0;
    let mut seg_start = 0;
    while i < end {
        if chars[i] == '!' {
            if let Some(token) = inline::parse_bang(&chars, i, end) {
                if i > seg_start {
                    let seg: String = chars[seg_start..i].iter().collect();
                    push_inline_paragraph(&seg, ctx, out);
                }
                match token.kind {
                    BangKind::Image { alt, target } => {
                        if let Some((data, alt)) = resolve_image(&target, &alt, base_dir) {
                            out.push(MdNode::Image {
                                data,
                                alt: Some(alt),
                            });
                        } else {
                            push_placeholder(&format!("[图片: {alt}]"), out);
                        }
                    }
                    BangKind::Embed { target } => {
                        let (path_part, alias) = inline::split_embed(&target);
                        if inline::is_image_name(path_part) {
                            let alt = if alias.is_empty() {
                                path_part.to_string()
                            } else {
                                alias.to_string()
                            };
                            if let Some((data, alt)) = resolve_image(path_part, &alt, base_dir) {
                                out.push(MdNode::Image {
                                    data,
                                    alt: Some(alt),
                                });
                            } else {
                                push_placeholder(&format!("[图片: {alt}]"), out);
                            }
                        } else {
                            push_placeholder(&format!("[嵌入: {path_part}]"), out);
                        }
                    }
                }
                i = token.after;
                seg_start = i;
                continue;
            }
        }
        i += 1;
    }
    if seg_start < end {
        let seg: String = chars[seg_start..end].iter().collect();
        push_inline_paragraph(&seg, ctx, out);
    }
}

fn push_inline_paragraph(seg: &str, ctx: &mut ParseContext, out: &mut Vec<MdNode>) {
    if seg.trim().is_empty() {
        return;
    }
    let InlineResult { spans, inline } = inline::parse_inline(seg, ctx);
    out.push(MdNode::Paragraph {
        spans,
        inline,
        style: Box::new(NativeStyle::default()),
    });
}

fn push_placeholder(text: &str, out: &mut Vec<MdNode>) {
    out.push(MdNode::Paragraph {
        spans: vec![plain_span(text)],
        inline: Vec::new(),
        style: Box::new(NativeStyle::default()),
    });
}

fn plain_span(text: &str) -> TextSpan {
    TextSpan {
        text: text.to_string(),
        style: InlineStyle::Normal,
        link_url: None,
        correction: None,
    }
}

fn resolve_image(target: &str, alt: &str, base_dir: &Path) -> Option<(Arc<Vec<u8>>, String)> {
    let target = target.trim();
    if target.is_empty() {
        return None;
    }
    let lower = target.to_ascii_lowercase();
    if lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("data:")
        || lower.starts_with("file:")
    {
        return None;
    }
    let clean = target.split(['?', '#']).next().unwrap_or(target);
    let decoded = percent_decode(clean);
    if !inline::is_image_name(&decoded) {
        return None;
    }
    let rel = Path::new(&decoded);
    if rel.is_absolute() || rel.components().any(|c| matches!(c, Component::ParentDir)) {
        return None;
    }
    let full = base_dir.join(rel);
    let meta = std::fs::metadata(&full).ok()?;
    if !meta.is_file() || meta.len() > MAX_IMAGE_BYTES {
        return None;
    }
    let data = std::fs::read(&full).ok()?;
    if data.len() as u64 > MAX_IMAGE_BYTES {
        return None;
    }
    let alt = if alt.trim().is_empty() {
        decoded.rsplit('/').next().unwrap_or(&decoded).to_string()
    } else {
        alt.trim().to_string()
    };
    Some((Arc::new(data), alt))
}

fn percent_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(high), Some(low)) = (hex_value(bytes[i + 1]), hex_value(bytes[i + 2])) {
                out.push(high * 16 + low);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn hex_value(byte: u8) -> Option<u8> {
    match byte {
        b'0'..=b'9' => Some(byte - b'0'),
        b'a'..=b'f' => Some(byte - b'a' + 10),
        b'A'..=b'F' => Some(byte - b'A' + 10),
        _ => None,
    }
}

fn render_quote(lines: &[String], ctx: &mut ParseContext, out: &mut Vec<MdNode>) {
    render_quote_body(lines, ctx, out, None);
}

fn push_callout_title(title: String, kind: &str, out: &mut Vec<MdNode>) {
    let title_span = TextSpan {
        text: title,
        style: InlineStyle::Bold,
        link_url: None,
        correction: None,
    };
    let mut style = quote_style();
    style.callout = Some(kind.to_string());
    style.bold = true;
    style.before = Some(0.6);
    style.after = Some(0.2);
    out.push(MdNode::Paragraph {
        spans: vec![title_span],
        inline: Vec::new(),
        style: Box::new(style),
    });
}

fn parse_callout(line: &str) -> Option<(String, String)> {
    let rest = line.strip_prefix("[!")?;
    let close = rest.find(']')?;
    let kind = rest[..close].trim().to_ascii_lowercase();
    if kind.is_empty() {
        return None;
    }
    let mut after = rest[close + 1..].trim_start();
    if let Some(stripped) = after.strip_prefix(['+', '-']) {
        after = stripped.trim_start();
    }
    let title = if after.is_empty() {
        let mut chars = kind.chars();
        match chars.next() {
            Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
            None => kind.clone(),
        }
    } else {
        after.to_string()
    };
    Some((kind, title))
}

fn render_quote_body(
    lines: &[String],
    ctx: &mut ParseContext,
    out: &mut Vec<MdNode>,
    callout: Option<&str>,
) {
    let mut group: Vec<String> = Vec::new();
    let mut pos = 0;
    while pos < lines.len() {
        let line = &lines[pos];
        if line.trim_start().starts_with('>') {
            if !group.is_empty() {
                render_plain_group(&group, ctx, out, callout);
                group.clear();
            }
            let mut nested = Vec::new();
            while pos < lines.len() {
                let Some(stripped) = lines[pos].trim_start().strip_prefix('>') else {
                    break;
                };
                nested.push(stripped.strip_prefix(' ').unwrap_or(stripped).to_string());
                pos += 1;
            }
            render_quote(&nested, ctx, out);
            continue;
        }
        if line.trim().is_empty() {
            if !group.is_empty() {
                render_plain_group(&group, ctx, out, callout);
                group.clear();
            }
        } else {
            group.push(line.clone());
        }
        pos += 1;
    }
    if !group.is_empty() {
        render_plain_group(&group, ctx, out, callout);
    }
}

fn render_plain_group(
    group: &[String],
    ctx: &mut ParseContext,
    out: &mut Vec<MdNode>,
    callout: Option<&str>,
) {
    // Tokenizer merges adjacent quotes separated by blank lines into one block,
    // so each non-blank group may start a new callout header.
    if let Some((kind, title)) = parse_callout(group[0].trim()) {
        push_callout_title(title, &kind, out);
        if group.len() > 1 {
            render_quote_body(&group[1..], ctx, out, Some(&kind));
        }
        return;
    }
    flush_quote_group(group, ctx, out, callout);
}

fn flush_quote_group(
    group: &[String],
    ctx: &mut ParseContext,
    out: &mut Vec<MdNode>,
    callout: Option<&str>,
) {
    let raw = join_paragraph_lines(group);
    if raw.trim().is_empty() {
        return;
    }
    let InlineResult { spans, inline } = inline::parse_inline(&raw, ctx);
    let mut style = quote_style();
    if let Some(kind) = callout {
        style.callout = Some(kind.to_string());
        style.before = Some(0.1);
        style.after = Some(0.6);
    } else {
        style.before = Some(0.3);
        style.after = Some(0.3);
    }
    out.push(MdNode::Paragraph {
        spans,
        inline,
        style: Box::new(style),
    });
}

fn quote_style() -> NativeStyle {
    NativeStyle {
        quote: true,
        indent: Some(0.0),
        ..Default::default()
    }
}

fn render_list(items: &[ListItem], ctx: &mut ParseContext, out: &mut Vec<MdNode>) {
    if items.is_empty() {
        return;
    }
    let mut spans: Vec<TextSpan> = Vec::new();
    let mut lines: Vec<ListLine> = Vec::new();
    let mut offset = 0usize;
    for (idx, item) in items.iter().enumerate() {
        let text = inline::plain_text(&item.raw, ctx);
        let len = text.chars().count();
        lines.push(ListLine {
            start: offset,
            end: offset + len,
            text: text.clone(),
            depth: item.depth,
            marker: item.marker.clone(),
        });
        if !text.is_empty() {
            spans.push(plain_span(&text));
        }
        offset += len;
        if idx + 1 < items.len() {
            spans.push(plain_span("\n"));
            offset += 1;
        }
    }
    let style = NativeStyle {
        list: lines,
        list_depth: 0,
        ..Default::default()
    };
    out.push(MdNode::Paragraph {
        spans,
        inline: Vec::new(),
        style: Box::new(style),
    });
}

/// Build a chapter-local footnote appendix with clickable back-links to each reference.
pub fn footnote_nodes(
    numbers: &[usize],
    footnotes: &[(usize, String)],
    references: &HashMap<usize, (usize, usize)>,
) -> Vec<MdNode> {
    let mut out = Vec::new();
    out.push(MdNode::Heading {
        level: 3,
        spans: vec![plain_span("注释")],
        inline: Vec::new(),
    });
    let mut spans: Vec<TextSpan> = Vec::new();
    let mut inline: Vec<InlinePresentation> = Vec::new();
    let mut offset = 0usize;
    for (idx, &number) in numbers.iter().enumerate() {
        let Some((_, text)) = footnotes.iter().find(|(n, _)| *n == number) else {
            continue;
        };
        let label = format!("[{number}] ");
        let back_link = references
            .get(&number)
            .map(|(ci, bi)| format!("reader-anchor:{ci}:{bi}"));
        spans.push(TextSpan {
            text: label,
            style: InlineStyle::Normal,
            link_url: back_link,
            correction: None,
        });
        offset += format!("[{number}] ").chars().count();
        let mut ctx = ParseContext::default();
        let InlineResult {
            spans: def_spans,
            inline: def_inline,
        } = inline::parse_inline(text, &mut ctx);
        for mut item in def_inline {
            item.start += offset;
            item.end += offset;
            inline.push(item);
        }
        spans.extend(def_spans);
        offset += text.chars().count();
        if idx + 1 < numbers.len() {
            spans.push(plain_span("\n"));
            offset += 1;
        }
    }
    if !spans.is_empty() {
        out.push(MdNode::Paragraph {
            spans,
            inline,
            style: Box::new(NativeStyle {
                before: Some(0.3),
                after: Some(0.8),
                indent: Some(0.0),
                ..Default::default()
            }),
        });
    }
    out
}

fn render_table(
    header: &[String],
    aligns: &[Option<String>],
    rows: &[Vec<String>],
    ctx: &mut ParseContext,
    out: &mut Vec<MdNode>,
) {
    let columns = header.len().max(1);
    let mut spans: Vec<TextSpan> = Vec::new();
    let mut block_inline: Vec<InlinePresentation> = Vec::new();
    let mut table = TableRow {
        columns,
        ..Default::default()
    };
    let mut offset = 0usize;
    let mut all_rows: Vec<&[String]> = Vec::with_capacity(rows.len() + 1);
    all_rows.push(header);
    for row in rows {
        all_rows.push(row.as_slice());
    }
    let total_rows = all_rows.len();
    for (r, row) in all_rows.iter().enumerate() {
        let is_header = r == 0;
        for c in 0..columns {
            let raw = row.get(c).map(String::as_str).unwrap_or("");
            let InlineResult {
                spans: cell_spans,
                inline: cell_inline,
            } = inline::parse_inline(raw, ctx);
            let text: String = cell_spans.iter().map(|s| s.text.as_str()).collect();
            let len = text.chars().count();
            let align = aligns.get(c).cloned().flatten();
            table.cells.push(TableCell {
                start: offset,
                end: offset + len,
                text,
                header: is_header,
                span: 1,
                align,
                spans: cell_spans.clone(),
                inline: cell_inline.clone(),
            });
            for mut item in cell_inline {
                item.start += offset;
                item.end += offset;
                block_inline.push(item);
            }
            spans.extend(cell_spans);
            offset += len;
            if c + 1 < columns {
                spans.push(plain_span("\t"));
                offset += 1;
            }
        }
        if r + 1 < total_rows {
            spans.push(plain_span("\n"));
            offset += 1;
        }
    }
    let style = NativeStyle {
        table: Some(table),
        inline: block_inline,
        ..Default::default()
    };
    out.push(MdNode::Paragraph {
        spans,
        inline: Vec::new(),
        style: Box::new(style),
    });
}
