use super::*;
use crate::epub::chapter::{ContentBlock, InlineStyle};
use crate::epub::native::InlinePresentation;
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};

static NEXT: AtomicUsize = AtomicUsize::new(0);

fn temp_dir() -> PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "leanshelf-md-{}-{}",
        std::process::id(),
        NEXT.fetch_add(1, Ordering::Relaxed)
    ));
    std::fs::create_dir_all(&dir).unwrap();
    dir
}

fn write_md(content: &str) -> PathBuf {
    let dir = temp_dir();
    let path = dir.join("book.md");
    std::fs::write(&path, content).unwrap();
    path
}

fn all_text(blocks: &[ContentBlock]) -> String {
    blocks.iter().map(|b| b.source_text()).collect()
}

#[test]
fn frontmatter_extracts_title_author_and_is_not_body() {
    let path =
        write_md("---\ntitle: \"My Book\"\nauthor: 张三\ntags: [a, b]\n---\n# 第一章\n\n正文\n");
    let meta = read_markdown_metadata(&path).unwrap();
    assert_eq!(meta.title, "My Book");
    assert_eq!(meta.author, "张三");
    assert_eq!(meta.tags, vec!["a", "b"]);
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.title, "My Book");
    assert_eq!(book.chapters.len(), 1);
    assert_eq!(book.chapters[0].title, "第一章");
    let text = all_text(&book.chapters[0].blocks);
    assert_eq!(text, "正文");
    assert!(!text.contains("title:"));
}

#[test]
fn frontmatter_reads_inline_tags_and_author_moc() {
    let path = write_md(
        "---\ntitle: 测试书\nauthor_moc: Kars\ntags: [现代, 同人, 岳母, \"母女\", '后宫']\nfandom: 崩坏3\n---\n# 第一章\n\n正文\n",
    );
    let meta = read_markdown_metadata(&path).unwrap();
    assert_eq!(meta.title, "测试书");
    assert_eq!(meta.author, "Kars");
    assert_eq!(meta.tags, vec!["现代", "同人", "岳母", "母女", "后宫"]);
    let wiki = write_md(
        "---\ntitle: 另一本\nauthor_moc: \"[[MOC-作者-Kars|Kars]]\"\ntags: [现代, 同人]\n---\n# 第一章\n\n正文\n",
    );
    let wiki_meta = read_markdown_metadata(&wiki).unwrap();
    assert_eq!(wiki_meta.author, "Kars");
    assert_eq!(wiki_meta.tags, vec!["现代", "同人"]);
}

#[test]
fn toc_h2_entries_point_at_their_own_block_offset() {
    let path = write_md(
        "# 第一章\n\n正文一\n\n## 小节一\n内容\n\n## 小节二\n更多\n\n# 第二章\n\n## 小节三\n结尾\n",
    );
    let book = open_markdown_book(&path).unwrap();
    for entry in book.toc.iter().filter(|e| e.level == 2) {
        let block = entry.block.expect("H2 entry must carry block offset");
        let text = book.chapters[entry.chapter_index].blocks[block].source_text();
        assert_eq!(text, entry.title);
    }
}

#[test]
fn toc_exposes_h2_subsections_under_h1_chapters() {
    let path =
        write_md("# 第一章\n\n## 小节一\n正文\n## 小节二\n更多\n# 第二章\n\n## 小节三\n结尾\n");
    let book = open_markdown_book(&path).unwrap();
    let toc: Vec<(String, usize, u8)> = book
        .toc
        .iter()
        .map(|e| (e.title.clone(), e.chapter_index, e.level))
        .collect();
    assert_eq!(
        toc,
        vec![
            ("第一章".into(), 0, 1),
            ("小节一".into(), 0, 2),
            ("小节二".into(), 0, 2),
            ("第二章".into(), 1, 1),
            ("小节三".into(), 1, 2),
        ]
    );
}

#[test]
fn h1_splits_chapters_and_builds_toc() {
    let path = write_md("# 第一章\nhello\n# 第二章\nworld\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters.len(), 2);
    assert_eq!(book.chapters[0].title, "第一章");
    assert_eq!(book.chapters[1].title, "第二章");
    assert_eq!(all_text(&book.chapters[0].blocks), "hello");
    assert_eq!(all_text(&book.chapters[1].blocks), "world");
    assert_eq!(book.toc.len(), 2);
    assert_eq!(book.toc[0].chapter_index, 0);
    assert_eq!(book.toc[1].chapter_index, 1);
    let lengths: Vec<usize> = book
        .chapters
        .iter()
        .map(|c| c.blocks.iter().map(|b| b.scalar_len()).sum::<usize>())
        .collect();
    assert_eq!(lengths, vec![5, 5]);
}

#[test]
fn h2_splits_chapters_when_no_h1() {
    let path = write_md("## 甲\na\n## 乙\nb\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters.len(), 2);
    assert_eq!(book.chapters[0].title, "甲");
    assert_eq!(book.chapters[1].title, "乙");
}

#[test]
fn single_chapter_without_headings_uses_file_stem() {
    let path = write_md("hello\nworld\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters.len(), 1);
    assert_eq!(book.chapters[0].title, "book");
    assert_eq!(all_text(&book.chapters[0].blocks), "hello world");
}

#[test]
fn subheadings_map_to_levels_three_to_six() {
    let path = write_md("# 章\n## 节\n### 小节\ntext\n");
    let book = open_markdown_book(&path).unwrap();
    let blocks = &book.chapters[0].blocks;
    assert!(matches!(&blocks[0], ContentBlock::Heading { level: 3, .. }));
    assert!(matches!(&blocks[1], ContentBlock::Heading { level: 4, .. }));
    assert_eq!(blocks[0].source_text(), "节");
    assert_eq!(blocks[1].source_text(), "小节");
}

#[test]
fn setext_heading_splits_chapter() {
    let path = write_md("Title\n=====\nbody\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters.len(), 1);
    assert_eq!(book.chapters[0].title, "Title");
    assert_eq!(all_text(&book.chapters[0].blocks), "body");
}

#[test]
fn inline_styles_and_annotations() {
    let path = write_md(
        "# T\n**bold** *italic* ***both*** ~~del~~ ==hi== `code` [link](https://example.com)\n",
    );
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph {
        spans,
        native_style,
        ..
    } = &book.chapters[0].blocks[0]
    else {
        panic!("expected paragraph");
    };
    let source: String = spans.iter().map(|s| s.text.as_str()).collect();
    assert_eq!(source, "bold italic both del hi code link");
    assert!(spans
        .iter()
        .any(|s| s.text == "bold" && matches!(&s.style, InlineStyle::Bold)));
    assert!(spans
        .iter()
        .any(|s| s.text == "italic" && matches!(&s.style, InlineStyle::Italic)));
    assert!(spans
        .iter()
        .any(|s| s.text == "both" && matches!(&s.style, InlineStyle::BoldItalic)));
    assert!(spans
        .iter()
        .any(|s| s.text == "link" && s.link_url.as_deref() == Some("https://example.com")));
    let chars: Vec<char> = source.chars().collect();
    let slice =
        |item: &InlinePresentation| -> String { chars[item.start..item.end].iter().collect() };
    let strike = native_style
        .inline
        .iter()
        .find(|i| i.strike)
        .expect("strike");
    assert_eq!(slice(strike), "del");
    let highlight = native_style
        .inline
        .iter()
        .find(|i| i.color.as_deref() == Some("#B26A00"))
        .expect("highlight");
    assert_eq!(slice(highlight), "hi");
    let code = native_style
        .inline
        .iter()
        .find(|i| i.family.as_deref() == Some("monospace"))
        .expect("code");
    assert_eq!(slice(code), "code");
}

#[test]
fn nested_and_task_and_ordered_lists() {
    let path = write_md("- a\n  - b\n- c\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected list paragraph");
    };
    let list = &native_style.list;
    assert_eq!(list.len(), 3);
    let texts: Vec<&str> = list.iter().map(|l| l.text.as_str()).collect();
    assert_eq!(texts, vec!["a", "b", "c"]);
    let depths: Vec<usize> = list.iter().map(|l| l.depth).collect();
    assert_eq!(depths, vec![1, 2, 1]);
    assert!(list.iter().all(|l| l.marker == "•"));

    let path = write_md("- [ ] todo\n- [x] done\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected task list");
    };
    let markers: Vec<&str> = native_style
        .list
        .iter()
        .map(|l| l.marker.as_str())
        .collect();
    assert_eq!(markers, vec!["☐", "☑"]);
    let texts: Vec<&str> = native_style.list.iter().map(|l| l.text.as_str()).collect();
    assert_eq!(texts, vec!["todo", "done"]);

    let path = write_md("1. one\n2. two\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected ordered list");
    };
    let markers: Vec<&str> = native_style
        .list
        .iter()
        .map(|l| l.marker.as_str())
        .collect();
    assert_eq!(markers, vec!["1.", "2."]);
}

#[test]
fn gfm_table_is_rendered_as_table_style() {
    let path = write_md("| A | B |\n| --- | :---: |\n| 1 | 2 |\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected table paragraph");
    };
    let table = native_style.table.as_ref().expect("table");
    assert_eq!(table.columns, 2);
    assert_eq!(table.cells.len(), 4);
    assert_eq!(table.cells[0].text, "A");
    assert!(table.cells[0].header);
    assert_eq!(table.cells[1].text, "B");
    assert_eq!(table.cells[1].align.as_deref(), Some("center"));
    assert_eq!(table.cells[2].text, "1");
    assert!(!table.cells[2].header);
    assert_eq!(table.cells[3].text, "2");
    assert_eq!(table.cells[3].align.as_deref(), Some("center"));
}

#[test]
fn fenced_and_indented_code_blocks_use_pre_style() {
    let path = write_md("```rust\nfn main() {}\n  x\n```\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected code paragraph");
    };
    assert!(native_style.pre);
    assert_eq!(native_style.family.as_deref(), Some("monospace"));
    assert_eq!(
        book.chapters[0].blocks[0].source_text(),
        "fn main() {}\n  x"
    );

    let path = write_md("    a\n    b\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected indented code");
    };
    assert!(native_style.pre);
    assert_eq!(book.chapters[0].blocks[0].source_text(), "a\nb");
}

#[test]
fn quote_and_callout_render_with_quote_style() {
    let path = write_md("> hello\n> world\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected quote paragraph");
    };
    assert!(native_style.quote);
    assert_eq!(book.chapters[0].blocks[0].source_text(), "hello world");

    let path = write_md("> [!warning]- Title\n> body\n");
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph {
        native_style,
        spans,
        ..
    } = &book.chapters[0].blocks[0]
    else {
        panic!("expected callout title");
    };
    assert!(native_style.quote);
    assert_eq!(spans.len(), 1);
    assert_eq!(spans[0].text, "Title");
    assert!(matches!(&spans[0].style, InlineStyle::Bold));
    assert!(native_style.bold);
    assert_eq!(native_style.callout.as_deref(), Some("warning"));
    let ContentBlock::Paragraph { native_style, .. } = &book.chapters[0].blocks[1] else {
        panic!("expected callout body");
    };
    assert!(native_style.quote);
    assert_eq!(book.chapters[0].blocks[1].source_text(), "body");
    assert_eq!(native_style.callout.as_deref(), Some("warning"));

    let path = write_md("#### 四级标题\n\n> 普通引用\n> > [!tip] 提示\n> > 内层正文\n");
    let book = open_markdown_book(&path).unwrap();
    let blocks = &book.chapters[0].blocks;
    let ContentBlock::Heading { native_style, .. } = &blocks[0] else {
        panic!("expected heading");
    };
    assert_eq!(native_style.align.as_deref(), Some("left"));
    assert_eq!(native_style.size, Some(1.12));
    let texts: Vec<String> = blocks.iter().map(|b| b.source_text().to_string()).collect();
    assert_eq!(texts[1], "普通引用");
    assert_eq!(texts[2], "提示");
    assert_eq!(texts[3], "内层正文");
    let ContentBlock::Paragraph { native_style, .. } = &blocks[2] else {
        panic!("expected nested callout title");
    };
    assert_eq!(native_style.callout.as_deref(), Some("tip"));
    let ContentBlock::Paragraph {
        native_style: body_style,
        ..
    } = &blocks[3]
    else {
        panic!("expected nested callout body");
    };
    assert_eq!(body_style.callout.as_deref(), Some("tip"));
}

#[test]
fn callout_after_quote_with_blank_line_keeps_header_and_kind() {
    let path = write_md("> 普通引用\n\n> [!note] 提示\n> 正文内容\n\n> [!warning]\n> 警告正文\n");
    let book = open_markdown_book(&path).unwrap();
    let blocks = &book.chapters[0].blocks;
    let texts: Vec<String> = blocks.iter().map(|b| b.source_text().to_string()).collect();
    assert_eq!(
        texts,
        vec!["普通引用", "提示", "正文内容", "Warning", "警告正文"]
    );
    assert!(blocks.iter().all(|b| !b.source_text().contains("[!")));
    let kinds: Vec<String> = blocks
        .iter()
        .filter_map(|b| b.native_style().callout)
        .collect();
    assert_eq!(kinds, vec!["note", "note", "warning", "warning"]);
}

#[test]
fn wikilinks_render_display_text() {
    let path = write_md(
        "[[Target]] and [[Target|Alias]] and [[Page#Heading|Show]] and [[Page#Heading]]\n",
    );
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(
        book.chapters[0].blocks[0].source_text(),
        "Target and Alias and Show and Page"
    );
}

#[test]
fn footnotes_become_references_and_end_section() {
    let path = write_md("Text[^1] more[^b].\n\n[^1]: First note\n[^b]: Second note\n");
    let book = open_markdown_book(&path).unwrap();
    let blocks = &book.chapters[0].blocks;
    assert_eq!(blocks[0].source_text(), "Text[1] more[2].");
    let ContentBlock::Paragraph { spans, .. } = &blocks[0] else {
        panic!("expected reference paragraph");
    };
    assert!(spans
        .iter()
        .any(|s| s.text == "[1]" && s.link_url.as_deref() == Some("reader-anchor:0:0")));
    assert!(matches!(&blocks[1], ContentBlock::Heading { level: 4, .. }));
    assert_eq!(blocks[1].source_text(), "注释");
    assert_eq!(blocks[2].source_text(), "[1] First note\n[2] Second note");
    let ContentBlock::Paragraph { spans, .. } = &blocks[2] else {
        panic!("expected footnote definitions");
    };
    assert!(spans
        .iter()
        .any(|s| s.text == "[1] " && s.link_url.as_deref() == Some("reader-anchor:0:0")));
}

#[test]
fn footnotes_stay_in_their_own_chapter_with_backlinks() {
    let path = write_md("# 第一章\n\n第一章引用[^a]。\n\n# 第二章\n\n第二章引用[^b]。\n\n[^a]: 第一章注释\n[^b]: 第二章注释\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters.len(), 2);
    let first = &book.chapters[0].blocks;
    let second = &book.chapters[1].blocks;
    assert_eq!(first[0].source_text(), "第一章引用[1]。");
    assert_eq!(first[1].source_text(), "注释");
    assert_eq!(first[2].source_text(), "[1] 第一章注释");
    assert_eq!(second[0].source_text(), "第二章引用[2]。");
    assert_eq!(second[1].source_text(), "注释");
    assert_eq!(second[2].source_text(), "[2] 第二章注释");
    let ContentBlock::Paragraph { spans, .. } = &second[2] else {
        panic!("expected chapter 2 footnote");
    };
    assert!(spans
        .iter()
        .any(|s| s.text == "[2] " && s.link_url.as_deref() == Some("reader-anchor:1:0")));
}

#[test]
fn comments_are_removed() {
    let path = write_md("a %%hidden%% b\n<!-- html comment -->\nc\n");
    let book = open_markdown_book(&path).unwrap();
    let text = all_text(&book.chapters[0].blocks);
    assert!(!text.contains("hidden"));
    assert!(!text.contains("html comment"));
    assert_eq!(book.chapters[0].blocks[0].source_text(), "a  b");
    assert_eq!(book.chapters[0].blocks[1].source_text(), "c");

    let path = write_md("start %%hidden\nstill%% end\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters[0].blocks[0].source_text(), "start end");
}

#[test]
fn empty_document_returns_md_empty() {
    let path = write_md("");
    assert!(open_markdown_book(&path).unwrap_err().contains("MD_EMPTY"));
    let path = write_md("   \n\n");
    assert!(open_markdown_book(&path).unwrap_err().contains("MD_EMPTY"));
    let path = write_md("---\ntitle: x\n---\n");
    assert!(open_markdown_book(&path).unwrap_err().contains("MD_EMPTY"));
}

#[test]
fn error_keys_map_to_client_copy() {
    assert_eq!(error_key("MD_TOO_LARGE"), Some("md.error_size"));
    assert_eq!(error_key("MD_EMPTY"), Some("md.error_empty"));
    assert_eq!(error_key("MD_ENCODING_FAILED"), Some("md.error_encoding"));
    assert_eq!(error_key("MD_PARSE_FAILED: boom"), Some("md.error_parse"));
    assert_eq!(error_key("something else"), None);
}

#[test]
fn malformed_frontmatter_is_treated_as_body() {
    let path = write_md("---\ntitle: x\nno closing\n");
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.title, "book");
    assert!(matches!(
        &book.chapters[0].blocks[0],
        ContentBlock::Separator
    ));
    assert!(all_text(&book.chapters[0].blocks).contains("title: x"));
}

#[test]
fn images_embed_when_present_else_placeholder() {
    let dir = temp_dir();
    std::fs::write(dir.join("pic.png"), [1u8, 2, 3]).unwrap();
    let path = dir.join("book.md");
    std::fs::write(&path, "![alt](pic.png)\n").unwrap();
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Image { data, alt, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected image");
    };
    assert_eq!(data.as_slice(), &[1u8, 2, 3]);
    assert_eq!(alt.as_deref(), Some("alt"));

    std::fs::write(&path, "![missing](nope.png)\n").unwrap();
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters[0].blocks[0].source_text(), "[图片: missing]");

    std::fs::write(&path, "![[pic.png]]\n").unwrap();
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Image { alt, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected embed image");
    };
    assert_eq!(alt.as_deref(), Some("pic.png"));

    std::fs::write(&path, "![[note]]\n").unwrap();
    let book = open_markdown_book(&path).unwrap();
    assert_eq!(book.chapters[0].blocks[0].source_text(), "[嵌入: note]");
}

#[test]
fn reference_links_and_autolinks() {
    let path = write_md(
        "[text][ref] and [ref] and <https://auto.example> and [inl](https://x.y)\n\n[ref]: https://ref.example\n",
    );
    let book = open_markdown_book(&path).unwrap();
    let ContentBlock::Paragraph { spans, .. } = &book.chapters[0].blocks[0] else {
        panic!("expected paragraph");
    };
    let source: String = spans.iter().map(|s| s.text.as_str()).collect();
    assert_eq!(source, "text and ref and https://auto.example and inl");
    let link = |text: &str| -> Option<String> {
        spans
            .iter()
            .find(|s| s.text == text)
            .and_then(|s| s.link_url.clone())
    };
    assert_eq!(link("text").as_deref(), Some("https://ref.example"));
    assert_eq!(link("ref").as_deref(), Some("https://ref.example"));
    assert_eq!(
        link("https://auto.example").as_deref(),
        Some("https://auto.example")
    );
    assert_eq!(link("inl").as_deref(), Some("https://x.y"));
}

#[test]
fn math_degrades_to_monospace() {
    let path = write_md("inline $x^2$ here\n\n$$\na+b\n$$\n");
    let book = open_markdown_book(&path).unwrap();
    let blocks = &book.chapters[0].blocks;
    let ContentBlock::Paragraph {
        spans,
        native_style,
        ..
    } = &blocks[0]
    else {
        panic!("expected paragraph");
    };
    let source: String = spans.iter().map(|s| s.text.as_str()).collect();
    assert_eq!(source, "inline x^2 here");
    let chars: Vec<char> = source.chars().collect();
    let code = native_style
        .inline
        .iter()
        .find(|i| i.family.as_deref() == Some("monospace"))
        .expect("math code");
    assert_eq!(
        chars[code.start..code.end].iter().collect::<String>(),
        "x^2"
    );
    let ContentBlock::Paragraph { native_style, .. } = &blocks[1] else {
        panic!("expected block math");
    };
    assert!(native_style.pre);
    assert_eq!(blocks[1].source_text(), "a+b");
}
