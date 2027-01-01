# 贡献指南 / Contributing (LeanShelf)

[简体中文](#简体中文) · [English](#english)

## 简体中文

本仓库是 **LeanShelf**（Android 端衍生作品，上游为 [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader)）。LeanShelf 自身的缺陷、功能建议请提交到 **本仓库 Issue**：
`https://github.com/SHERfourteen/LeanShelf/issues`
（不要为 LeanShelf 特有的界面或分类问题去上游提 Issue；如果是共享 Rust 核心的上游通用 bug，也欢迎同时向上游反馈并注明来源。）

提交前请脱敏日志与截图（遮盖令牌、配对码与私人路径），涉及崩溃/安装问题时注明 LeanShelf 版本号、Android 版本、APK 来源 Release 标签与 CPU ABI。

### 提交前本地必跑检查（与 CI 一致）

1. **版本与词条一致性**
   ```bash
   python3 scripts/bump-version.py --check
   python3 scripts/check-i18n.py
   python3 scripts/check-font-catalog.py
   ```
   新增 UI 文案必须同时添加键到 `core/src/i18n/en.json` 和 `zh_cn.json`，并在代码中通过 `I18n.t("...")` 直接引用；不要改 `LICENSE` 或删减 `NOTICE` 中的上游署名与第三方许可。

2. **Rust 格式、静态检查与测试**
   ```bash
   cargo fmt --all -- --check
   cargo clippy --locked --workspace --all-targets --all-features -- -D warnings
   cargo test --locked -p reader_core --all-features --lib
   ```
   （完整 CI 还会运行 `cargo test --locked --workspace --all-features`，合并共享数据结构或规则语法变更时请在本地一并跑全量测试。）

3. **Android 检查**（在 `android/` 目录下）
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintVitalRelease -x cargoBuild --stacktrace
   ./gradlew :app:assembleRelease
   ```
   - 默认 `applicationId` 已经是 `com.leanshelf.reader`，**不要**再靠 `-PREADER_DIAGNOSTIC_APPLICATION_ID` 去改正式包名；该参数仅允许压测/仪器测试脚本指定 `local.reader.*` 隔离 ID。
   - 新增/修改源文件若基于上游代码，请保留或添加文件头声明：`// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements`。

### 版本与 Release 发布

1. 用 `python3 scripts/bump-version.py minor`（或 `major` / `patch` / 显式 `X.Y.Z`）统一升级 Cargo、Android `gradle.properties` 与 Xcode 工程版本号，提交到 `main`。
2. 确保该提交在 GitHub Actions 上 **CI 工作流全部通过（绿色）**，且本地已用发布包（或由 CI 构建的正式包）在设备/模拟器验证过。
3. 创建与版本严格一致的标签 `vX.Y.Z`（先本地运行 `python3 scripts/bump-version.py --check --tag vX.Y.Z` 验证）并推送标签。
4. `release.yml` 会自动完成版本校验、使用 GitHub Secrets 中的正式签名密钥构建 APK、强制检查非 debug 签名，并发布带 `SHA256SUMS.txt` 与 `SIGNING-CERT.txt` 的 `LeanShelf vX.Y.Z` GitHub Release。**不要手工上传未校验的本地 APK 替代 CI 产物。**

签名密钥库由维护者离线保管（本机备份在仓库目录之外），绝不提交进 Git 仓库；若密钥遗失需更换签名，必须在新 Release 说明中明确提示老用户签名不兼容与数据备份步骤。

---

## English

LeanShelf is an Android-focused derivative of RustEpubReader. Please file LeanShelf issues at **`https://github.com/SHERfourteen/LeanShelf/issues`** rather than upstream's issue tracker.

Before opening a PR or pushing to `main`, run the same checks CI runs:
- `python3 scripts/bump-version.py --check` and `python3 scripts/check-i18n.py` (add new string keys to both `core/src/i18n/en.json` and `zh_cn.json`)
- `cargo fmt --all -- --check`
- `cargo clippy --locked --workspace --all-targets --all-features -- -D warnings`
- `cargo test --locked -p reader_core --all-features --lib` (CI also runs full `--workspace` tests)
- In `android/`: `./gradlew :app:testDebugUnitTest :app:lintVitalRelease -x cargoBuild` and `./gradlew :app:assembleRelease`.

Default `applicationId` is `com.leanshelf.reader` (no `-P` flag needed). Keep `LICENSE` intact and retain upstream attribution and `NOTICE` (bundled in APK assets and shown in About). Releases are produced by GitHub Actions from tags `vX.Y.Z` created with `scripts/bump-version.py` after CI is green, signed with a non-debug release key from Actions Secrets.
