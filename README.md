# LeanShelf

> **基于 [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader) 的增强版本（Apache-2.0）**
> 上游版权归 zhongbai233 及上游贡献者所有；本仓库仅发布增量修改与配套文档，保留上游 `LICENSE` 与 `NOTICE`，不构成与上游的官方关联或背书。

LeanShelf 是一个以 Rust 为共享核心、Android 端使用 Jetpack Compose 的 EPUB 阅读器。在保留上游「Rust 核心 + 本地排版 + 不依赖 WebView」架构的基础上，重点强化了**书库分类维度（作者 / 标签 / 阅读状态 / 智能书架）**、**防误触设置控件**、**Android 跨平台构建可用性**与**性能表现**。

## 与上游的主要差异

| 类别 | 内容 |
|---|---|
| 构建 | Windows 下 Android JNI 构建修复（`gradle-daemon-jvm.properties` toolchain、`rquickjs-sys` bindgen 头文件查找）；详见 `scripts/prepare-vendor.ps1` 与 `patches/0003-rquickjs-sys-bindgen-headers.patch` |
| 设置防误触 | 字号、行距、段距、缩进、标题缩放滑块改为「仅横向拖动生效 + 步进取值 + 点击轨道无效」，消除误触 |
| 性能 | `READER_RUST_PROFILE=release-fast`（opt-level=3）可选用更快的 Rust 编译档；真机 Redmi 24069RA21C（Android 17，120Hz）12 次往返滑动 3922 帧，P50/P95/P99 = **5 / 6 / 8 ms**，janky 0.03%；打开书 PSS **150.5 MB** |
| 数据层（纯 Rust） | 全量解析 EPUB creators / contributors / publishers / subjects / 日期；作者与标签注册表 + 每书多值引用（`AuthorRef` / `TagRef`）；阅读状态、出版社、系列、出版年份；`bookTaxonomy` JNI 命令；幂等回填；拼音/`unicode-normalization` 搜索与多字段排序；引号感知的智能书架规则引擎与合法性校验 |
| 书库 UI | 状态 / 作者 / 标签 / 智能书架筛选芯片；标题 / 作者 / 标签 / 出版社 / 系列 / 年份搜索；6 种排序；书卡与列表项展示作者与标签；多选批量改状态 / 加标签 / 指定作者 |
| 管理与详情 | 标签重命名 / 合并 / 删除面板（重命名保留旧名到 `aliases`，旧书架规则继续命中）；智能书架创建 / 编辑 / 删除与条件构造器 / 规则表达式双模式；书籍详情面板编辑状态 / 作者 / 标签 / 出版社 / 系列 / 出版年份 |
| 数据格式 | 继续沿用上游 JSON 书库（`library.json`），新增字段全部 `#[serde(default)]`，旧书库零迁移；一条 `bookTaxonomy` 命令贯穿全部分类编辑并经 `library.reload()` 持久化 |

## 构建

### Android（Windows 交叉编译）

需要 JDK 21、Android SDK（platform 35 / build-tools 36 / NDK 26.1）、LLVM（含 `libclang.dll` 与 `lib/clang/<ver>/include`）、Rust Android targets 与 `cargo-ndk 4.1.2`。

```powershell
# 可选：校验/恢复 vendor/rquickjs-sys/build.rs 的本地补丁
./scripts/prepare-vendor.ps1

$env:READER_RUST_PROFILE = 'release-fast'   # 可选：更快（体积略大）
cd android
./gradlew.bat :app:assembleRelease
```

产物在 `android/app/build/outputs/apk/release/`，含 `arm64-v8a`、`armeabi-v7a`、`x86_64`。

### Rust 核心测试

```bash
cargo test -p reader_core --lib
```

> 上游 `vendor/epaint` 与本仓库保留的 `vendor/rquickjs-sys` 均为依赖源码的 vendored 副本，各自许可证与署名见 `NOTICE`；`vendor/rquickjs-sys/build.rs` 含 Windows/Android 交叉编译的本地补丁（对应 `patches/0003-rquickjs-sys-bindgen-headers.patch`）。`scripts/prepare-vendor.ps1` 可在需要时校验/恢复该补丁。

## 致谢与知识产权

- 本项目是 [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader)（版权所有 © zhongbai233 及贡献者，Apache License 2.0）的衍生作品。上游的 `LICENSE`、`NOTICE` 与上游提交历史均完整保留；所有修改文件均带有修改声明。
- 新增依赖：`pinyin`（MIT）、`unicode-normalization`（(MIT OR Apache-2.0) AND Unicode-3.0），完整许可证文本与版权署名见 `NOTICE`。
- 没有使用 GPL/AGPL 项目（Calibre、Kavita、Calibre-Web、KOReader 等）的代码，仅参考其设计思路。
- 本项目与上游作者无隶属或背书关系；上游商标与名称仅用于标明来源。

## 许可证

本项目沿用 **Apache License 2.0**，见 [LICENSE](LICENSE)；署名与第三方声明见 [NOTICE](NOTICE)。
