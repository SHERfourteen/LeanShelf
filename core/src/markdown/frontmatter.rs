//! Minimal YAML frontmatter extraction for Markdown books.
//!
//! Only `title` and `author` are needed for the native reader; other keys are
//! ignored. A malformed block (missing closing delimiter) is left in the body.

#[derive(Debug, Default)]
pub struct FrontMatter {
    pub title: Option<String>,
    pub author: Option<String>,
    /// Byte offset of the document body after the closing delimiter line.
    pub body_offset: usize,
}

pub fn parse(text: &str) -> FrontMatter {
    let mut result = FrontMatter::default();
    let mut lines = text.split_inclusive('\n');
    let Some(first) = lines.next() else {
        return result;
    };
    if first.trim() != "---" {
        return result;
    }
    let mut offset = first.len();
    let mut entries: Vec<String> = Vec::new();
    let mut closed = false;
    for line in lines {
        offset += line.len();
        let trimmed = line.trim();
        if trimmed == "---" || trimmed == "..." {
            closed = true;
            break;
        }
        entries.push(line.trim_end_matches(['\n', '\r']).to_string());
    }
    if !closed {
        return result;
    }
    result.body_offset = offset;
    parse_entries(&entries, &mut result);
    result
}

fn parse_entries(entries: &[String], out: &mut FrontMatter) {
    let mut i = 0;
    while i < entries.len() {
        let line = &entries[i];
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            i += 1;
            continue;
        }
        // Nested keys are consumed together with their parent key below.
        if line.starts_with(' ') || line.starts_with('\t') {
            i += 1;
            continue;
        }
        let Some((key, value)) = line.split_once(':') else {
            i += 1;
            continue;
        };
        let key = key.trim().to_ascii_lowercase();
        let mut value = value.trim().to_string();
        let mut list_items: Vec<String> = Vec::new();
        let mut j = i + 1;
        while j < entries.len() {
            let next = &entries[j];
            let next_trimmed = next.trim_start();
            if next_trimmed.is_empty() {
                j += 1;
                continue;
            }
            if let Some(item) = next_trimmed.strip_prefix("- ") {
                list_items.push(clean_scalar(item));
                j += 1;
            } else if next_trimmed == "-" {
                j += 1;
            } else if next.starts_with(' ') || next.starts_with('\t') {
                if value.is_empty() && list_items.is_empty() {
                    value = clean_scalar(next_trimmed);
                }
                j += 1;
            } else {
                break;
            }
        }
        match key.as_str() {
            "title" if out.title.is_none() => {
                out.title = scalar_or_list(&value, &list_items);
            }
            "author" | "authors" if out.author.is_none() => {
                out.author = scalar_or_list(&value, &list_items);
            }
            _ => {}
        }
        i = j;
    }
}

fn scalar_or_list(value: &str, list: &[String]) -> Option<String> {
    if !list.is_empty() {
        let joined = list
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(", ");
        return (!joined.is_empty()).then_some(joined);
    }
    let value = value.trim();
    if value.is_empty() {
        return None;
    }
    if value.starts_with('[') && value.ends_with(']') && value.len() >= 2 {
        let inner = &value[1..value.len() - 1];
        let joined = inner
            .split(',')
            .map(clean_scalar)
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(", ");
        return (!joined.is_empty()).then_some(joined);
    }
    let cleaned = clean_scalar(value);
    (!cleaned.is_empty()).then_some(cleaned)
}

fn clean_scalar(raw: &str) -> String {
    let value = raw.trim();
    let bytes = value.as_bytes();
    if bytes.len() >= 2 {
        let first = bytes[0];
        let last = bytes[bytes.len() - 1];
        if (first == b'"' && last == b'"') || (first == b'\'' && last == b'\'') {
            return value[1..value.len() - 1].to_string();
        }
    }
    value.to_string()
}
