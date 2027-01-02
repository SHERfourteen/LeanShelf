# LeanShelf

![CI](https://github.com/SHERfourteen/LeanShelf/actions/workflows/ci.yml/badge.svg)

[English README](README.en.md) · [Releases](https://github.com/SHERfourteen/LeanShelf/releases) · [提交 Issue](https://github.com/SHERfourteen/LeanShelf/issues)

> **LeanShelf 是 [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader) 的 Android 衍生作品（Apache License 2.0）**
> 上游版权归 zhongbai2333 及上游贡献者所有。本仓库保留上游 `LICENSE` 与 `NOTICE` 全文，并在 APK 的 `assets/legal/` 内置二者、在「关于」页提供全文查看。本项目与上游作者无隶属或官方背书关系。

LeanShelf 是一款以 Rust 为共享核心、Android 端使用 Jetpack Compose 的 EPUB 阅读器，面向**个人本地化阅读体验定制**：以纵向连续滚动为唯一阅读方式，强化作者/标签/智能书架书库管理、左右利手自适应目录手势与简洁沉浸界面。

## 默认包名与并存说明

- 源码默认 `applicationId` 就是 **`com.leanshelf.reader`**（`android/app/build.gradle.kts`），与上游官方版 `com.zhongbai233.epub.reader` **可并存安装，各自应用私有目录与书架数据互不影响**。
- 无需任何 `-P` 参数即可通过 `./gradlew :app:assembleRelease` 复现同样的包名。`-PREADER_DIAGNOSTIC_APPLICATION_ID=local.reader.*` 仅供压测/仪器测试脚本临时指定隔离包名，不用于正式发版。
- 共享协议提醒：局域网互传发现仍使用上游 Bonjour 服务名 `_epubreader._tcp`，书籍分享链接 scheme 也沿用上游；若与官方版同时开启局域网互传或同步到同一个远端仓库，需自行留意设备选择/冲突。应用私有存储本身相互隔离。

## 当前实际功能（以此为准）

### 阅读界面与手势
- **仅纵向连续滚动**：只保留上下滚动翻页方式，跨章连续衔接；分页器、卷页模块（`pagecurl`）、翻页方式设置项与强制单栏开关均已从 Android 端删除。
- **单击呼出底部横向悬浮面板**：单击正文任意区域一次直接呼出正下方圆角半透明面板（默认隐藏，约 4 秒无操作自动隐藏，点击面板外收起）。面板不与屏幕左、右、底三侧接触；内容为一行章节比+整体阅读百分比+细进度条，以及横向 4 项入口：显示（二级菜单：日/夜一键切换、主题与设置合并页含外观/字体/排版/语言/布局策略/沉浸式状态/重置）、查找（一键书内搜索）、标注（二级菜单：批注/高亮、纠错/勘误）、同步（一键同步阅读进度）；书签与目录抽屉仅由阅读页任意位置横滑呼出，不再设顶部下拉或回弹加书签手势，避免入口重复。呼出时不显示顶部阅读栏，左上角无 X 退出按钮；左边缘系统返回手势正常退出回书库。
- **左右利手可自定义目录手势**：设置主面板提供「目录手势呼出位置」二选一：左侧（左利手，默认）或右侧（右利手），持久化保存。在阅读正文任意位置横滑（横向行程约 48dp 以上）即可按方向呼出对应侧边栏：默认右滑呼出左侧目录抽屉、左滑呼出右侧书签抽屉；选择「右侧（右利手）」时两侧镜像互换；抽屉从各自一侧弹出，反向横滑关闭，目录与正文排版方向保持 LTR。纵向滚动优先、文字选择与划词菜单激活时不触发，页面无任何可见提示线。
- **阅读进度与状态栏**：按当前阅读块/字符位置计算真实整体进度（而非简单章序号比例），显示在右下角（与沉浸式状态一起常显，可在设置关闭）和底部面板顶部；目录抽屉每一章右侧显示该章进度百分比（当前章实时进度、之前章节 100%、后续章节 0%）。左下角电量图标为无凸出端帽、完全对称的圆角矩形（0.22 倍高小圆角），内部按电量从左往右实心填充并居中显示不带 % 的电量数字，沿用原单色配色；底部面板展开或目录抽屉覆盖时左下状态行与右下百分比自动隐藏，避免叠字。

### 应用内更新检查
启动时的版本检查指向本仓库 `SHERfourteen/LeanShelf` 的 GitHub Releases（不查询上游版本、不使用上游私有加速域名）；仅在本仓库存在正式非草稿非预发布的新版本时提示，下载链接直接指向本仓库 Release 中对应设备 ABI 的 APK。

### 已移除的功能（LeanShelf 主动裁剪）
为避免冗余与减小维护面，Android 端已移除：**TTS 语音播放**（含面板按钮、TTS 控制条、语音设置页、Edge TTS 引擎与播放管理代码）、**悬浮阅读小窗**（含语音字幕模式与 `SYSTEM_ALERT_WINDOW` 权限，AndroidManifest 不再声明该权限）。桌面端与 iOS 上游原有同名功能不在本次 Android 裁剪范围内。

### 外部文件打开
- 在 Android 系统文件管理器中点击 `.epub` 文件并选择「用 LeanShelf 打开」（`ACTION_VIEW`，支持 `content://` / `file://`、mime `application/epub+zip` 或 `.epub` 后缀），会把该文件以现有导入流程复制到应用私有书库并自动打开阅读；冷启动与已运行时的新 Intent 均处理，重复配置重建不会重复导入。

### 书库分类与搜索
- **顶栏 / 底栏职责线**：顶栏只放**书库级全局操作**（搜索、导入、更多菜单：接收/管理/排序/标签/书架/同步/统计/设置），底部**不设悬浮导航条**，把整屏留给书封与内容；单击阅读后出现的底栏才放**阅读时操作**（显示/查找/标注/同步 4 键，2 个一键直达 + 2 个两项菜单，书签与目录走侧滑）。两处职责互不交叉，避免重复入口与认知负担。
- **简约主页与书名封面**：书库主页为单行顶栏与 0–1 行筛选摘要，状态/分类/作者/标签/智能书架集中在筛选底部弹层中；继续阅读为可关闭的单行轻量横条；无封面书籍直接用书名与作者按固定配色渲染纯矢量书封（零图片解码、零缓存字节、零磁盘写入）。
- **元数据与编辑**：多值作者/标签注册表、阅读状态（未读/在读/读完）、出版社、系列、出版年份；书籍详情编辑、多选批量改状态/加标签/指定作者；标签管理面板（创建、重命名、合并、删除）与智能书架（条件构造器或规则表达式）。
- **别名兼容规则**：标签与作者均支持 `aliases`。重命名、合并标签或合并作者时会把旧名称与旧别名合并进目标项的 `aliases`（去重）；规则中的 `tag=` 与 `author=` 都会匹配别名，作者入库（`ensure_author`）、手动新建/重命名作者时也按大小写不敏感匹配名称与别名，因此合并后重新导入旧名 EPUB 或手动指定旧笔名都不会再分裂出重复作者（已有单元测试覆盖）。
- **搜索与排序**：搜索对查询与书名、出版社、系列、作者名/别名、标签名统一做 **Unicode NFKC 归一化 + 小写化子串匹配**（全角/半角字符可互相命中）；**拼音仅用于标题/作者排序键，不提供拼音全拼搜索**。排序支持标题拼音、最近打开、作者、出版社、年份、阅读状态，排序键在排序前预计算，避免比较器中重复计算拼音。
- **回填与持久化**：回填仅填充空缺的作者/标签/出版社/出版年份（不覆盖人工修改），并用 `taxonomy_backfilled` 持久化标记显式区分「未回填」与「用户手动清空」：每本书只自动回填一次并打标，之后不再重复读取单书配置文件；手动编辑作者/标签同样置位，用户主动清空的作者与标签在下次开书时不会被 EPUB 元数据悄悄复活。导入后仅对未打标的书传入 `ids` 定向回填，打开单本书也只对该书 ID 定向回填，且仅在书名或回填信息变化时刷新缓存。所有新增字段 `#[serde(default)]`，沿用上游 `library.json` 格式，旧书库零迁移。

### 智能书架规则语法与边界（如实说明）
- 基本形式为空白分隔的 `field=value` 词项，支持与 `AND`、`OR` 逻辑运算（`AND` 优先级高于 `OR`），形成扁平的 DNF 表达式。
- 值可用英文双引号或单引号包裹以包含空格、`AND`/`OR` 字面词（如 `tag="科幻 AND 奇幻"`）。
- 字段与匹配语义：`tag` 精确匹配标签 ID/名称/别名（不区分大小写）；`author` 子串匹配作者名称/别名或拼音 `sort_key`；`series`、`publisher` 子串匹配；`status` 状态匹配；`year` 四位年份等值匹配；`format` 当前固定为 `epub`。
- **暂不支持**：括号分组、`NOT` 取反、数值不等式（如 `year>2015`）；`tag` 精确匹配与其余文本字段子串匹配的语义差异请注意（条件构造器面板生成规则时会自动处理）。

## 构建（可复现）

### 环境要求
JDK 21、Android SDK（platform 35、build-tools 36.0.0、NDK `26.1.10909125`）、LLVM（含 `libclang.dll` 与对应头文件目录，设置 `LIBCLANG_PATH`）、Rust（含 Android targets 与 `cargo-ndk 4.1.2`）。

### Android 构建
Windows 交叉编译如需校验 `vendor/rquickjs-sys` 头文件补丁，可先运行 `./scripts/prepare-vendor.ps1`（对应 `patches/0003-rquickjs-sys-bindgen-headers.patch`）。

```powershell
cd android
# 不传任何包名参数：默认构建出的就是 com.leanshelf.reader
./gradlew.bat :app:assembleRelease
```
产物位于 `android/app/build/outputs/apk/release/`（`arm64-v8a`、`armeabi-v7a`、`x86_64` 三个分包）。

- **本地默认签名**：未提供密钥库时，Gradle 按惯例使用 debug 签名，仅适合本机调试，不用于正式发版；受 Android 签名机制限制，这种本地 debug 包无法通过 `install -r` 直接覆盖安装正式 Release，需先卸载或使用下方正式签名环境变量构建同签名包。
- **本地正式签名**：设置环境变量 `ANDROID_KEYSTORE_FILE`、`ANDROID_KEY_ALIAS`、`ANDROID_STORE_PASSWORD`、`ANDROID_KEY_PASSWORD` 后，`release` 构建自动使用正式签名（见 `android/app/build.gradle.kts`）。
- **CI 正式发版签名**：正式 Release 由 GitHub Actions 使用仓库 Secrets（`ANDROID_KEYSTORE_BASE64` 等 4 项）签名，并在打包后强校验 `apksigner verify` 通过、证书不含 `CN=Android Debug` 且证书 DN 含 `CN=LeanShelf`，同时生成 `SHA256SUMS.txt` 与 `SIGNING-CERT.txt`。请勿用本地无签名参数构建的包冒充正式 Release。

## 测试与 CI 检查

推送前建议在本地跑齐 CI 核心检查：

```bash
# Rust
cargo fmt --all -- --check
cargo clippy --locked --workspace --all-targets --all-features -- -D warnings
cargo test --locked -p reader_core --all-features --lib

# 多语言词条一致性（中英文共享键、代码引用存在性）
python3 scripts/check-i18n.py
```

```powershell
# Android 单测与 release lint（与 CI android-gradle-check 一致）
cd android
./gradlew.bat :app:testDebugUnitTest :app:lintVitalRelease -x cargoBuild --stacktrace
```

本仓库聚焦 Android 与共享 Rust 核心：CI 固定运行 4 个核心 job（`rust-checks`：在 Ubuntu 上对全 workspace 含桌面代码跑 fmt/clippy/测试与脚本自测；`windows-core-safety`：Windows 核心回归；`android-gradle-check`：Android 单测/lint；`build-android`：Android APK 构建），不再额外打包不发布的桌面/iOS 安装包，避免无关 runner 队列偶发阻塞核心 CI。发版使用 `python3 scripts/bump-version.py` 升级版本（各端版本字段保持一致），打 `vX.Y.Z` 标签推送后由 `release.yml` 完成校验、正式签名构建与 GitHub Release 发布。详见 [贡献指南](CONTRIBUTING.md)。

## 性能测试口径说明

本仓库的实测数据均标明设备/模拟器、屏幕刷新率、测试书目数量与统计口径（帧耗时分布 vs Android gfxinfo jank/vsync 统计不可混用为同一口径）。早期验收导入测试覆盖过 14 本真实 EPUB（含 17.5MB 长篇），后续界面迭代后的模拟器验收样本与测量结果记录在对应 Release 说明中；未经大样本压测的规模不作外推承诺。

## 本版 14 本模拟器实测摘要（样本与口径已标注）

在 Windows AVD `test`（Android 15、1080×2400、**60Hz** 刷新率）上用 14 本带完整作者/标签/出版社/年份的测试 EPUB 实测：13 本批量导入端到端约 3.1s，13 本书库基础上单本追加导入约 5.0s（含 UI 自动化轮询开销），作者/标签筛选芯片导入后立即可用。该环境下 12 次快速滑动的 `gfxinfo` 原始分项为：`Janky frames 1.61%`、`Janky frames (legacy) 40.36%`、P50/P95 `18/27 ms`、`Missed Vsync 0`——不同 jank 口径差异显著，故本仓库不混用「0 掉帧」与 P95 数字，完整原始数据见 `docs/releases/1.0.1.md`。

## 致谢与许可证

- 衍生自 [RustEpubReader](https://github.com/zhongbai2333/RustEpubReader)（Apache License 2.0），`LICENSE`、`NOTICE` 与上游提交历史保留；核心源码修改文件保留修改声明头。
- 新增 Rust 依赖 `pinyin`（MIT）与 `unicode-normalization`，完整许可与版权文本见 `NOTICE`（APK 内置 `assets/legal/NOTICE`，也可在 App「关于」页直接查看）。
- 未使用 GPL/AGPL 阅读器项目（Calibre、KOReader 等）代码。

本项目许可证为 **Apache License 2.0**，见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
