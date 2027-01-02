# LeanShelf

[简体中文](README.md) · [Releases](https://github.com/SHERfourteen/LeanShelf/releases) · [Issues](https://github.com/SHERfourteen/LeanShelf/issues)

![CI](https://github.com/SHERfourteen/LeanShelf/actions/workflows/ci.yml/badge.svg)

LeanShelf is an **Android derivative of [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader)** (Apache License 2.0), combining a shared Rust core with a Jetpack Compose Android UI. It is a personal-customization fork, not an official release of the upstream project. Upstream copyright notices, `LICENSE` and `NOTICE` are retained; both files are also bundled inside the APK under `assets/legal/` and viewable in-app on the About screen.

## Package ID and coexistence

- Default `applicationId` in source is **`com.leanshelf.reader`** (`android/app/build.gradle.kts`). Running `./gradlew :app:assembleRelease` with **no extra `-P` flags** produces this exact package ID.
- It can be installed alongside upstream's official `com.zhongbai233.epub.reader`; each app keeps its own private data directory. Note that LAN discovery still uses the upstream Bonjour service name `_epubreader._tcp` and share links use the upstream URI scheme, so avoid running LAN sync between the two apps simultaneously against the same remote if you do not want cross-app visibility.
- `-PREADER_DIAGNOSTIC_APPLICATION_ID=local.reader.*` exists only for isolated benchmark/instrumentation scripts, never for production releases.

## What LeanShelf changes (current behavior)

- **Scroll-only reading**: vertical continuous scrolling is the only Android reading mode. Pagination, page-curl (`pagecurl`) and forced-single-column settings were removed.
- **Single-tap bottom horizontal floating panel**: tapping anywhere on the page toggles a semi-transparent rounded panel at bottom center with margins on all three sides (auto-hides after ~4s). It shows chapter position, true character-position progress and a progress bar, with four actions: day/night toggle, bookmarks, Settings (opens Themes & Settings in one tap), and More (sync progress, search in book, stats, corrections). The top reader bar and its X button do not appear; system left-edge back exits to the shelf.
- **Customizable TOC edge for left-/right-handed use**: choose Left (left hand, default) or Right (right hand) in Settings. Swiping inward horizontally from anywhere in the reading page (outside the outermost system back-gesture strip, `max(WindowInsets.systemGestures, 24dp)`) opens the TOC drawer from that side; swiping back closes it, and drawer text and body layout remain LTR. Vertical scrolling and text selection take priority, and no visual line is drawn on screen edges.
- **Progress and symmetric battery icon**: real character-position overall progress is shown at bottom right (when immersive status is enabled) and inside the bottom panel; each TOC chapter row displays its own progress percentage. The battery glyph at bottom left is a fully symmetric rounded rectangle (0.22H corner radius, no protruding caps/nubs) with a left-to-right solid fill and a centered percentage numeral (no % sign) in monochrome ink; the bottom-left status badge and bottom-right percentage hide automatically while the bottom panel or TOC drawer is open to avoid overlapping text.
- **In-app update checker** checks this repository (`SHERfourteen/LeanShelf`) Releases for LeanShelf APK assets, never upstream releases or upstream private CDN mirrors.
- **Removed Android features**: TTS narration (UI, control bar, settings sheet and engine code) and the floating reader overlay (including the `SYSTEM_ALERT_WINDOW` permission) are removed.
- **Clean library home and generated covers**: borderless single-row top bar, collapsible filter bottom sheet (0–1 filter rows on the home page), no bottom floating navigation bar, compact Continue reading row (toggleable), and cover-less books rendered directly in Compose with title text and deterministic palette colors (zero Bitmap decoding, disk cache or cover-cache bytes).
- **Open EPUB from other apps**: `ACTION_VIEW` Intents (`content://` / `file://`, `application/epub+zip` or `.epub` extension) import the EPUB through the same SAF importer into private app storage and open it for reading; handled on both cold start and `onNewIntent` without duplicating on configuration changes.
- **Library taxonomy**: author/tag registries, status, publisher/series/year editing, batch editing, tag manager and smart shelves. Both rename and merge preserve old tag and author names in `aliases`; author lookup during import and author create/rename also match names and aliases case-insensitively so re-importing a merged old author name never recreates a duplicate. Search applies Unicode NFKC normalization + case-insensitive substring matching (pinyin is used for sort keys, not pinyin search). Sort keys are precomputed before sorting, and metadata backfill is targeted by book IDs with a persisted `taxonomy_backfilled` flag separating "never backfilled" from "manually cleared": each book is backfilled at most once and never re-reads its config file afterwards, and manually cleared authors/tags stay cleared on subsequent book opens.

### Smart shelf rule syntax and limits
Flat `field=value` terms joined by `AND` and `OR` (`AND` binds tighter than OR). Quote values with `"` or `'` to include spaces or literal `AND`/`OR`. `tag` matches exact ID/name/alias (case-insensitive); `author`, `series` and `publisher` match substrings; `status` matches status; `year` matches equality; `format` is fixed to `epub`. **Not supported yet**: parentheses, `NOT`, numeric inequalities (such as `year>2015`).

## Build and test

Requirements: JDK 21, Android SDK (platform 35, build-tools 36.0.0, NDK 26.1.10909125), LLVM with libclang headers, Rust with Android targets and `cargo-ndk 4.1.2`.

```bash
cd android
# Default package is com.leanshelf.reader; local builds without keystore env vars use debug signing
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest :app:lintVitalRelease -x cargoBuild --stacktrace
```

Rust and translation checks (matching CI):

```bash
cargo fmt --all -- --check
cargo clippy --locked --workspace --all-targets --all-features -- -D warnings
cargo test --locked -p reader_core --all-features --lib
python3 scripts/check-i18n.py
```

## Releases and signing

Official releases of this repository are built by GitHub Actions (`release.yml`) from `vX.Y.Z` tags that match all app version files (`scripts/bump-version.py --check --tag`). CI signs with a release keystore from GitHub Secrets and **refuses to publish** an APK that is unsigned, signed with `CN=Android Debug`, or missing `CN=LeanShelf`. Each release includes three per-ABI APKs plus `SHA256SUMS.txt` and `SIGNING-CERT.txt` for checksum and signer verification.

Upgrade note: early `v2.1.1-lean-shelf.*` test APKs were debug-signed. Android does not allow an in-place signature change, so upgrading from those debug-signed test builds requires backing up any needed files and uninstalling the old test package first (emulator test installs can simply be uninstalled and reinstalled).

## License and attribution

Licensed under **Apache License 2.0** (see [LICENSE](LICENSE) and [NOTICE](NOTICE)). Derived from RustEpubReader by zhongbai2333 and contributors. Not affiliated with or endorsed by the upstream author.
