//! Inline Markdown parsing into reader spans and native annotations.

use crate::epub::chapter::{InlineStyle, TextSpan};
use crate::epub::native::InlinePresentation;
use std::collections::HashMap;

pub const HIGHLIGHT_COLOR: &str = "#B26A00";
const MAX_DEPTH: usize = 32;

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Annotation {
    Strike,
    Highlight,
    Code,
}

#[derive(Clone, Debug, Default)]
pub struct ParseContext {
    pub refs: HashMap<String, String>,
    pub footnote_defs: HashMap<String, String>,
    pub footnote_numbers: HashMap<String, usize>,
    pub footnotes: Vec<(usize, String)>,
}

impl ParseContext {
    pub fn footnote_number(&mut self, id: &str) -> usize {
        let key = id.trim().to_ascii_lowercase();
        if let Some(&number) = self.footnote_numbers.get(&key) {
            return number;
        }
        let number = self.footnotes.len() + 1;
        self.footnote_numbers.insert(key.clone(), number);
        let text = self.footnote_defs.get(&key).cloned().unwrap_or_default();
        self.footnotes.push((number, text));
        number
    }
}

#[derive(Clone, Debug, Default)]
pub struct InlineResult {
    pub spans: Vec<TextSpan>,
    pub inline: Vec<InlinePresentation>,
}

#[derive(Clone, Debug, Default, PartialEq)]
struct Style {
    bold: bool,
    italic: bool,
    link: Option<String>,
    annotations: Vec<Annotation>,
}

#[derive(Clone, Debug)]
struct Piece {
    text: String,
    style: Style,
}

pub enum BangKind {
    Image { alt: String, target: String },
    Embed { target: String },
}

pub struct BangToken {
    pub kind: BangKind,
    pub after: usize,
}

pub fn parse_inline(text: &str, ctx: &mut ParseContext) -> InlineResult {
    let chars: Vec<char> = text.chars().collect();
    let mut pieces = Vec::new();
    let style = Style::default();
    parse_range(&chars, 0, chars.len(), ctx, &style, &mut pieces, 0);
    build(&pieces)
}

pub fn plain_text(text: &str, ctx: &mut ParseContext) -> String {
    let result = parse_inline(text, ctx);
    let mut out = String::new();
    for span in &result.spans {
        out.push_str(&span.text);
    }
    out
}

pub fn normalize_label(label: &str) -> String {
    label
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

pub fn is_image_name(path: &str) -> bool {
    let clean = path.split(['?', '#']).next().unwrap_or(path);
    let ext = std::path::Path::new(clean)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    matches!(
        ext.as_str(),
        "png" | "jpg" | "jpeg" | "gif" | "webp" | "svg"
    )
}

pub fn split_embed(inner: &str) -> (&str, &str) {
    match inner.split_once('|') {
        Some((target, alias)) => (target.trim(), alias.trim()),
        None => (inner.trim(), ""),
    }
}

pub fn parse_bang(chars: &[char], i: usize, end: usize) -> Option<BangToken> {
    if i + 1 >= end || chars[i] != '!' || chars[i + 1] != '[' {
        return None;
    }
    if i + 2 < end && chars[i + 2] == '[' {
        let mut j = i + 3;
        while j + 1 < end {
            if chars[j] == ']' && chars[j + 1] == ']' {
                let inner: String = chars[i + 3..j].iter().collect();
                return Some(BangToken {
                    kind: BangKind::Embed { target: inner },
                    after: j + 2,
                });
            }
            j += 1;
        }
        return None;
    }
    let close = find_matching_bracket(chars, i + 1, end)?;
    if close + 1 < end && chars[close + 1] == '(' {
        if let Some(rparen) = find_matching_paren(chars, close + 1, end) {
            let alt: String = chars[i + 2..close].iter().collect();
            let raw: String = chars[close + 2..rparen].iter().collect();
            let target = extract_url(&raw);
            return Some(BangToken {
                kind: BangKind::Image {
                    alt: alt.trim().to_string(),
                    target,
                },
                after: rparen + 1,
            });
        }
    }
    None
}

fn parse_range(
    chars: &[char],
    start: usize,
    end: usize,
    ctx: &mut ParseContext,
    st: &Style,
    out: &mut Vec<Piece>,
    depth: usize,
) {
    if depth > MAX_DEPTH {
        push_piece(out, chars[start..end].iter().collect(), st);
        return;
    }
    let mut i = start;
    while i < end {
        let c = chars[i];
        match c {
            '\\' => {
                if i + 1 < end && is_escapable(chars[i + 1]) {
                    push_piece(out, chars[i + 1].to_string(), st);
                    i += 2;
                } else {
                    push_piece(out, "\\".to_string(), st);
                    i += 1;
                }
            }
            '`' => {
                let run = count_run(chars, i, end, '`');
                if let Some(close) = find_code_close(chars, i + run, end, run) {
                    let content: String = chars[i + run..close].iter().collect();
                    let mut s = st.clone();
                    s.annotations.push(Annotation::Code);
                    push_piece(out, content, &s);
                    i = close + run;
                } else {
                    push_piece(out, "`".repeat(run), st);
                    i += run;
                }
            }
            '$' => {
                let run = count_run(chars, i, end, '$').min(2);
                if let Some(close) = find_delim_close(chars, i + run, end, '$', run) {
                    let content: String = chars[i + run..close].iter().collect();
                    let mut s = st.clone();
                    s.annotations.push(Annotation::Code);
                    push_piece(out, content, &s);
                    i = close + run;
                } else {
                    push_piece(out, "$".repeat(run), st);
                    i += run;
                }
            }
            '~' => {
                if i + 1 < end && chars[i + 1] == '~' {
                    if let Some(close) = find_delim_close(chars, i + 2, end, '~', 2) {
                        let mut s = st.clone();
                        s.annotations.push(Annotation::Strike);
                        parse_range(chars, i + 2, close, ctx, &s, out, depth + 1);
                        i = close + 2;
                    } else {
                        push_piece(out, "~~".to_string(), st);
                        i += 2;
                    }
                } else {
                    push_piece(out, "~".to_string(), st);
                    i += 1;
                }
            }
            '=' => {
                if i + 1 < end && chars[i + 1] == '=' {
                    if let Some(close) = find_delim_close(chars, i + 2, end, '=', 2) {
                        let mut s = st.clone();
                        s.annotations.push(Annotation::Highlight);
                        parse_range(chars, i + 2, close, ctx, &s, out, depth + 1);
                        i = close + 2;
                    } else {
                        push_piece(out, "==".to_string(), st);
                        i += 2;
                    }
                } else {
                    push_piece(out, "=".to_string(), st);
                    i += 1;
                }
            }
            '*' | '_' => {
                let run = count_run(chars, i, end, c).min(3);
                if c == '_' && !can_open_underscore(chars, i, end) {
                    push_piece(out, c.to_string(), st);
                    i += 1;
                    continue;
                }
                let mut matched = false;
                for k in (1..=run).rev() {
                    if i + k >= end || chars[i + k].is_whitespace() {
                        continue;
                    }
                    if let Some(close) = find_emphasis_close(chars, i + k, end, c, k) {
                        let mut s = st.clone();
                        match k {
                            3 => {
                                s.bold = true;
                                s.italic = true;
                            }
                            2 => s.bold = true,
                            _ => s.italic = true,
                        }
                        parse_range(chars, i + k, close, ctx, &s, out, depth + 1);
                        i = close + k;
                        matched = true;
                        break;
                    }
                }
                if !matched {
                    push_piece(out, c.to_string().repeat(run), st);
                    i += run;
                }
            }
            '[' => {
                if i + 1 < end && chars[i + 1] == '[' {
                    if let Some((display, after)) = parse_wikilink(chars, i, end) {
                        push_piece(out, display, st);
                        i = after;
                        continue;
                    }
                }
                if i + 1 < end && chars[i + 1] == '^' {
                    if let Some(close) = find_char(chars, i + 2, end, ']') {
                        let id: String = chars[i + 2..close].iter().collect();
                        let id = id.trim();
                        if !id.is_empty() {
                            let number = ctx.footnote_number(id);
                            let mut ref_style = st.clone();
                            ref_style.link = Some(format!("reader-footnote-ref:{number}"));
                            push_piece(out, format!("[{number}]"), &ref_style);
                            i = close + 1;
                            continue;
                        }
                    }
                }
                if let Some(((inner_start, inner_end), after, url)) = parse_link(chars, i, end, ctx)
                {
                    let mut inner_style = st.clone();
                    inner_style.link = Some(url);
                    parse_range(
                        chars,
                        inner_start,
                        inner_end,
                        ctx,
                        &inner_style,
                        out,
                        depth + 1,
                    );
                    i = after;
                    continue;
                }
                push_piece(out, "[".to_string(), st);
                i += 1;
            }
            '!' => {
                if let Some(token) = parse_bang(chars, i, end) {
                    match token.kind {
                        BangKind::Image { alt, .. } => {
                            push_piece(out, format!("[图片: {}]", alt.trim()), st);
                        }
                        BangKind::Embed { target } => {
                            let (path, alias) = split_embed(&target);
                            if is_image_name(path) {
                                let alt = if alias.is_empty() { path } else { alias };
                                push_piece(out, format!("[图片: {alt}]"), st);
                            } else {
                                push_piece(out, format!("[嵌入: {path}]"), st);
                            }
                        }
                    }
                    i = token.after;
                } else {
                    push_piece(out, "!".to_string(), st);
                    i += 1;
                }
            }
            '<' => {
                if let Some((text, url, after)) = parse_autolink(chars, i, end) {
                    let mut s = st.clone();
                    s.link = Some(url);
                    push_piece(out, text, &s);
                    i = after;
                } else {
                    push_piece(out, "<".to_string(), st);
                    i += 1;
                }
            }
            _ => {
                push_piece(out, c.to_string(), st);
                i += 1;
            }
        }
    }
}

fn push_piece(out: &mut Vec<Piece>, text: String, st: &Style) {
    if text.is_empty() {
        return;
    }
    if let Some(last) = out.last_mut() {
        if last.style == *st {
            last.text.push_str(&text);
            return;
        }
    }
    out.push(Piece {
        text,
        style: st.clone(),
    });
}

fn build(pieces: &[Piece]) -> InlineResult {
    let mut spans: Vec<TextSpan> = Vec::new();
    let mut inline: Vec<InlinePresentation> = Vec::new();
    let mut offset = 0usize;
    for piece in pieces {
        let len = piece.text.chars().count();
        if len == 0 {
            continue;
        }
        let style = inline_style(piece.style.bold, piece.style.italic);
        let link = piece.style.link.clone();
        let merge = spans.last().is_some_and(|last| {
            style_eq(&last.style, &style) && last.link_url.as_deref() == link.as_deref()
        });
        if merge {
            if let Some(last) = spans.last_mut() {
                last.text.push_str(&piece.text);
            }
        } else {
            spans.push(TextSpan {
                text: piece.text.clone(),
                style,
                link_url: link,
                correction: None,
            });
        }
        for annotation in &piece.style.annotations {
            let mut item = InlinePresentation {
                start: offset,
                end: offset + len,
                ..Default::default()
            };
            match annotation {
                Annotation::Strike => item.strike = true,
                Annotation::Highlight => item.color = Some(HIGHLIGHT_COLOR.to_string()),
                Annotation::Code => item.family = Some("monospace".to_string()),
            }
            inline.push(item);
        }
        offset += len;
    }
    InlineResult { spans, inline }
}

fn inline_style(bold: bool, italic: bool) -> InlineStyle {
    match (bold, italic) {
        (true, true) => InlineStyle::BoldItalic,
        (true, false) => InlineStyle::Bold,
        (false, true) => InlineStyle::Italic,
        (false, false) => InlineStyle::Normal,
    }
}

fn style_eq(a: &InlineStyle, b: &InlineStyle) -> bool {
    std::mem::discriminant(a) == std::mem::discriminant(b)
}

fn is_escapable(c: char) -> bool {
    c.is_ascii_punctuation()
}

fn count_run(chars: &[char], i: usize, end: usize, c: char) -> usize {
    let mut n = 0;
    while i + n < end && chars[i + n] == c {
        n += 1;
    }
    n
}

fn find_char(chars: &[char], from: usize, end: usize, target: char) -> Option<usize> {
    let mut i = from;
    while i < end {
        if chars[i] == target {
            return Some(i);
        }
        i += 1;
    }
    None
}

fn find_code_close(chars: &[char], from: usize, end: usize, run: usize) -> Option<usize> {
    let mut i = from;
    while i < end {
        if chars[i] == '`' {
            let r = count_run(chars, i, end, '`');
            if r >= run {
                return Some(i);
            }
            i += r;
        } else {
            i += 1;
        }
    }
    None
}

fn find_delim_close(chars: &[char], from: usize, end: usize, c: char, k: usize) -> Option<usize> {
    let mut i = from;
    while i < end {
        if chars[i] == c {
            let r = count_run(chars, i, end, c);
            if r >= k && i > from && !chars[i - 1].is_whitespace() {
                return Some(i);
            }
            i += r;
        } else {
            i += 1;
        }
    }
    None
}

fn find_emphasis_close(
    chars: &[char],
    from: usize,
    end: usize,
    c: char,
    k: usize,
) -> Option<usize> {
    let mut i = from;
    while i < end {
        if chars[i] == c {
            let r = count_run(chars, i, end, c);
            let valid_len = if k == 1 { r == 1 } else { r >= k };
            let valid_boundary = i > from
                && !chars[i - 1].is_whitespace()
                && (c != '_' || chars.get(i + r).is_none_or(|x| !x.is_alphanumeric()));
            if valid_len && valid_boundary {
                return Some(i);
            }
            i += r;
        } else {
            i += 1;
        }
    }
    None
}

fn can_open_underscore(chars: &[char], i: usize, end: usize) -> bool {
    let prev_ok = i == 0 || !chars[i - 1].is_alphanumeric();
    let next_ok = i + 1 < end && !chars[i + 1].is_whitespace();
    prev_ok && next_ok
}

fn find_matching_bracket(chars: &[char], start: usize, end: usize) -> Option<usize> {
    if start >= end || chars[start] != '[' {
        return None;
    }
    let mut depth = 0usize;
    let mut i = start;
    while i < end {
        match chars[i] {
            '[' => depth += 1,
            ']' => {
                depth = depth.saturating_sub(1);
                if depth == 0 {
                    return Some(i);
                }
            }
            _ => {}
        }
        i += 1;
    }
    None
}

fn find_matching_paren(chars: &[char], start: usize, end: usize) -> Option<usize> {
    if start >= end || chars[start] != '(' {
        return None;
    }
    let mut depth = 0usize;
    let mut i = start;
    while i < end {
        match chars[i] {
            '(' => depth += 1,
            ')' => {
                depth = depth.saturating_sub(1);
                if depth == 0 {
                    return Some(i);
                }
            }
            _ => {}
        }
        i += 1;
    }
    None
}

fn extract_url(raw: &str) -> String {
    let raw = raw.trim();
    if raw.is_empty() {
        return String::new();
    }
    if let Some(rest) = raw.strip_prefix('<') {
        if let Some(close) = rest.find('>') {
            return rest[..close].to_string();
        }
    }
    raw.split(char::is_whitespace)
        .next()
        .unwrap_or("")
        .trim()
        .to_string()
}

fn parse_link(
    chars: &[char],
    i: usize,
    end: usize,
    ctx: &ParseContext,
) -> Option<((usize, usize), usize, String)> {
    let close = find_matching_bracket(chars, i, end)?;
    let inner_start = i + 1;
    let inner_end = close;
    if close + 1 < end && chars[close + 1] == '(' {
        if let Some(rparen) = find_matching_paren(chars, close + 1, end) {
            let raw: String = chars[close + 2..rparen].iter().collect();
            let url = extract_url(&raw);
            if !url.is_empty() {
                return Some(((inner_start, inner_end), rparen + 1, url));
            }
        }
    }
    if close + 1 < end && chars[close + 1] == '[' {
        if let Some(rclose) = find_char(chars, close + 2, end, ']') {
            let label: String = chars[close + 2..rclose].iter().collect();
            let label = if label.trim().is_empty() {
                chars[inner_start..inner_end].iter().collect::<String>()
            } else {
                label
            };
            if let Some(url) = ctx.refs.get(&normalize_label(&label)) {
                return Some(((inner_start, inner_end), rclose + 1, url.clone()));
            }
            return None;
        }
    }
    let label: String = chars[inner_start..inner_end].iter().collect();
    let url = ctx.refs.get(&normalize_label(&label))?;
    Some(((inner_start, inner_end), close + 1, url.clone()))
}

fn parse_wikilink(chars: &[char], i: usize, end: usize) -> Option<(String, usize)> {
    let mut j = i + 2;
    while j + 1 < end {
        if chars[j] == ']' && chars[j + 1] == ']' {
            let inner: String = chars[i + 2..j].iter().collect();
            return Some((wikilink_display(&inner), j + 2));
        }
        j += 1;
    }
    None
}

fn wikilink_display(inner: &str) -> String {
    let mut parts = inner.splitn(2, '|');
    let target = parts.next().unwrap_or("").trim();
    let alias = parts.next().map(str::trim).unwrap_or("");
    if !alias.is_empty() {
        return alias.to_string();
    }
    let first = target.split('#').next().unwrap_or("").trim();
    if !first.is_empty() {
        first.to_string()
    } else {
        target.trim_start_matches('#').trim().to_string()
    }
}

fn parse_autolink(chars: &[char], i: usize, end: usize) -> Option<(String, String, usize)> {
    let mut j = i + 1;
    while j < end && chars[j] != '>' && !chars[j].is_whitespace() && chars[j] != '<' {
        j += 1;
    }
    if j >= end || chars[j] != '>' || j == i + 1 {
        return None;
    }
    let inner: String = chars[i + 1..j].iter().collect();
    let lower = inner.to_ascii_lowercase();
    if lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("ftp://")
        || lower.starts_with("mailto:")
    {
        return Some((inner.clone(), inner, j + 1));
    }
    if inner.contains('@') && !inner.contains(' ') && inner.contains('.') {
        return Some((inner.clone(), format!("mailto:{inner}"), j + 1));
    }
    None
}
