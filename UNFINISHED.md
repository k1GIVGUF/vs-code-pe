# 未完成功能与已知限制（如实说明）


> **v5.2.0（全栈工作台 UI 重构 + 127 项工具矩阵，versionCode 24）**：统一面板标题栏、标签栏、状态条与卡片样式；工具库从 22 项扩充到 127 项，新增搜索、分类筛选、双列卡片、协议/来源展示与更通用的外部 CLI 执行/提示逻辑；探测脚本改为按工具库动态生成命令列表。**边界**：桌面 GUI 工具（Shotcut/Kdenlive/OpenShot/Audacity/OBS/GIMP/Krita/Inkscape/Blender/Cutter/ComfyUI 等）在 Android 上需 Termux X11/远程桌面/远程服务器部署后配置路径，本应用不内置其本体；移动端应用能否拉起取决于设备是否安装；外部 CLI 实际执行与路径测试受设备工具链与权限限制，尚未在真机逐项验证。x86_64 测试包已在模拟器验证 UI/搜索/筛选/弹窗与工具计数。
>
> **v5.1.1（内嵌底部全栈面板版，versionCode 23）**：全栈工作台由独立 Activity 改为底部内嵌面板 `FullStackPanelView`（状态栏田字形图标展开 / 收起），删除 `FullStackHubActivity`；面板内 8 步流水线与 22 项工具矩阵、配置与探测沿用 v5.1.0。x86_64 测试包已在 Android 9 模拟器实机验证（展开不跳转、标签切换、滚动、工具弹窗、收起恢复、无崩溃）；arm64 正式包以 Release 为准；外部专业工具实际调用、系统录音/相机/剪映等 Intent 拉起与选视频分享未在实机逐项验证。
>
> **v5.1.0（全栈工作台版，versionCode 22）**：新增 8 步全栈流水线（学习、编码编译、Git、逆向安全、录制音频、剪辑音频、AI 模型、发布运营）与 22 项专业工具统一入口；只做适配、只读探测与配置，不重写、不捆绑 JADX/Apktool/Ghidra/IDA Pro 等第三方本体。IDA Pro 无 Android 官方版，仅提供可执行路径 / 远程地址配置；外部 CLI 与移动端应用能否真正调用取决于本机是否已安装并完成授权配置。
>
> **v5.0.1（versionCode 20）**：修复工具链默认下载源整体失效（B 站反馈集中问题）。下载前逐源探测、失败逐源诊断、支持自定义地址与手动放置压缩包。**默认 GitHub Release 源需要作者上传 `toolchain.pak` 到 Release `toolchain-v3` 后才可用**；在本沙箱只能静态验证代码编译与逻辑，未真机验证下载全流程。签名问题沿用 v5.0.0 说明。
>
> **v5.0.0（Operit Agent 内部融合版，versionCode 19）**：在保留原有界面与功能的前提下，于 `com.vscodemobile.agent` 包新增 Operit 级 Agent 内核、工具注册表与权限审批、三层记忆、计划/检查点、Skills、MCP 客户端、.vcp 工具包、JSON 工作流、子智能体、多模型档案（OpenAI 兼容 / Anthropic / Gemini）、联网搜索抓取、语音与图片附件、会话管理，并接入现有 AI 面板（顶部「模式」「Agent」按钮）。**本轮仅完成静态编译与打包校验（arm64-v8a 与 armeabi-v7a），沙箱无 Android 运行环境，Agent 工具循环、权限弹窗、MCP、Skills、工作流、语音等均未做真机动态验证。**
>
> **签名（重要）**：签名说明：本次构建环境未提供作者原签名 keystore（仓库内仅有 5597b2… 签名的旧 APK，无私钥）。按“禁止重新生成证书”的要求，未生成新证书，当前两个 APK 使用环境自带的 Android Debug 证书（SHA-256 `78a39c5c0c8c18031f79d960b50fddcbcec9820d7d205026ef564a7be10e1f72`）签名，因此**暂时不能直接覆盖安装 v4.9.2**。拿到作者原 keystore 后，用 `apksigner sign --ks <keystore> --ks-pass pass:<密码> --key-pass pass:<密码> --ks-key-alias <别名> --out <新.apk> <原.apk>` 重新签名即可（或把 keystore 放进工程后设置 signingConfig 重新构建）。
>
> v5.0.0 明确未完成项：
> - 无障碍设备自动化（AccessibilityService 点击/滑动/读屏）、Shizuku / Root 增强：未实现（需独立服务与逐项授权，不影响编辑器主流程）。
> - MCP stdio 传输：未实现（仅 Streamable HTTP / SSE）；MCP 资源读取提供 `mcp_<server>_read_resource` 工具。
> - 工作流定时调度（系统闹钟/后台任务）、任务队列：未实现，当前为手动一键运行。
> - 向量检索：仅 `MemoryStore.VectorIndex` 接口预留，未内置 embedding 模型。
> - MNN / llama.cpp 本地模型：未接入，仅支持 OpenAI 兼容端点（Ollama / LM Studio 等）。
> - Anthropic / Gemini 协议仅非流式；OpenAI 兼容为流式。
> - 并行多会话同时执行：未实现（单执行线程）；会话分支、列表、搜索、导出、导入已实现。
> - 角色卡、提示词模板、工作流、技能包的完整导入导出包格式：仅实现工作流 JSON、技能 zip/URL、记忆 JSON、会话 JSON、.vcp 的导入导出；角色卡未做独立文件格式。
> - 提示词编辑器仅支持“自定义系统提示词”，无独立多模板管理界面（内置 8 个模板可直接填入）。
> - VSIX 主题/代码片段/keybindings 真实生效、扩展管理：本基线源码（提交 40a5755 的源码版本为 4.1.0 时代）不含 VSIX 兼容层，本轮未新增。
> - 编辑器增强（多文件搜索替换、符号索引、转到定义/查找引用、括号着色、代码格式化扩展、JSON/XML 格式化、文本对比、正则测试器、项目模板）与源码管理增强（逐文件暂存、分支切换、提交历史 UI）：本轮未做（基线已有正则查找替换、clang-format、Markdown/HTML 预览、Git 状态/diff）。
> - 终端工具链工作区复用：Agent 的 `run_terminal` / `compile_run` 直接使用 PE 既有 proot 工具链；32 位包不含真实离线工具链（沿用 PE 原有边界）。
> - 工具结果自动重试：仅网络请求层面有重试/回退；工具失败以错误文本回传模型由模型自行修正。


> 最新版本：**v4.9.2**（versionCode 18）。本轮在 v4.9.1 基础上新增：作者留言隐藏彩蛋（连点标题 5 次 / 快速打开输入 zew / k1GIGVUF / 作者留言）、Vim 退出彩蛋（:q / :wq）。
> v4.9.1 在 v4.9.0 基础上继续完善：工作区 ZIP 备份/导入（仅本地工作区）、TODO/FIXME 汇总（点击跳转）、最近关闭编辑器恢复（Ctrl+Shift+T，最多 12 个）；保留跨年烟花彩蛋与祝福、年度代码报告、自定义代码片段与 `armeabi-v7a` 32 位安装包。构建通过，APK 已通过 `aapt`/`apksigner` 静态校验；本环境无 Android 模拟器/真机，跨年彩蛋动画、年度报告弹窗、自定义片段弹窗未做真机点击回归。
>
> 32 位兼容边界：离线语言工具链与 `vscm-api` 客户端仅提供 `arm64-v8a`，32 位版在相关入口会明确提示；32 位版不含真实离线编译器工具链，仅保留编辑器核心、轻量运行时、APK 工具与内置 AI。

当前版本：**v4.0.0（VS Code PE 轻量在线工具链版）**。本文档把「已完成」「明确没有做」「做了但未在真机验证」「已知边界」分开列清楚。

---

## v3.0 新增已完成（代码已写入并通过编译 / 主机侧测试）

- 精简 APK 至约 4 MB（移除 `assets/toolchain.pak`）；首次启动弹窗询问下载工具链，点击后一次性完成「4 线程分段 Range 加速下载 → gzip 校验 → 流式解压约 2.9 GB → 删除 1 GB 压缩包」，流程不可取消、失败保留断点续传，双 CDN 镜像 + 自定义源。
- 纯 Java `DownloadEngine`：多线程分段/断点续传/镜像轮换/不支持 Range 时自动降级单连接续传；已在宿主机用模拟断线服务验证 SHA-256 一致。
- 界面信息密度：默认 `uiScale=0.88`、默认紧凑行距；设置中可调界面缩放、侧边抽屉宽、文件栏宽、终端面板高、文件栏左右停靠；应用后保存标签并重建界面。
- 长按文件菜单（侧边栏 + 停靠文件栏）：新增「▶ 编译并运行」「创建桌面快捷方式（一点运行）」「复制完整路径」等；快捷方式用 `ShortcutManager.requestPinShortcut`（Android 7.x 回退旧广播），点击后 `MainActivity` 处理 `RUN_SCRIPT` 并用内置 bash 运行脚本。
- 脚本 API：`ScriptApiManager`（仅本机 127.0.0.1 随机端口 + 随机 token）+ 431 KB 静态 `vscm-api` 客户端，提供 `vscm-toast/notify/vibrate/clipboard/battery/open/share/overlay/overlay-status`；设置页可查看状态并跳转悬浮窗/通知权限授权。
- 新应用名 `VS Code PE`、版本号 `4.0.0`（versionCode 6）；v4.0.0 将启动图标改为桌面版 Visual Studio Code 蓝色标志（5 套透明底 mipmap PNG），欢迎页 Logo 同步更换；界面、通知、示例脚本与文档中的表情符号已全部移除，文案调整为正式、克制的表述。
- 保留 v2.0 全部编译/工具链/编辑/Git/插件/历史/预览功能。

### v3.0 仍与 v2.0 相同、明确未做的功能（不删减，仅如实列出）
- 断点调试（DAP）、LSP 语义补全/转到定义/重构、多光标/列选择、自动换行、分屏/多编辑器组、在线 VS Code 扩展市场、主题切换/多语言、用户自定义代码片段/键位、多文件工程构建（CMake/Make/Gradle/Cargo 全项目构建）仍未实现。
- 工具链下载完成后在真机上的 proot 编译、桌面快捷方式固定弹窗、悬浮窗/通知权限、脚本 API 端到端（脚本 → proot bash → vscm-api → 主线程能力）**尚未在 Android 真机动态验证**（沙箱无 Android 运行环境）。
- Android 13+ 通知权限需用户先在设置「脚本 API」中授予；悬浮窗权限需跳系统设置开启；部分厂商 ROM 可能对后台固定快捷方式/悬浮窗有额外限制。

---

## 一、v2.0 已完成（代码已写入并通过编译）

- 内置离线工具链（Clang/LLVM 21、OpenJDK 21、Kotlin 2.5、Gradle、Maven、Python 3 + pip/numpy/pandas/scipy/pillow、Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4 + lua-language-server、SQLite 3、Git、Bash、coreutils、ripgrep、jq、file、tree、zip/unzip/wget、CMake/Make/Ninja/binutils/pkg-config、proot），已打包为 `assets/toolchain.pak`（gzip 压缩的 GNU tar，约 1.0 GB，解压后约 2.8 GB）。
- 首次启动自动解压（进度对话框 + 空间预检 + marker 标记 + 失败清理 + 重新解压 + 版本自检）。
- 集成终端改为优先使用内置 proot Bash（`/data/data/com.termux/files/usr` 映射到 `files/usr`），未就绪时等待，失败时回退 `/system/bin/sh`；原终端功能保留。
- 工具栏新增「编译」按钮；命令面板新增「运行: 使用内置真实编译器运行当前文件」；支持 C/C++/Java/Kotlin/Python/JS/TS/Go/Rust/Ruby/PHP/Lua/SQL/Bash 真实编译或解释执行。
- 新增 Go/Rust/Ruby/PHP/C#/Kotlin/Swift/Lua/Dart/R/SQL/YAML/TOML 高亮与多语言大纲；语言选择器去重；不再强制下载语言包。
- 真实 Git：SCM 面板显示分支与 `git status` 更改，点击查看 `git diff`；命令面板支持 init / status / diff / commit / log。
- 正则查找替换：`.*` 开关、捕获组 `$1` / `${name}`、非法正则错误提示；原字面量查找完全保留。
- 格式化：JSON 内置美化器 + C 系语言内置 clang-format；Markdown/HTML WebView 预览。
- 修复若干问题：`cd dir && 命令` 被误判为纯 cd；打开新语言文件被强制降级为纯文本；Git 状态刷新阻塞 UI（异步）；设置页可滚动；侧边栏/欢迎页新入口接线。
- 新增 10 个示例文件（Go/Rust/Ruby/PHP/Lua/Kotlin/TS/SQL/YAML/TOML），`SAMPLE_VERSION=4`。
- 原有 v1.0/v1.1 功能（编辑器、轻量解释器 PocketPy/QuickJS/mini_c、插件、语言包、本地历史、SAF、静态分析等）均未删除。

---

## 二、明确没有做的功能（UI 里有入口或桌面版有而本版未做）

| 功能 | 现状 |
| --- | --- |
| **断点调试（DAP）** | 仍无 DAP 调试器；不能下断点/单步/查看调用栈。 |
| **LSP 语义补全 / 转到定义 / 查找引用 / 重构** | 补全仍来自 C++ 词法启发式；未启动 `rust-analyzer` / `lua-language-server` 等语言服务器（二进制已随工具链内置，但未接入 LSP 客户端）。 |
| **多光标 / 列选择** | 仍只有单光标与单选区。 |
| **自动换行（Word Wrap）** | 未实现，长行仍需横向滚动。 |
| **分屏 / 多编辑器组** | 仍为单编辑区 + 多标签。 |
| **在线插件市场 / VS Code 扩展 API 兼容** | 插件仍是独立脚本文件（Python/JS/Shell/C/C++/Java/Go/Rust/Ruby/PHP/Lua 等），不是 VS Code Node.js 扩展；无 `vscode` 模块与 `contributes`。 |
| **主题切换 / 界面多语言** | 仍只有 Dark+ 深色主题与简体中文。 |
| **用户自定义代码片段 / 键位自定义** | 片段仍写死在 `showSnippetPicker()`；键位固定。 |
| **多文件工程构建** | 未解析 `CMakeLists.txt` / `Makefile` / `build.gradle` / `Cargo.toml` 并构建整个工程；「编译」按钮只针对当前文件生成单文件命令（C/C++/Rust 等会生成 `.out`，Java/Kotlin 生成 `.class`/`.jar`）。 |
| **真机验证** | 见第四节：沙箱没有 arm64 Android 运行环境，内置工具链与 proot 在真机上的实际执行尚未动态验证。 |

---

## 三、已知边界与注意事项

1. **首次安装工具链的时间与空间（v3.0 更新）**：APK 约 4 MB；首次点击下载后仍需约 1.0 GB 下载流量，并在设备上解压出约 2.9 GB 的 `files/usr`，请预留约 4 GB 可用空间。下载支持 4 线程分段与断点续传；解压约 5 万个文件，期间对话框不可取消，请保持前台（可锁屏）。解压成功自动删除 1 GB 压缩包。
2. **targetSdk 28**：为了让 Android 10+ 允许执行私有目录中的工具链二进制，`targetSdk` 从 34 降为 28（与 Termux 相同机制）。这在 Android 16 真机上的安装/运行合规性未实测；若厂商 ROM 额外限制执行私有目录 ELF，可能失败。**请不要把 targetSdk 改回 ≥29**，否则 proot/clang 等必然 `Permission denied`。
3. **proot 依赖与 ptrace**：工具链靠内置 `proot`（已用 patchelf 将 RUNPATH 改为 `/data/data/com.vscodemobile/files/usr/lib`）重映射 `/data/data/com.termux/files/usr` 与 `/data/data/com.termux/files/home`；部分厂商内核若禁用 `ptrace`/seccomp 严格限制，可能无法启动（与 Termux proot-distro 同类限制）。未在真机验证。
4. **APK 体积与安装器**：1 GB APK 在部分系统安装器/文件管理器中复制/校验较慢，属于预期；未在真机验证安装耗时与是否触发安装器体积限制。
5. **终端不是 PTY**：仍是逐条命令执行并流式显示输出，不支持 `vim`、`top` 等全屏交互程序，也不支持 Ctrl+C 中断（可用任务超时保护）。
6. **轻量解释器保留**：工具栏 `▶` 仍优先使用 PocketPy / QuickJS / mini_c（秒开），复杂语法、第三方库、真实编译产物请使用 `🔧` 编译按钮或终端中的真实工具链。
7. **格式化边界**：clang-format 仅支持 C/C++/Java/JS/TS/Kotlin/C#/Go/Rust；其他语言只做安全行尾清理。首次格式化需等工具链解压完成。
8. **Git 边界**：未提供 clone/push/pull/分支切换/暂存单个文件的图形界面；提交使用本地临时身份 `VS Code Mobile <vscode-mobile@local>`；仅对本地工作区（`files/workspace` 或本地目录）生效，SAF 远程文档树不支持。
9. **正则查找**：Java 正则语法；零宽断言/极长回溯可能较慢；非法正则只显示错误，不会自动回退字面量。
10. **Markdown 预览**：内置简化转换器，支持常用语法，不支持表格、脚注、数学公式、Mermaid 等扩展；HTML 预览使用系统 WebView（JS 开启），本地相对资源未做 file 访问映射。
11. **C/C++ 静态分析仍为启发式**：可能误报/漏报，只覆盖原规则（括号、内存泄漏、空指针、重复释放、未初始化等）。
12. **原语言包下载入口保留**：Go/Rust 等新语言已内置高亮，不再强制下载；扩展面板中的可选 `language-configuration.json` 下载仍依赖网络，未改变。

---

## 四、已写代码但尚未动态验证的功能（发布前请真机回归）

> 沙箱为 Linux x86_64，没有 Android 运行环境 / arm64 设备，因此以下内容只通过了 **Java/C++ 编译、C++ 宿主机测试、tar/ELF 静态检查**，未在真机点验：

1. **`ToolchainManager.extractTar` 在真机上的完整解压**：gzip+tar 流式解析、符号链接创建（`Os.symlink`）、权限恢复（`Os.chmod`）、marker 写入、约 2.8 GB 文件在 Android 私有目录的耗时与空间。静态检查已确认 tar 顶层为 `usr/...`、保留软链、约 5 万文件。
2. **内置 proot 在 Android 真机上的执行**：`targetSdk 28` + `proot -r / -b ...` + Termux ELF `/system/bin/linker64` + `LD_LIBRARY_PATH` 是否全部正常；已用 `readelf` 确认 `bin/proot`、`libtalloc.so.2`、`libandroid-shmem.so` 的 RUNPATH 均改为 `/data/data/com.vscodemobile/files/usr/lib`。
3. **真实编译器首次运行**：`clang` / `clang++` / `javac`+`java` / `kotlinc` / `python3` / `node` / `esbuild` / `go` / `rustc` / `ruby` / `php` / `lua54` / `sqlite3` / `git` 在 proot 内的运行输出与退出码。
4. **工具栏「编译」按钮 / 终端回退 / 自动等待解压**：`ensureToolchainOnLaunch` 首次弹窗、`compileAndRunCurrent` 自动等待、`TerminalPanelView` 回退 `/system/bin/sh` 的交互。
5. **Git 面板**：真实 `git init / status / diff / commit / log` 在有 .git 的本地工作区中的界面刷新与 diff 显示。
6. **正则查找替换**：`.*` 开关切换、捕获组 `$1`/`${name}`、非法正则错误提示、零宽匹配性能。
7. **格式化与预览**：clang-format 写回编辑器（含撤销栈）、JSON 美化、Markdown/HTML WebView 预览弹窗尺寸。
8. **新增语言的语法高亮/大纲/示例文件**：Go/Rust/Ruby/PHP/C#/Kotlin/Swift/Lua/Dart/R/SQL/YAML/TOML 的 token 颜色与大纲跳转。
9. **1 GB APK 的安装、首次启动解压、低存储提示**（Android 7~16 与厂商 ROM 差异）。

---

## 五、v1.1 遗留的未验证项（仍适用）

1. 自绘选区操作栏（复制/剪切/粘贴/全选）交互；IME 联动隐藏停靠文件栏；自动保存防抖与紧凑模式完整交互；快捷符号栏逐键验证。
2. 插件网址下载与语言包下载在普通公网环境（内置 Mozilla CA 根证书）下的表现；`raw.githubusercontent.com` → jsDelivr 回退分支。
3. SAF 系统选择器（打开文件/文件夹/另存为/导入插件）在真实 DocumentsUI 上的完整流程。
4. 长按终端面板「复制全部内容 / 清空面板」菜单。

---

## 免责声明

作者 zew｜GitHub：k1GIVGUF｜哔哩哔哩：zeiwu。本项目为个人学习与技术交流用途，与 Microsoft 无关联；“VS Code”“Visual Studio Code”等名称与商标归 Microsoft 所有。软件按“现状”提供，不保证无误，使用风险自负，不得用于商业冒充或侵权用途。

## v4.3.0 已完成（本条更新）
- 圆角 UI（对话框圆角主题、卡片/按钮/输入框/活动标签页/欢迎页卡片圆角、界面圆角滑块 0–16 dp）。
- 反编译管理器新增：类浏览器（单类 Smali 查看）、字符串提取、DEX 概览、签名信息、权限与组件、清理历史项目；界面改为「分析 / 编辑 / 打包与签名」三组布局，名称由「逆向工作室」改为「反编译管理器」。
- 编辑器精调：内置 JetBrains Mono（Regular/Medium/Bold）字体切换、当前行高亮开关、自定义行高倍率；内置思源黑体用于反编译管理器界面。
- 仍未做：自动换行、多光标、LSP / DAP、分屏、在线扩展市场、主题色切换（与本清单前文一致）。

## v4.4.0 已完成（本条更新）
- 反编译管理器：条目删除 / 取消删除、AXML 查看器、资源查询（ID / 关键字）、Manifest 快捷修改、签名证书设置（CN/O/有效期/密钥长度，即时重生成）、还原所有修改、类详情 Java 签名视图、报告页另存为与分享。
- 仍未做：V2/V3 签名块与 zipalign、Smali 回编译、DEX 编辑、本地安装签名包（与本清单前文一致）。

## v4.5.0 已完成（本条更新）
- 「编译 APK」：文本 XML 覆盖编译为二进制 AXML + 合并条目 + 重打包 + V1 签名 + 编译报告。
- 条目编辑保存 .xml 文本时自动编译为二进制 AXML 覆盖。
- 文件语言图标：资源管理器、标签栏、侧栏文件列表按扩展名显示语言圆角标识（LanguageIcons）。
- 仍未做：Smali 回编译为 DEX、resources.arsc 编辑、V2/V3 签名与 zipalign、Java/Kotlin 工程直接编译 APK（依赖 Android SDK）。

## v4.6.0 已完成（本条更新）
- 脚本 API 新增 `vscm-win` 悬浮窗调度桥（show/update/append/move/size/alpha/hide/reveal/close/closeall/list），`vscm-api` 静态客户端重编。
- 「快速打开」文件列表缓存 + 3000 项上限（可配）+ 加高弹窗 + FastScroller 可拖动快速滚动条。
- 反编译管理器「高级工具」6 项：壳特征检测、隐私扫描、体积分析、签名校验（V1 实测）、图标提取、信息 JSON；修复 PKCS#7 CERT.RSA 证书信息解析。
- APK 条目编辑支持从文件导入覆盖与导出条目到文件。
- 默认关闭语法高亮与当前行高亮（MT 管理器式纯文本），设置可开；语言图标改中性深灰徽标。
- 首次安装弹一次作者 GitHub 简介与 Star 引导，之后永不弹出。
- 本轮验证：Gradle 离线构建通过；JVM 测试验证体积分析、壳检测、隐私扫描、V1 签名校验（自签包 74 条目通过）、图标提取（res/TL.png）、高级工具与条目覆盖；未做真机界面实测。
- 仍未做：Smali 回编译为 DEX、resources.arsc 编辑、V2/V3 签名与 zipalign、Java/Kotlin 工程直接编译 APK、APK 内 DEX 直接编辑。

## v4.6.1 已完成（本条更新）
- 恢复编辑器语法高亮与当前行高亮默认开启（Prefs 迁移 editor_style_version=2，覆盖 v4.6.0 已写入的 false 偏好）。
- 自动补全支持 1 个字母触发：输入首字母即列出候选，最多 40 项、弹窗一屏 12 项可滚动选择；补齐 C/C++/Java/Python/JS/TS/PHP/Go/Rust 常用标准库与内建名。
- 补全弹窗圆角 10dp、内边距与滚动条优化。
- 重构构建通过；未做真机实测。


## v4.8.0 已完成（本条更新）
- 语言环境中心 `LanguageEnvActivity` + `LanguageEnvManager`：12 种语言（Python / C/C++ / Java / Kotlin / Node.js / Go / Rust / Ruby / PHP / Lua / SQLite / Git）一键检测（单 proot 进程）、单语言一键配置、一键配置全部、自定义命令检测登记；写入并持久化 `~/.vscodepe_env.sh` 且挂到 guest `~/.bashrc`；未安装工具链时自动引导下载/解压并显示下载、校验、解压进度。
- 应用内按钮插件 `AppPluginManager`：把本地文件做成插件（`plugin.json` + `entry/`），支持 `.vcp/.zip` 包导入（含清单或单文件）；主界面标题栏下方新增横向插件按钮条，每个插件一个圆角按钮；脚本走集成终端 + 内置工具链运行，HTML 走内置 WebView 弹窗预览；支持管理、运行、删除。
- 桌面 VSIX 兼容层 `VsixManager` + assets `vsix_host.js` / `vscode_shim.js`：解析 package.json 并登记 contributes；命令注入命令面板与插件按钮条；带 main 的 Node 扩展在内置 Node.js 上通过 vscode 兼容 API 子集执行；支持 WorkspaceEdit 改文件、workspace.fs、getConfiguration、消息/输入框、状态栏、输出通道、globalState 持久化等；管理界面支持查看详情、运行命令、删除扩展。
- 文档：README 与 UNFINISHED 已补 v4.8.0 章节。
- 本轮验证：Gradle 离线构建通过（versionCode 15 / versionName 4.8.0）；APK 重新 zipalign + V1/V2/V3 签名，`apksigner verify --min-sdk-version 21` 通过；用 Node 实测 `vsix_host.js` + `vscode_shim.js`：带 main 的示例扩展成功执行命令、写文件、应用 WorkspaceEdit、读配置、写 globalState；无 main 的声明式扩展正确输出登记命令；资源 CSS/JS 已打包进 APK assets/vsix。
- 未做 / 如实边界：未做真机界面实测（沙盒无可用 Android 真机/模拟器界面回归）；VSIX 兼容层不是完整 VS Code 扩展宿主——Webview 渲染、Language Server/调试适配器、TreeView 真实渲染、原生模块、键盘快捷键绑定、桌面主题与 TextMate 语法替换暂未实现；声明式扩展若没有 main 入口，命令只能登记不能执行真实逻辑；iOS/非 arm64 仍不支持。
