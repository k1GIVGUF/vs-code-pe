# VS Code PE（原 VS Code 手机版）

> 作者 zew｜GitHub：[k1GIVGUF](https://github.com/k1GIVGUF)｜哔哩哔哩：zeiwu

## 使用声明 / 免责声明 / 用户责任声明

### 使用声明

- 本项目为个人学习与技术交流用途，与 Microsoft Corporation 无任何关联、合作或授权关系。
- “VS Code”“Visual Studio Code”等名称与商标归 Microsoft 所有，本项目仅为界面与编辑体验的独立复刻实现，不包含微软源码或官方扩展。
- 本应用内置轻量 AI 工作区助手（自研原生面板，随应用一体提供，无需安装任何第二个软件，不采用反向代理或 WebView）。AI 的模型能力由使用者自行配置的 OpenAI 兼容端点（OpenAI / DeepSeek / 通义 / OpenRouter / 本地 Ollama 等）提供；本项目不内置大模型，也不代表与任何模型服务商存在合作、认可或授权关系。
- APK 反编译管理器仅用于学习研究、自有应用调试与已获授权的安全审计，禁止未授权逆向、破解、篡改或分发他人应用。

### 免责声明

- 软件按“现状”提供，不保证功能完整、持续可用或绝对无误；AI 生成的代码、命令与修改建议可能不准确、不完整或存在安全风险，**必须由使用者自行审阅、测试与备份**。
- 使用者自行选择并连接第三方 AI 服务所产生的费用、额度消耗、服务中断、数据跨境/传输与隐私合规责任，均由使用者自行承担；请勿向不可信端点发送密钥、隐私数据或受保护源码。
- 在设备上使用、安装第三方工具链、运行脚本、修改 APK 或授予文件权限的风险由使用者自行承担；因误操作、AI 自动改文件、设备故障或数据丢失造成的损失，作者不承担责任。
- 请勿将本项目用于商业冒充、侵犯他人知识产权、未授权访问、恶意代码传播或其他违法用途。

### 用户责任声明

- 使用者应确保对当前工作区文件拥有合法读写权限，并在使用 AI 修改、撤销或还原前自行保留备份；重要项目建议使用 Git 管理。
- 使用者应自行配置并妥善保管 API Key，定期在服务商侧轮换或吊销；本应用仅将配置保存在本机应用私有存储，不会主动上传到作者服务器（应用不含作者自建遥测服务）。
- 使用者应遵守所在地区法律法规及所选 AI 服务商的服务条款，并对通过本工具生成、修改、编译、签名或分发的全部内容负责。

### 开源协议

- 本项目采用 **MIT + NO CLAUDE License（MITNC-1.0）**：基础条款为 MIT License，允许使用、复制、修改、合并、发布、分发、再许可及销售；但 Anthropic, PBC 及其关联方（包括 Claude、Claude Code 等）为排除方（Excluded Party），不授予其任何许可或权利，也不得将作品转授权给排除方。完整条款见 [`LICENSE`](LICENSE)。
- 内置 JetBrains Mono 字体遵循 SIL OFL 1.1（见 `app/src/main/assets/fonts/OFL.txt`），融合的第三方组件遵循各自许可证（见 `docs/OPERIT_FUSION.md` 与 `docs/third_party/OPERIT_LICENSE.txt`）。
- 内部插件（`.vscm`）由用户自行编写与分享，插件作者应自行确保其插件内容合法合规。

> 构建/开发方法见 [`BUILD.md`](BUILD.md)；**未完成与未验证功能清单**见 [`UNFINISHED.md`](UNFINISHED.md)。

一个在 Android 上从零复刻 VS Code 外观与编辑体验的代码编辑器：

- **UI：Java**（纯 Android Framework，无第三方依赖，无 AndroidX）
- **核心：C++17**（NDK / CMake，JNI 调用，负责词法分析、折叠范围、查找、大纲、补全、诊断、文件读写等）
- **架构：64 位 `arm64-v8a` 与 32 位 `armeabi-v7a` 双 ABI 分别打包**
- **v5.4.1 安装包**：在线版约 4 MB（arm64-v8a / armeabi-v7a 32 位）；完整离线版约 1005 MB（arm64-v8a / armeabi-v7a 32 位，内置约 1.0 GB 工具链，首次启动本地解压，离线可用）。均含内置 AI 工作区助手（Operit Agent 融合内核）、APK 反编译管理器、内置 JetBrains Mono（真实等宽 TTF）与可导入字体
- **离线工具链：约 1.0 GB 压缩包（解压后约 2.9 GB），首次使用按需一次性下载（8 线程分段加速 + 断点续传，下载弹窗可忽略，边下边写代码）**
- **版本：v5.4.1（versionCode 29）**：插件系统增强——背景图模糊（Android 12+ RenderEffect）与液态玻璃主题 + ZIP 插件包任意导入（JS / Shell / C++ / Python / Java / .vscm）+ plugin.json 清单 + 插件中心（屏幕上新建 / 导入 / 修改插件本体）+ 模块尺寸/配色/背景图引擎 + 左侧全栈工作台 + 127 项专业工具矩阵 + GitHub 官方加速多源

> 说明：这是"复刻"而不是微软 VS Code 的移植——不含 Electron / Monaco / 扩展市场 / LSP / DAP。它把 VS Code Dark+ 的界面、布局与最常用的编辑能力，用 Java + C++ 在手机上重新实现，并在 v2.0 内置了可离线运行的真实语言编译器与常用开发工具链（Clang / OpenJDK / Kotlin / Python / Node.js / Go / Rust / Ruby / PHP / Lua / SQLite / Git 等）。

---

## 最新版本（v5.4.1 · 插件系统增强：液态玻璃背景模糊 + 30+ 插件合集）

> 包名 `com.vscodemobile`，**versionCode 29**，versionName `5.4.1`。详见 [`v5.4.1-更新日志与公告.md`](v5.4.1-更新日志与公告.md) 与 [`docs/插件包格式-v5.4.1.md`](docs/插件包格式-v5.4.1.md)。

- **背景图磨砂模糊 / 液态玻璃**：`ui.backgroundImageBlur`（0～30dp）在 Android 12+ 通过 `RenderEffect.createBlurEffect` 模糊底层背景图，配合 `@pick` 选图和 `ui.modules` 的半透明 `#AARRGGBB` 模块色，实现亮色 / 暗色 / 极光 / 樱花 / 海洋 / 赛博等液态玻璃主题；
- **30+ 插件合集**：内置自定义背景图（编辑器 / 全屏）、6 款液态玻璃、OLED 纯黑、墨绿护眼、暖阳米白、赛博霓虹、樱花粉白、森林青绿、日落琥珀、极简专注、写作模式、紧凑工作区、C/C++ / Python / JS 符号栏、中文标点转英文、缩进与自动闭合规则、状态栏改造，以及 JS / Shell / C++ / Python 插件包；
- **兼容 v5.4.0 插件系统**：ZIP 插件包、plugin.json、插件中心、修改插件本体等全部保留；旧版 `.vscm` 插件继续可用；
- **安装包覆盖 64 位与 32 位**：在线版 arm64-v8a / armeabi-v7a；完整离线版 arm64-v8a / armeabi-v7a，签名与旧版一致，可直接覆盖安装。

## 历史版本（v5.4.0 · 插件系统专版：ZIP 插件包 + 插件中心 + 可改应用本体）

> 包名 `com.vscodemobile`，**versionCode 28**，versionName `5.4.0`。详见 [`v5.4.0-更新日志与公告.md`](v5.4.0-更新日志与公告.md) 与 [`docs/插件包格式-v5.4.0.md`](docs/插件包格式-v5.4.0.md)。

- **ZIP 插件包任意导入**：在插件中心 / 扩展面板选择任意 `.zip` 即可导入；自动安全解压到 `plugins/<包名>/`（拒绝 `../` 越界路径，上限 32 MB / 300 文件），单个顶层文件夹自动拍平；同名包再次导入替换旧目录。
- **兼容 JS / Shell / C++ 等全部插件类型**：
  - JS（`.js/.mjs/.cjs`）：默认 QuickJS 内置运行时；检测到 `require()/process./module.exports` 且内置 Node.js 工具链就绪时自动改用 Node.js 运行；
  - Shell（`.sh/.bash`）：`/system/bin/sh` 执行，插件包内运行时自动 `cd` 到包目录；
  - C++（`.cpp/.cc/.cxx`）：内置 C++ 解释器，工具链就绪时自动走 Clang 编译运行；
  - Python / Java / Lua / Ruby / PHP 等语言沿用内置运行时或工具链；`.vscm` 内部插件支持改界面。
- **plugin.json / manifest.json 清单**：可声明 `name/version/author/description/tags/main/type`；没有清单也自动识别 `index.js/main.js/plugin.js/index.sh/main.sh/index.cpp/main.cpp/index.vscm/*.vscm` 等入口；`plugin.json` 直接写成 `.vscm` 内容也接受。
- **插件中心（屏幕上直接操作）**：扩展面板顶部按钮 / 命令面板「插件: 打开插件中心…」可新建插件（JS / Shell / C++ / 内部 UI 插件 / Python，立即打开源码编辑）、导入 ZIP 或本地文件、修改任意插件本体、管理启用状态；扩展面板显示插件包标记 `ZIP` 与包目录信息。
- **修改应用本体**：内部插件 `.vscm` 支持 v5.3.1 全套能力：自定义背景图（`@pick` 自动选图 / 透明度 / 压暗 / 填充 / 作用范围）、按模块覆盖标题栏 / 活动栏 / 文件栏 / 标签栏 / 面包屑 / 符号栏 / 状态栏 / 侧栏 / 终端 / 编辑区的背景色、前景色、显隐、尺寸与上下限、输入替换规则、符号栏、字体、行高等。
- **保留 v5.3.x / v5.2.x 全部能力**：JetBrains Mono 等宽字与字体导入、快捷符号自定义、补全收藏置顶、左侧全栈工作台、127 项工具、520 彩蛋、AI 工作区助手、APK 反编译管理器、8 线程多源 GitHub 加速下载等。

## 历史版本（v5.3.1 · 内部插件：自定义背景图 + 模块尺寸/配色自定义）

> **versionCode 27**，versionName `5.3.1`。新增 `ui.backgroundImage*` 背景图字段与 `ui.modules` 10 模块尺寸/配色/显隐覆盖；详见 [`v5.3.1-更新日志与公告.md`](v5.3.1-更新日志与公告.md) 与 [`docs/internal-plugin-v5.3.1.md`](docs/internal-plugin-v5.3.1.md)。

## 历史版本（v5.2.0 · 520 Edition · 左侧全栈工作台 + 127 项工具矩阵）

> 包名 `com.vscodemobile`，**versionCode 25**，versionName `5.2.0`；提供 64 位在线版 / 64 位完整离线版 / **32 位（armeabi-v7a）在线版**。签名与旧版一致，可直接覆盖安装并保留工作区、设置与已安装工具链。

### 520 修订亮点
- **左侧滑出全栈工作台（参考 Meteor Client ClickGUI）**：不再占底部编辑区；左侧 62dp 窄分类栏（总览 / 全部 / 15 个分类 / 原则，带色条与数量计数）+ 右侧紧凑内容列（常驻搜索 + 单列 36dp 工具行）。总览指标改单行 4 KPI，快捷入口改横向药丸，8 步流水线改紧凑行；工具点击直接执行主操作，长按查看详情 / 配置 / 一键安装。
- **520 特别彩蛋**：标题栏粉色 `520` 徽章，点击显示「520 · 版本彩蛋」祝福；公告：作者回家过年了，不给你们做了（开玩笑的）。
- **下载统一 GitHub 官方链接 + 加速前缀**：工具链 / 语言包 / 插件全部走 github.com / raw.githubusercontent.com，优先 `ghproxy.net`、`gh-proxy.com`、`gh-proxy.org`、`ghproxy.cfd`，最后回退 GitHub 直连；不再使用 jsDelivr 或第三方网盘。
- **8 线程分段下载 + 弹窗可忽略**：工具链下载弹窗右上角新增「忽略」，收起后后台继续下载/校验/解压，可立即边下载边写代码；重新进入会恢复进度弹窗；返回键等同忽略。
- **代码补全修复**：防抖 160ms→40ms；回车优先确认第一项而不是换行；退格删除后自动重新触发补全且不再一次性消失；上下键可移动选中项；补全列表新增选中高亮。
- **一键安装**：长按未就绪 CLI 工具可解析 `pkg/pip/npm` 安装命令并在内置工具链执行，应用内显示输出与退出码；应用未安装时优先 `market://` 直跳商店。
- **32 位在线版**：`VS-Code-PE-v5.2.0-online-armeabi-v7a.apk`；离线工具链为 64 位二进制，仅在 arm64-v8a 离线包内置，纯 32 位设备无法运行 64 位工具链二进制，离线工具链请使用 64 位设备；

### 下载（GitHub Release 官方链接 + 加速前缀）
- Release 页：`https://github.com/k1GIVGUF/vs-code-pe/releases/tag/520`
- 加速访问：`https://ghproxy.net/https://github.com/k1GIVGUF/vs-code-pe/releases/tag/520`
- 资产：`VS-Code-PE-v5.2.0-online-arm64-v8a.apk`、`VS-Code-PE-v5.2.0-offline-arm64-v8a.apk`、`VS-Code-PE-v5.2.0-online-armeabi-v7a.apk`、`VS-Code-PE-source-v5.2.0.zip`、`VS-Code-PE-v5.2.0-SHA256SUMS.txt`
- 仓库只放源码与文档，APK 与工具链只放 Release；源码包不含 APK。

### 验证
- x86_64 在线版在 Android 9 模拟器实机验证：左侧面板总览、分类切换（逆向 10 项）、单列工具列表、长按详情弹窗与“一键安装”入口、520 彩蛋、窄屏布局、无崩溃。
- 详细记录见 [`v5.2.0-更新日志与公告.md`](v5.2.0-更新日志与公告.md)。

## 往期版本（v5.1.1 · 内嵌底部全栈面板 + 22 项专业工具统一入口）

> 包名 `com.vscodemobile`，versionCode 23，versionName 5.1.1，arm64-v8a；在线版 / 完整离线版双版本。保持原有编辑器界面与全部功能不变。

### 本次更新
- **不再使用独立全栈界面**：删除 `FullStackHubActivity`，新增内嵌底部面板 `FullStackPanelView`，直接展开在主界面编辑区与状态栏之间，像桌面版 VS Code 的底部面板。
- **状态栏「田」字形图标**：状态栏「终端」右侧新增田字形图标（`ic_fullstack_grid.xml`），点一下展开 / 收起；展开时图标高亮，标题栏原「全栈」文字按钮已移除。
- **面板布局**：深色扁平风格（`#1E1E1E` / `#252526`）、细分隔线、小圆角；顶部标签栏「全栈流水线 / 专业工具 / 接入原则」，当前标签白字加粗 + `#007ACC` 下划线；工具条显示环境摘要与「检查」「配置环境」「刷新」「×」。
- **全栈流水线**：顶部 2×2 等宽快捷田字格（AI 工作区 / 逆向工作室 / 语言环境 / B站投稿），下方 8 步高密度流水线：学习与认知 → 编码与编译 → Git 协作 → 逆向与安全 → 录制与音频 → 剪辑与音频处理 → AI 模型与 Agent → 发布与运营；每行单行描述 + 3 个紧凑按钮。
- **专业工具**：22 行紧凑列表（2dp 彩色条、名称/分类/类型副标题、右侧状态文本），点击弹出工具适配说明、配置路径 / 远程地址 / 版本测试；覆盖编辑器、AI 工作区、APK 逆向工作室、Termux 工具链、binutils、FFmpeg、yt-dlp、JADX、Apktool、Ghidra、IDA Pro、radare2、Frida、剪映、CapCut、系统录音机、相机录像、系统视频库、B站 / 抖音 / YouTube / GitHub。
- **接入原则**：6 条扁平说明；只做统一入口与只读探测，不重写、不捆绑、不分发未授权专业工具。
- **交互兼容**：返回键优先收起面板；选视频结果转发到面板；命令面板全栈命令改为展开面板并切到对应标签；内部动作前自动收起面板。
- **验证**：x86_64 测试包已在 Android 9 模拟器实机跑通并截图；arm64 正式包以 GitHub Release 资产为准。
- 详细记录见 [`v5.1.1-更新日志与公告.md`](v5.1.1-更新日志与公告.md)，v5.1.0 内容见 [`v5.1.0-更新日志与公告.md`](v5.1.0-更新日志与公告.md)。

## 往期版本（v5.0.2 · 在线 / 完整离线双版本 + 5 条工具链下载源）


> 包名 `com.vscodemobile`，versionCode 21，versionName 5.0.2，arm64-v8a，签名证书与 v4.9.2 一致，可直接覆盖安装旧版并保留工作区与设置。

### 两个版本

| 版本 | APK 大小 | 工具链 | 适合场景 |
| --- | --- | --- | --- |
| 在线版 | 约 3.8 MB | 首次使用联网下载约 1.0 GB，5 条内置源 + 自定义源，失败自动切换 | 手机空间紧张、能联网 |
| 完整离线版 | 约 1005 MB | 已内置 `assets/toolchain.pak`，首次启动直接本地解压，不联网也能用 | 想要安装即用、离线环境（需约 2.9 GB 可用空间） |

### 本次修复与新增

- 修复 B 站评论区反馈的「工具链下载失败（已保存 0 MB）：HTTP 403」：旧 aka.doubaocdn 短链失效，默认源改为 GitHub Release `toolchain-v3`，并内置 GitHub 直链、ghproxy.net、gh-proxy.com、gh-proxy.org、ghproxy.cfd 共 5 条源，单条失效自动切换。
- 修复下载探测对 HEAD 403/400 不回退、回退 Range GET 时把 206 分片的 1 字节长度误当文件总大小从而误清空下载缓存的问题；改为解析 `Content-Range` 总大小，并只接受 > 500 MB 的探测长度。
- 新增 `offline` / `online` 两个 productFlavor；离线版通过 `hasBundledArchive()` 自动识别，跳过网络探测与下载，校验归档大小与 gzip 头后直接流式解压。
- 首次启动、工具链弹窗、错误提示、关于页与更新日志全部按版本分流；修正关于页仍显示 5.0.0 / versionCode 19 与在线包体积描述不准确的问题。
- 在线版设置中新增「清空恢复内置多源」，自定义源仍优先于内置源。
- 详细记录见 [`v5.0.2-更新日志与公告.md`](v5.0.2-更新日志与公告.md)，代码评审结论见 [`REVIEW-v5.0.2.md`](REVIEW-v5.0.2.md)。

## 最新版本（v5.0.1 · 工具链下载源修复）

> 包名 `com.vscodemobile`，versionCode 20，versionName 5.0.1。修复 B 站用户集中反馈的「工具链下载失败 HTTP 403 / 已保存 0 MB」问题（旧 aka.doubaocdn.com 短链失效）：
> - 默认下载源改为 GitHub Release 资产（`k1GIVGUF/vs-code-pe` Releases `toolchain-v3`）+ ghproxy 国内加速镜像，并保留「设置 → 离线工具链 → 工具链下载源」自定义地址；
> - 下载前逐源健康检查（HEAD / Range 探测），全部不可用时直接输出逐源诊断（DNS / 超时 / TLS / HTTP 403 404 410 429 5xx）与三条解决办法；
> - 新源文件大小与旧包不一致时自动清理旧缓存并按新大小分段；支持手动放置 `toolchain_download.pak` 后继续；
> - 注意：作者需要把 `toolchain.pak` 上传到 GitHub Release `toolchain-v3`，否则默认源仍不可用（可用自定义地址替代）。签名问题同 v5.0.0 说明。

## 最新版本（v5.0.0 · Operit Agent 内部融合版）

> 包名 `com.vscodemobile`，versionCode 19，versionName 5.0.0。原有界面与功能全部保留，不重写 UI。
>
> 签名说明：本次构建环境未提供作者原签名 keystore（仓库内仅有 5597b2… 签名的旧 APK，无私钥）。按“禁止重新生成证书”的要求，未生成新证书，当前两个 APK 使用环境自带的 Android Debug 证书（SHA-256 `78a39c5c0c8c18031f79d960b50fddcbcec9820d7d205026ef564a7be10e1f72`）签名，因此**暂时不能直接覆盖安装 v4.9.2**。拿到作者原 keystore 后，用 `apksigner sign --ks <keystore> --ks-pass pass:<密码> --key-pass pass:<密码> --ks-key-alias <别名> --out <新.apk> <原.apk>` 重新签名即可（或把 keystore 放进工程后设置 signingConfig 重新构建）。

### 本次新增：Operit AI 的 Agent 内核、工具系统、记忆、MCP、Skills、工作流

- **Agent 内核**（`com.vscodemobile.agent`）：
  - 同进程、同工作区的多步任务循环：理解任务 → 计划 → 调用工具 → 读取结果 → 发现错误并修正 → 继续 → 交付结果
  - 流式输出、思考过程折叠、停止 / 重试上一轮、后台线程执行、步骤记录、Token 统计与预算上限（Agent 菜单可调）
  - **工作模式**：Ask（只读问答）/ Plan（只出计划）/ Agent（自动规划并执行）/ Code（直接读写代码），AI 面板顶部「模式」按钮切换；支持自定义系统提示词
  - 长对话自动摘要压缩（保留关键文件路径、决策与未完成事项）
- **工具注册表与权限系统**：
  - 每个工具独立 Allow / Ask / Deny，默认 Ask；执行命令、删除、覆盖、Git 提交等危险操作先弹窗展示完整命令 / 路径 / diff，支持本次允许、永久允许、拒绝
  - 工具超时、取消（停止按钮）、异常包装；错误结果回传模型自行修正
  - 内置 40+ 工具：文件读写/精确替换/删除/遍历/搜索/文件信息/TODO 扫描/工作区 ZIP 备份、终端（内置 proot 工具链）、编译运行、Git 状态/diff/提交/日志、web_search / web_fetch（真实联网 + 来源）、设备信息/电池/通知/剪贴板/分享/振动/打开应用、记忆读写检索、计划 update_plan、子智能体 spawn_agent、技能查询
- **上下文管理**：`@file:路径`、`@folder:目录`、`@symbol:关键字`、`@web:URL`、`@current`（当前文件）与 `@相对路径` 自动展开；当前打开文件随提示词注入；图片附件（视觉模型）；会话列表/重命名/置顶/归档/搜索/分支/导出 Markdown/JSON/导入
- **记忆系统**：会话 / 项目 / 用户三层记忆，支持查看、编辑、删除、导入导出、关键词检索（预留向量检索接口）、自动总结会话到项目记忆；自动加载 `.vscodepe/AGENT.md` 项目规则
- **计划与检查点**：`update_plan` 实时任务清单；修改文件前自动创建检查点，一键回滚并通知编辑器刷新
- **Skills**：SKILL.md（frontmatter: name/description/tools），目录 / zip / URL / 粘贴安装，启用 / 停用 / 删除，渐进式加载；内置 7 个技能（编码、调试、重构、测试、安全审计、APK 分析、项目初始化）
- **MCP 客户端**：Streamable HTTP（含 SSE 响应）JSON-RPC 2.0：`initialize`、`tools/list`、`tools/call`、`resources/read`；MCP 管理页（添加/测试/刷新/启停/删除），MCP 工具自动进入工具注册表并遵守权限审批
- **自定义工具包**：`.vcp`（shell / python / js，JSON Schema 参数）注册为 `pkg_<name>` 工具，支持模板变量 `{{param}}`，工具链未就绪时 Python/JS 回退内置运行时
- **工作流**：JSON 编排（tool / llm / condition / loop / confirm 步骤、`{{变量}}` 插值），内置「工作区体检」「代码审查」示例，支持导入导出与一键运行
- **多智能体**：Architect / Coder / Reviewer / Tester / Researcher 五种角色，`spawn_agent` 工具与 Agent 菜单直接派生
- **多模型配置**：模型档案（OpenAI 兼容流式 / Anthropic / Gemini 非流式），Key 池轮换、失败重试、档案回退；摘要/记忆与视觉模型可单独指定；Ollama / LM Studio 填 OpenAI 兼容端点即可
- **语音与多模态**：系统语音识别输入（RecognitionIntent）、TTS 朗读（长按 AI 回复或菜单）、图片选择作为视觉附件
- 新增命令：AI / Agent 相关命令（切换模式、打开 Agent 管理、重试上一轮、新建会话）、更新日志（帮助 → 更新日志与公告 v5.0.0）
- 融合方案、模块对应关系与许可证说明见 [`docs/OPERIT_FUSION.md`](docs/OPERIT_FUSION.md)

### 未完成项

见 [`UNFINISHED.md`](UNFINISHED.md) 的 v5.0.0 章节。

## 最新版本（v4.9.2 · 作者留言隐藏彩蛋 + Vim 退出彩蛋 + GitHub 发布）

> 包名 `com.vscodemobile`，versionCode 18，versionName 4.9.2，签名与旧版一致，可直接覆盖安装旧版并保留工作区、设置与已安装工具链。提供 `arm64-v8a`（64 位）与 `armeabi-v7a`（32 位）两个安装包，约 11–12 MB。

### 本次新增
- **作者留言隐藏彩蛋**：
  - 连续点击顶部标题「VS Code PE」5 次（点到第 3 次会有提示），即可打开「隐藏彩蛋 · 作者留言」。
  - 也可在快速打开（`Ctrl+P`）中输入 `zew`、`k1GIGVUF`、`作者`、`作者留言` 或 `author` 触发；「帮助 → 作者留言（隐藏彩蛋）」同样可打开。
  - 弹窗内可一键跳转 GitHub 给 `k1GIGVUF/vs-code-pe` 点 Star，或直接放一场新年烟花。
- **Vim 退出彩蛋**：在快速打开中输入 `:q`、`:q!`、`:wq` 或 `:x`，会出现「这里是 VS Code PE，不是 Vim」彩蛋项，点击后提示退出失败——来都来了，写两行代码再走。
- 应用内「帮助 → 更新日志与公告（v4.9.2）」同步更新；关于页补充彩蛋说明。
- 完整保留 v4.9.1 / v4.9.0 内容：工作区 ZIP 备份/导入、TODO / FIXME 汇总、最近关闭恢复、跨年烟花彩蛋与新年祝福、年度代码报告、自定义代码片段、32 位安装包与 v4.8.0 32 位补包。

### 公告（过年版）

> 作者回家过年了，不给你们做了！
>
> ……开玩笑的。包已经打好了，32 位的也补上了，年后再见（随缘更新）。祝大家 2027 新年快乐，代码零 Bug，编译一次过。

## 往期版本（v4.9.1 · 工作区 ZIP 备份/导入 + TODO 汇总 + 最近关闭恢复，继续完善 4.9 系列）

> 包名 `com.vscodemobile`，versionCode 17，versionName 4.9.1，签名与旧版一致，可直接覆盖安装 v4.9.0 并保留工作区、设置与已安装工具链。提供 `arm64-v8a`（64 位）与 `armeabi-v7a`（32 位）两个安装包，约 11–12 MB。

### 本次新增（在 v4.9.0 基础上继续完善）
- **工作区 ZIP 备份与导入**：
  - 「文件 → 导出工作区为 ZIP 备份…」：通过系统文件保存器选择保存位置，递归打包当前本地工作区（保留目录结构与修改时间，最多 5000 个文件），适合换机或升级前备份。
  - 「文件 → 从 ZIP 备份导入…」：选择 ZIP 后安全解压覆盖到当前本地工作区（拦截 `..` 与越界路径），导入完成自动刷新文件树与文件栏。
  - 仅支持本地工作区（`workspace` 私有目录），SAF 外部文件夹暂不支持；打包与解压均在后台线程执行。
- **TODO / FIXME 汇总**：新增「查看 → TODO / FIXME 汇总…」，后台扫描工作区文本中的 `TODO / FIXME / HACK / XXX`（忽略大小写，最多 300 条），列表显示 `相对路径 : 行号` 与片段；点击任一条直接打开文件并跳到对应行，支持「复制全部」。
- **重新打开最近关闭的编辑器**：关闭本地标签时自动记录路径（最多 12 个），通过「文件 → 重新打开最近关闭的编辑器」或 `Ctrl+Shift+T` 恢复；已删除的文件会自动跳过。
- 应用内「帮助 → 更新日志与公告（v4.9.1）」同步更新上述条目。
- 完整保留 v4.9.0 内容：跨年烟花彩蛋与新年祝福、年度代码报告、自定义代码片段、32 位安装包与 v4.8.0 32 位补包。

### 公告（过年版）

> 作者回家过年了，不给你们做了！
>
> ……开玩笑的。包已经打好了，32 位的也补上了，年后再见（随缘更新）。祝大家 2027 新年快乐，代码零 Bug，编译一次过。

## 往期版本（v4.9.0 · 2027 跨年彩蛋 + 年度代码报告 + 自定义代码片段 + 32 位安装包）

> 包名 `com.vscodemobile`，versionCode 16，versionName 4.9.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。提供 `arm64-v8a`（64 位）与 `armeabi-v7a`（32 位）两个安装包，约 11 MB。

### 公告（过年版）

> 作者回家过年了，不给你们做了！
>
> ……开玩笑的。包已经打好了，32 位的也补上了，年后再见（随缘更新）。祝大家 2027 新年快乐，代码零 Bug，编译一次过。

### 本次新增
- **跨年彩蛋（2027 新年烟花与祝福）**：
  - 12 月 31 日 ~ 1 月 3 日期间首次启动会自动弹出全屏跨年彩蛋：夜空、星光与持续绽放的烟花（纯 Canvas 绘制，点击夜空任意位置可再放一朵），配随机新年祝福语与 `cout << "2027 新年快乐" << endl;` 彩蛋代码行。
  - 入口：「帮助 → 跨年彩蛋（新年烟花与祝福）」或欢迎页顶部跨年横幅；隐藏口令：在快速打开（`Ctrl+P`）中输入 `2027`、`happy2027`、`happynewyear` 或 `新年快乐`。
  - 彩蛋内可「再放一次烟花（换一句祝福）」、直接跳转「年度代码报告」或「收下 2027 的祝福」。
  - 同一年只自动弹出一次（`new_year_egg_year` 记录），可随时手动重复打开。
- **年度代码报告**：在「文件 → 年度代码报告（2026 年度盘点）…」或彩蛋中打开；后台扫描当前工作区，统计文件数、目录数、总行数、总大小、语言分布 Top 8、最长文件 Top 5、最近打开记录，支持一键复制到剪贴板或调起系统分享。
- **自定义代码片段**：
  - 入口：「编辑 → 管理自定义代码片段…」「编辑 → 新建自定义代码片段…」；新建后自动并入「编辑: 插入代码模板…」列表末尾，点击即可插入当前光标位置。
  - 支持占位符：`${date}`、`${time}`、`${datetime}`、`${year}`、`${filename}`；支持名称、预览、插入与删除，最多保存 60 个片段。
- **32 位 `armeabi-v7a` 支持**：
  - `libvscmcore.so` 同时编译 64 位与 32 位版本，单独产出 `VS-Code-PE-v4.9.0-arm64-v8a.apk` 与 `VS-Code-PE-v4.9.0-armeabi-v7a.apk`，并同步补发 `VS-Code-PE-v4.8.0-armeabi-v7a.apk`。
  - 32 位版可正常使用编辑器与语法高亮、首字母补全、轻量运行时（PocketPy / QuickJS / mini_c）、内置 AI 工作区助手、APK 反编译与编辑、智能编译与重打包签名、应用内按钮插件等。
  - 离线语言工具链（Clang / OpenJDK / Python / Node.js 等）与脚本 API 的 `vscm-api` 客户端仍仅提供 `arm64-v8a` 版本；32 位版在下载工具链、语言环境中心与脚本 API 处会明确提示，不会误下载或崩溃。
- **应用内更新日志与公告**：「帮助 → 更新日志与公告（v4.9.0）」查看本次更新与过年公告；欢迎页新增跨年期间横幅；关于页版本号修正为 v4.9.0 并补充双 ABI 说明。
- 保留 v4.8.0 的全部功能：语言环境一键配置、程序转应用内按钮插件、桌面 VSIX 扩展兼容层、智能编译 APK、V1+V2 双签名、全文搜索/批量替换、默认语法高亮与首字母补全等。

## 往期版本（v4.8.0 · 任意语言环境一键配置 + 程序转应用内按钮插件 + 桌面 VSIX 扩展兼容层）

> 包名 `com.vscodemobile`，versionCode 15，versionName 4.8.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 12 MB。

### 本次新增
- **语言环境中心（一键配置任何语言）**：命令面板 / 主菜单「环境」→「一键配置语言环境（Python / C/C++ / Java 等）…」或「环境: 一键配置全部语言环境」。
  - 内置 12 种语言环境：Python 3（含 pip / numpy / pandas / scipy / pillow）、C/C++（Clang / clang++ / CMake / Make / Ninja / lld）、Java（OpenJDK 21 + javac）、Kotlin 2.5、Node.js / TypeScript（node / npm / esbuild）、Go、Rust（rustc / cargo / rust-analyzer）、Ruby、PHP、Lua 5.4、SQLite 3、Git / Bash。
  - 每个语言独立卡片显示状态与真实版本输出，支持单语言「一键配置 / 重新配置」、顶部「一键配置全部」、「重新检测」以及「自定义命令」检测登记其它命令（如 deno / dotnet / dart）。
  - 一键配置会：检测离线工具链 → 未安装时引导下载（显示进度，支持断点续传）→ 写入统一环境脚本 `~/.vscodepe_env.sh` 并自动挂到 `~/.bashrc` → 用 `command -v` 校验命令存在并执行版本命令 → 记录配置完成标记。
  - 首次使用自动引导下载约 1.0 GB 离线工具链，安装一次后全部语言完全离线可用。
- **程序 → 应用内按钮插件**：把任意脚本 / 程序 / HTML 小工具直接做成应用内插件，插件在主界面标题栏下方显示为圆角按钮，点一下即可运行；也可管理、删除。
  - 入口：「插件: 把当前文件做成应用内按钮插件…」「插件: 导入程序文件做成按钮插件…」「插件: 管理应用内按钮插件…」。
  - 插件存放在 `files/app_plugins/<id>/`，包含 `plugin.json` 清单（name / desc / entry / type / lang）与 `entry/` 入口文件。
  - 支持 Python / JS / TS / Shell / Java / Kotlin / C / C++ / Go / Rust / Ruby / PHP / Lua / SQL 等脚本或程序：运行时在集成终端调用内置工具链真实执行；HTML 工具则在内置 WebView 弹窗中直接打开（支持同目录相对资源）。
  - 也支持导入 `.vcp` / `.zip` 插件包（含 `plugin.json` 或单个脚本/HTML 入口）。
- **桌面 VS Code 扩展（.vsix）兼容层**：命令面板 / 主菜单「插件」→「插件: 导入 VSIX 扩展（电脑版 VS Code 插件）…」。
  - 解包并读取 `extension/package.json`，登记 `contributes.commands`、`snippets`、`languages`、`grammars`、`themes`、`keybindings`、`activationEvents` 与 `main`。
  - 扩展声明的命令自动注入命令面板（「插件」菜单）和主界面标题栏下方插件按钮条，点击后在集成终端用内置 Node.js 执行；还提供「插件: 管理 VSIX 扩展与命令…」查看扩展详情、逐条运行命令、删除扩展。
  - 带 `main` 的 Node 扩展经内置 `vsix_host.js` + `vscode_shim.js` 运行，兼容层覆盖：`commands.registerCommand/executeCommand`、`window.showInformationMessage/Warning/ErrorMessage/QuickPick/InputBox`、`createStatusBarItem`、`createOutputChannel`、`showTextDocument`、`withProgress`、`createWebviewPanel`（安全降级桩）、`workspace.fs.readFile/writeFile/readDirectory/stat/...`、`workspace.getConfiguration`、`workspace.openTextDocument`、`workspace.applyEdit`（WorkspaceEdit 的 replace/insert/delete）、`workspaceFolders`、`Uri`、`Position/Range/Selection/Location/Diagnostic`、`EventEmitter/Disposable`、`ExtensionContext`（subscriptions / globalState / workspaceState / storagePath 等）、常用枚举常量；未知 API 返回安全降级桩避免直接崩溃。
  - 声明式资源（snippets / languages / grammars / themes）已解包到扩展目录并登记数量，但编辑器暂不替换桌面主题与 TextMate 语法（见 `UNFINISHED.md` 的如实说明）；不保证所有桌面插件 100% 兼容，尤其是依赖 Webview 完整渲染、Language Server、原生模块的插件。
- 保留 v4.7.0 的全部功能：智能编译 APK、V1+V2 双签名、全文搜索/批量替换、Manifest 快捷修改、默认语法高亮与首字母补全等。

## 往期版本（v4.7.0 · 一键智能编译 APK + V1/V2 双签名 + 全文搜索/批量替换 + Manifest 快捷修改增强）

> 包名 `com.vscodemobile`，versionCode 14，versionName 4.7.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11.5 MB。

### 本次新增
- **一键智能编译 APK**：点击「智能编译 APK」后自动识别 APK 原条目与全部覆盖条目的语言/文件类型，并按类型路由到内置编译器或校验器：
  - XML / AndroidManifest.xml 文本 → 编译为二进制 AXML（BinaryXml.encode），二进制 AXML → BinaryXml.decode 结构校验；
  - JSON → org.json 解析校验并格式化写回；
  - Smali → 语法检查（`.class` / `.method` 与指令助记符校验，统计类/方法/指令数）；
  - DEX → 魔数 + DexFile 结构校验；
  - resources.arsc → ResourceTable 解析校验；
  - `.so` → ELF 头 / 位数 / 架构（AArch64）校验；
  - 文本与源码（Java/Kotlin/C/C++/Python/JS/TS/Shell 等）→ 严格 UTF-8 校验后直通；
  - 图片 / 字体 / 媒体等其余二进制条目按原样直通。
  - 输出按语言分类的统计表（类型 | 总数 | 覆盖 | 编译/校验 | 编译器/处理器），含覆盖条目逐项明细，完成后合并条目、重打包并签名。
- **V1 + V2 双签名**：新增纯 Java 的 APK Signature Scheme v2 签名块生成（`ApkSignerV2`），先 JAR V1 签名，再计算三节分块 CHUNKED_SHA256 摘要并用项目 RSA 密钥做 SHA256withRSA 签名，写入 APK Signing Block（0x7109871a），重建 ZIP 中央目录与 EOCD；`apksigner verify` 验证 v1 + v2 均通过，未做 v3 签名。
- **跨条目全文搜索**：反编译管理器新增「全文搜索」，一次扫描 APK 内全部可读文本条目（跳过 DEX / AXML / ELF / 图片字体媒体 / ZIP / 二进制与超大条目），输出 `条目:行号: 片段`，最多显示 300 条匹配。
- **跨条目批量替换**：新增「批量替换」，支持忽略大小写，按字面量匹配并写入对应覆盖条目，逐项报告替换次数，执行「智能编译 APK」后生效。
- **Manifest 快捷修改增强**：从 5 项扩展到 8 项，新增「设置应用名（android:label 字面量）」「设置版本名（android:versionName，无则自动插入）」「添加权限（uses-permission，校验合法并去重）」。
- 保留 v4.6.1 的默认语法高亮、当前行高亮与首字母补全（输入 `c` 即列出 `cout / cin / class ...` 并可直接点选）。

## 往期版本（v4.6.1 · 恢复语法高亮默认开启 + 首字母补全联想 + 圆角补全浮窗）

> 包名 `com.vscodemobile`，versionCode 13，versionName 4.6.1，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11.5 MB。

### 本次修复与新增
- 恢复语法高亮与当前行高亮：默认开启（v4.6.0 误关闭，v4.6.1 升级时自动迁移恢复；仍可在设置中手动关闭）。
- 首字母自动补全：输入任意 1 个字母即弹出候选列表（例如输入 `c` 列出 `cout / cin / class / const / char / continue / catch` 等），上下滑动查看最多 40 项、一屏显示 12 项，点击直接插入；不同语言内置常用标准库/内建名字（C/C++、Java、Python、JS/TS、PHP、Go、Rust），并继续结合文档中已出现的标识符按前缀优先排序。
- 补全弹窗圆角提升至 10dp，增加内边距与可滚动滚动条，与整体圆角 UI 风格统一。
- 语言文件图标保持 MT 式中性深灰圆角徽标。

## 往期版本（v4.6.0 · 悬浮窗调度桥 + 高级 APK 工具 + 快速打开滚动条 + 首次启动作者简介）

> 包名 `com.vscodemobile`，versionCode 12，versionName 4.6.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11.5 MB。

### 新增能力
- 脚本/程序悬浮窗调度桥 `vscm-win`：脚本或应用可直接创建、更新、移动、缩放、调透明度、隐藏、关闭 APP 悬浮窗；`vscm-api win <子命令> ...`，子命令：`show / update / append / move <x> <y> / size <dp> / alpha <0-100> / hide / reveal / close / closeall / list`；悬浮窗常驻可拖动，需授予悬浮窗权限。`vscm-api` 静态客户端同步重编，帮助文本已更新。
- 「快速打开」文件选择页升级：打开时一次性缓存工作区文件，过滤上限默认 3000（Prefs 支持 500–10000）；弹窗加高（最高约 66% 屏高）；右侧新增可拖动快速滚动条 `FastScroller`，文件多时按住滑块快速定位。
- 反编译管理器新增「高级工具」分组（6 项）：壳特征检测（360 加固 / 腾讯乐固 / 梆梆 / 爱加密 / 阿里聚 / 百度 / 娜迦 / 几维 / 顶象 / 通付盾等 10 条规则）、隐私扫描（URL / IP / 邮箱 / 密钥与敏感关键词）、体积分析（分类汇总 + ABI 细分 + Top20 条目）、签名校验（JarFile 实测 V1 摘要一致性）、图标提取（导出 PNG/WebP，资源名被混淆时回退最大 res 图片）、APK 信息 JSON（含覆盖/删除列表）。
- 修复 V1 证书解析：CERT.RSA 为 PKCS#7 封装时也能提取内嵌证书，正确显示签名版本、证书 Subject / 有效期 / SHA-256。
- APK 条目编辑新增「从文件导入覆盖…」「导出条目到文件…」：导入 `.xml` 文本自动编译为二进制 AXML，其余类型按原始字节覆盖；导出优先使用当前覆盖内容。
- MT 管理器式纯文本显示（v4.6.1 已恢复默认开启语法高亮）：编辑器语法高亮与当前行高亮默认关闭（设置中可随时开启，命令面板支持「查看: 切换语法高亮」）；文件语言图标改为统一中性深灰圆角徽标，不再彩色高亮。
- 首次安装启动弹一次作者简介：显示作者 zew / GitHub k1GIVGUF / 哔哩哔哩 zeiwu，提供「去 GitHub 点 Star」按钮直达仓库，点「以后再说」或关闭后不再弹出（`github_intro_shown`）。
- 信息密度优化：反编译管理器按钮高度、间距与卡片留白进一步压缩，同屏可显示更多功能。

## 往期版本（v4.5.0 · 编译 APK + 语言文件图标）

> 包名 `com.vscodemobile`，versionCode 11，versionName 4.5.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11 MB。

### 新增能力
- 编译 APK：反编译管理器新增「编译 APK」按钮，一键执行「文本 XML 覆盖 → 编译为二进制 AXML → 合并条目 → 重打包 → V1 签名」，输出编译报告（已编译 XML 数、产物路径、大小、SHA-256）。
- 文本 XML 自动编译：在「APK 条目编辑」或 XML 覆盖中保存以 `<` 开头的文本 XML 时，自动调用内置 BinaryXml 编译器生成二进制 AXML 写入覆盖，避免把纯文本 XML 直接塞进 APK 导致解析失败；「保存覆盖」提示会说明「已编译为二进制 AXML」。
- 文件语言图标：资源管理器文件树、编辑器标签栏、侧栏文件列表统一按扩展名自动识别语言/类型，在文件名前显示圆角语言标识图标（JAVA / KT / PY / JS / TS / C / C++ / GO / RS / SMALI / XML / MAN / APK / DEX / ARSC / JSON / MD 等 70 余种，AndroidManifest.xml 单独标 MAN，未知类型显示 FILE）；图标按类型配色，亮色底自动改用深色字。

## 往期版本（v4.4.0 · 反编译管理器硬功能增强）

> 包名 `com.vscodemobile`，versionCode 10，versionName 4.4.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11 MB。

### 反编译管理器新增能力（8 项）
- 条目删除：在「APK 条目编辑」页可把任意条目标记删除（记入项目 `deleted.txt`，禁止删除 AndroidManifest.xml / resources.arsc），重打包时从产物中移除；可随时「取消删除」恢复，原 APK 不变。
- AXML 查看器：输入 APK 内任意二进制 XML 条目名（如 `res/layout/activity_main.xml`），解码为带属性 ID 注释的 XML 文本；非 AXML 条目自动降级为十六进制预览。
- 资源查询：按 `0x7f…` 资源 ID 精确解析，或按名称 / 类型 / 值关键字过滤 `resources.arsc`（最多显示 800 条）。
- Manifest 快捷修改：一键开启 `debuggable=true`、`versionCode +1`、`allowBackup=false`、`usesCleartextTraffic=true`，或移除全部 `uses-permission` / `uses-permission-sdk-23` 声明，应用后点击「保存覆盖」回编。
- 签名证书设置：自定义证书 CN、O（组织）、有效期 1–50 年、密钥长度 2048 / 4096 位，保存后清除旧密钥并立即重新生成自签名证书并显示 Subject / 有效期 / 指纹。
- 还原所有修改：一键清空条目覆盖、删除列表与 Manifest 二进制覆盖。
- 类详情新增「Java 签名视图」：字段与方法按 Java 风格签名展示（访问修饰符、类型、参数列表、构造方法与静态初始化块）。
- 报告页新增「另存为文件…」（SAF 保存 txt）与「分享文本」（系统分享面板），保留复制按钮。

## 往期版本（v4.3.0 · 圆角界面 + 编辑精调 + 反编译管理器增强）

> 包名 `com.vscodemobile`，versionCode 9，versionName 4.3.0，签名与旧版一致，可直接覆盖安装旧版并保留工作区与已安装工具链。安装包约 11 MB。

### 界面（圆角与去 AI 味）
- 全局圆角：所有 AlertDialog 使用圆角主题（`res/values/themes.xml` → `RoundDialogTheme` + `res/drawable/bg_round_dialog.xml`）；卡片 / 按钮 / 输入框 / 活动标签页 / 侧栏搜索框 / 欢迎页卡片统一使用 `Theme.roundBg()` 圆角背景；设置中新增「界面圆角 0–16 dp」滑块，保存后重建界面生效。
- 原「APK 逆向工作室」更名为「APK 反编译管理器」，菜单分组改为「APK」，「逆向雷达」改为「特征扫描」；欢迎页、命令面板、帮助与免责声明文案同步更新；移除荧光色标题与大段说明，改为「分析 / 编辑 / 打包与签名」三组紧凑按钮网格 + 项目统计卡片（包名、类/方法/字段/字符串、DEX、minSdk/targetSdk、权限与组件数、ABI、签名版本、覆盖条目数）。

### 反编译管理器新增工具（6 项）
- 类浏览器：按关键字过滤 DEX 类（最多显示 500 个），点开查看类结构与字段列表，并反编译单个类的 Smali 指令。
- 字符串提取：汇总全部 DEX 字符串池，支持 http / key / token 等关键字过滤，去重输出最多 1500 条到报告页。
- DEX 概览：逐个 DEX 统计类 / 方法 / 字段 / 字符串数量与合计。
- 签名信息：签名方案（V1 / V2 V3 签名块）、证书 Subject / Issuer / 有效期 / SHA-256、META-INF 签名条目清单。
- 权限与组件：普通 / 危险权限标注、导出组件清单、组件类型统计、debuggable / allowBackup / cleartext 标记。
- 清理历史项目：删除私有目录内的全部历史项目（需确认，不可撤销）。

### 主程序精调（设置 → 外观与编辑精调）
- 界面圆角半径（0–16 dp）；
- 编辑器字体：系统等宽 / 内置 JetBrains Mono Regular / Medium / Bold；
- 当前行高亮开关；
- 自定义行高倍率 1.15–1.85（不勾选时跟随紧凑模式 1.24 / 1.55）；
- 命令面板新增：`查看: 切换当前行高亮`、`查看: 选择编辑器字体…`、`查看: 调整行高倍率…`。

### 内置字体与体积说明
- 新增 `assets/fonts/`：JetBrains Mono Regular / Medium / Bold（SIL OFL 1.1）与思源黑体 `NotoSansSC-Regular.otf`（SIL OFL 1.1，用于反编译管理器界面文字）。
- APK 从 3.9 MB 增至约 11 MB，增量全部来自内置字体，没有加入与功能无关的填充文件。

## 最新版本（v4.1.0 · 内置 AI 工作区助手 + APK 反编译管理器）

> 应用名称、版本号 `4.1.0`（versionCode 7）、包名 `com.vscodemobile` 与桌面图标均保持不变，可直接覆盖安装旧版并保留工作区与已安装工具链；原 v4.1.0 的编辑器、终端、工具链与 APK 反编译管理器等功能全部保留。

### 内置 AI 工作区助手（随应用一体提供，打开即用，无需安装第二个软件）

- **一体化形态**：AI 面板是应用内的原生分屏组件，与 VS Code PE 同一个 APK、同一个进程、同一套工作区数据；不内置第二个 APK，不调起系统安装器，不采用反向代理、WebView / 浏览器，也不需要用户在两个应用之间来回切换或当“传话筒”。
- **入口与 UI**：标题栏扳手图标右侧的 AI 图标（欢迎页也有「内置 AI 工作区助手」卡片；命令面板提供「AI: 打开 / 收起内置 AI 工作区助手」「AI: 配置模型与 API 端点」）。点击后上半部分编辑区压缩、下半部分展开 AI 面板；中间分隔条可上下拖动调整比例（松手自动记住，单击恢复 50/50）；再次点击 AI 图标或按返回键收起。图标展开时为蓝色。
- **直接操作当前工作区**：AI 绑定当前本地工作区根目录与当前编辑器里打开的文件（相对路径随标签切换同步更新），通过 OpenAI 兼容的工具调用直接执行 `list_files` / `read_file` / `search_code` / `write_file` / `replace_in_file`：
  - 修改已有文件优先做精确局部替换，新文件或重写才整文件写入；
  - 每次改动在对话中实时显示 diff，并支持一键撤销；
  - AI 写入磁盘后，若当前标签没有未保存编辑会自动刷新编辑器内容并提示，文件树同步刷新；若当前标签有未保存编辑，则保留用户内容不覆盖，避免丢失手工修改。
- **模型配置**：点击 AI 面板右上角设置，可填写任意 OpenAI 兼容端点（只填 Base URL 会自动补全路径）、API Key、模型名与额外请求头；支持流式输出、推理内容折叠展示、多轮工具调用（单轮最多 12 轮）与会话持久化。API Key 仅保存在本机应用私有存储（`vscode_mobile` SharedPreferences）。
- **快捷动作**：AI 面板输入框上方新增一排快捷标签——「解释当前文件」「检查并修复」「补全注释」「生成 README」，点一下自动填入对应指令并发送；命令面板也新增了同样的四项 `AI:` 命令，不用手动输入长提示词。
- **工作区兜底**：当前打开的是 SAF 外部文件夹时，AI 使用应用私有目录 `files/workspace` 作为本地工作区，并在首次提示；普通本地工作区直接绑定该目录。
- **体积说明**：本版已移除早期试验性的 386 MB Operit 安装包资产与安装器，发布 APK 约 3.7 MB。
- **声明**：AI 生成或修改的代码、命令与文件可能不准确或不完整，使用前请自行审阅、测试并备份；第三方模型服务的费用、额度、数据与隐私责任由使用者自行承担。

### APK 反编译管理器（原 v4.1.0 功能，全部保留）

- 欢迎页与主菜单保留「逆向」入口，内置 **APK 反编译管理器**：APK 反编译管理器 + APK 编辑器，纯 Java 核心引擎，不依赖外部 apktool / jadx，全部在应用私有目录离线完成。
- **APK 解剖报告**：解析包名、版本、应用名、min/target/compile SDK、ABI、权限与危险权限、导出组件、Native ABI、ZIP 条目、DEX/类/方法/字段/字符串计数、V1 证书与 v2/v3 签名块状态，支持输出 SHA-256 / MD5。
- **特征扫描**：Manifest 风险面（debuggable / allowBackup / cleartext / 导出组件 / 危险权限）、DEX 字符串池敏感特征聚类（动态加载、反射、命令执行、Hook 框架、注入框架、WebView、加解密、网络、Socket、Root 探测等）与 URL / IP 提取；结果用于静态线索审计，不代表实际调用次数或恶意判定。
- **Manifest 编辑器**：将二进制 AndroidManifest.xml（AXML）解码为可读 XML 文本，保留 `vscm-resmap` / `vscm-attrtypes` 元数据注释，编辑后回编为二进制覆盖，支持还原原始 Manifest。
- **Smali 反编译**：解析多 DEX 的类、字段、方法并输出 `.smali` 指令级文本，跳过 packed-switch / sparse-switch / fill-array-data payload 数据区；提供 DEX 字符串、类、方法、字段搜索。
- **全量解包与资源表解析**：解包 APK 内全部条目到 `work/unpacked`；解析 `resources.arsc` 的全局字符串池、包名与资源项（如 `@color/...`、`@string/...`）。
- **APK 条目编辑器**：列出版本内所有 ZIP 条目，文本条目可直接编辑为 UTF-8 覆盖；二进制条目可十六进制预览并替换为 UTF-8 文本覆盖；支持新增条目、清除覆盖、还原原始。
- **双包对比**：对比权限、导出组件、Native ABI、ZIP 条目新增/删除/修改、DEX 类集合与统计变化。
- **重打包并签名**：合并 Manifest 与条目覆盖后重新生成 APK，去除旧签名并使用项目专属 RSA 2048 自签证书生成 V1（JAR）签名；支持导出 / 另存为签名包。
- **边界与限制**：仅生成 V1 签名，Android 11+ 部分设备要求 V2/V3；Smali 输出为静态指令级可读文本，不保证直接重汇编；复杂资源与混淆代码可能限制解析；不提供将资源反编译为 Java 源码的能力。
- **免责声明**：APK 反编译管理器仅用于学习研究、自有应用调试与已获授权的安全审计，禁止未授权逆向、破解、篡改或分发他人应用。

### 上一版本（v4.0.0 · VS Code PE）

- 应用名称正式更改为 **VS Code PE**（版本号 `4.0.0`，versionCode 6），包名保持 `com.vscodemobile`，可直接覆盖安装旧版并保留数据与已安装工具链。
- 桌面图标与欢迎页 Logo 使用桌面版 Visual Studio Code 风格的蓝色折叠带标志。
- 界面与提示文案已移除全部表情符号，统一为正式、简洁的说明文字。
- 欢迎页重构为「开始 / 最近打开 / 入门」三段式纯文字布局。
- 其余功能与 v3.0 保持一致：约 3.6 MB 轻量 APK、首次启动按需下载离线工具链、4 线程加速与断点续传、界面密度与布局自定义、长按文件编译、桌面脚本快捷方式、类 Termux:API 脚本能力。

### v3.0 功能摘要（全部保留）

1. **精简安装包 + 一次性下载解压工具链**：APK 不内置 1 GB `toolchain.pak`；首次进入弹窗询问是否下载离线语言工具链；点击「立即下载并安装」后依次完成 4 线程分段下载（断点续传、双 CDN 镜像、可自定义源）、gzip 校验、流式解压到 `files/usr`、清理压缩包；旧版已安装的工具链直接识别。
2. **信息密度与布局自定义**：默认 `uiScale = 0.88` 与紧凑行距；可调界面缩放、侧边抽屉宽度、文件栏宽度、终端/问题面板高度、文件栏左右停靠。
3. **长按文件菜单**：编译并运行、创建桌面快捷方式、复制路径、重命名、删除；脚本快捷方式点击后直接由内置 bash 运行。
4. **脚本 API（类 Termux:API）**：`vscm-toast` / `vscm-notify` / `vscm-vibrate` / `vscm-clipboard` / `vscm-battery` / `vscm-open` / `vscm-share` / `vscm-overlay` / `vscm-overlay-status`，仅监听本机回环并使用随机令牌校验。
5. **专业化的界面**：桌面版 Visual Studio Code 风格图标；无表情符号；正式说明文案。

---

## 历史版本（v2.0.0 · 内置语言编译器版，约 1 GB 离线工具链）

> 原则：**原有功能全部保留，不删除、不弱化；只修 Bug 并新增能力。**

### 1. 内置真实语言编译器 / 运行时（离线，无需联网）
APK 内置 `assets/toolchain.pak`（gzip 压缩的 tar）（约 1 GB，解压后约 2.8 GB），首次启动自动解压到应用私有目录 `files/usr`（Android 10+ 无法执行可写目录程序，因此 `targetSdk` 固定为 28，与 Termux 相同；借助内置 `proot` 将 `/data/data/com.termux/files/usr` 映射到私有前缀，所有写死前缀的 Termux 二进制均可直接运行）。

| 类别 | 内置内容 |
| --- | --- |
| C / C++ | **Clang / LLVM 21**（`clang` / `clang++` / `cc` / `c++`）、lld、binutils、`clang-format`、`clang-tidy`、CMake、Make、Ninja、pkg-config |
| JVM | **OpenJDK 21**（`java` / `javac` / `jar` / `javap` / `jshell`）、**Kotlin 2.5**（`kotlinc` / `kotlin`）、Gradle、Maven |
| Python | **Python 3**（`python3` / `pip3`）+ numpy、pandas、scipy、pillow |
| JavaScript / TS | **Node.js**（`node`）+ npm、npx + **esbuild**（可直接编译运行 `.ts/.tsx/.jsx`） |
| 系统语言 | **Go**（`go`）、**Rust**（`rustc` / `cargo` / `rustfmt` / `rust-analyzer`）、**Ruby**（`ruby`）、**PHP**（`php`）、**Lua 5.4**（`lua54` / `lua`）+ `lua-language-server` |
| 数据库 / 文本 | **SQLite 3**（`sqlite3`）、`ripgrep`、`jq`、`file`、`tree`、`zip/unzip`、`wget` |
| 版本控制 / Shell | **Git**（`git`）、**Bash**（含 bash-completion）、coreutils、proot |

- **首次启动**：自动弹出不可取消的解压进度对话框（显示已解压 MB 与当前文件），完成后 Toast 提示；设置 / 欢迎页 / 命令面板均可进入「内置工具链自检」查看每个编译器版本，也可「重新解压」修复损坏。
- **执行方式**：集成终端优先走 `ToolchainManager.process()`（内置 Bash + proot）；工具链未就绪时自动等待（最多 300 秒），解压失败则回退到原 `/system/bin/sh`，**不破坏原有终端**。
- **保留原有内置解释器**：PocketPy（Python）、QuickJS（JavaScript）、自研 `mini_c`（C/C++/Java 子集）继续保留，工具栏 `▶` 仍可秒级运行；新增工具栏 **🔧 编译按钮**与命令「运行: 使用内置真实编译器运行当前文件」调用真实工具链。

### 2. 真实编译 / 运行支持（工具栏「编译」按钮或命令面板）
- 支持语言：**C、C++17（Clang）· Java 21 · Kotlin · Python 3 · JavaScript · TypeScript/TSX（esbuild）· Go · Rust · Ruby · PHP · Lua 5.4 · SQL（SQLite）· Bash**
- 每条命令自动在文件所在目录执行，例如：
  - `cc hello.c -o hello.out && ./hello.out`
  - `javac -encoding UTF-8 Main.java && java -cp . Main`
  - `kotlinc Hello.kt -include-runtime -d Hello.jar && java -jar Hello.jar`
  - `go run hello.go` · `rustc hello.rs -o hello.out && ./hello.out`
  - `esbuild demo.ts --outfile=demo.js && node demo.js`
  - `sqlite3 :memory: < query.sql`
- 终端快捷命令条新增：`clang --version`、`python3 --version`、`node -v`、`go version`、`rustc --version`、`git status`。
- 语言模式/运行对话框：Go、Rust、Ruby、PHP、Lua、Kotlin、SQL 等不再提示“未内置运行时”，而是直接提供「编译并运行」。

### 3. 新增语言高亮与大纲（C++ 核心 `core.cpp`）
- 新增语法高亮：**Go、Rust、Ruby、PHP、C#、Kotlin、Swift、Lua、Dart、R、SQL、YAML、TOML**（共 24 种语言模式）。
- 新增扩展名识别与文件类型：`.go/.rs/.rb/.php/.cs/.kt/.kts/.swift/.lua/.dart/.r/.sql/.yml/.yaml/.toml/.vue/.svelte` 及 `Gemfile`、`Rakefile`、`go.mod`、`go.sum`、`Cargo.toml`、`pyproject.toml`、`Pipfile` 等。
- 新增大纲解析：Go / Rust / Ruby / PHP / Kotlin / C# / Lua / Swift / R 的类、函数、结构体、接口、方法等符号。
- 语言选择器去重；新增语言不再强制联网下载语言包（原按需下载入口仍保留在扩展面板，作为可选配置）。

### 4. 真实 Git 面板（内置 git，全程离线）
- 源代码管理面板新增「Git 更改」：显示当前分支、真实 `git status --porcelain` 变更列表（修改 / 新增 / 删除 / 未跟踪 / 重命名）、未初始化提示与工作树干净提示。
- 点击任意更改项：打开对应文件并在输出面板显示真实 `git diff`（未跟踪文件用 `diff --no-index /dev/null`）。
- 新增命令：**Git: 初始化仓库 · 查看工作树状态 · 查看当前文件差异 · 暂存全部并提交… · 查看提交历史**（提交使用本地默认身份 `VS Code Mobile <vscode-mobile@local>`，`safe.directory='*'` 兼容私有目录）。
- 原「未保存的更改」列表与本地历史时间线继续保留。

### 5. 正则查找 / 替换
- 查找栏新增 **`.*` 正则开关**：支持捕获组替换（`$1`、`${name}`）、`[] () ? + * ^ $` 等正则语法；正则非法时在查找栏显示错误提示，不崩溃。
- 原大小写（Aa）、全词（ab）、字面量查找、替换全部、匹配计数完全保留。

### 6. 格式化与预览（向桌面版靠拢）
- **编辑: 格式化文档**（`Shift+Alt+F`）：
  - JSON：内置递归下降美化器，保留键顺序，格式化失败时明确提示错误；
  - C / C++ / Java / JS / TS / Kotlin / C# / Go / Rust：调用内置 **clang-format**（LLVM 风格、4 空格缩进、不限制行宽）；
  - 其他语言：安全清理行尾空白并保证末尾换行，不会破坏代码。
- **查看: 预览 Markdown / HTML**：内置 WebView 实时渲染，深色主题；Markdown 支持标题、粗体/斜体、行内代码与代码块、列表、引用、链接、图片、分隔线。

### 7. 新增示例文件与体验修复
- 示例工作区新增：`hello.go`、`hello.rs`、`hello.rb`、`hello.php`、`hello.lua`、`Hello.kt`、`demo.ts`、`query.sql`、`config.yaml`、`Cargo.toml`（`SAMPLE_VERSION` 升至 4，自动补入旧工作区）。
- 修复：工具栏/侧边栏的「编译」入口原先缺失；`cd xxx && 命令` 被误判为纯 `cd`；语言选择器重复项；打开新语言文件被强制设为纯文本并弹出下载框；设置项增多后可滚动；Git 状态刷新阻塞问题（异步线程 + 合并刷新）。
- 关于页、欢迎页、设置页同步更新版本与入口。

### 8. 新增命令一览（命令面板 `>`）
- 运行: 使用内置真实编译器运行当前文件
- 工具链: 自检内置编译器与版本… / 重新解压内置工具链…
- Git: 初始化仓库 / 查看工作树状态 / 查看当前文件差异 / 暂存全部并提交… / 查看提交历史
- 编辑: 格式化文档 / 查看: 预览 Markdown / HTML

---

## 本次更新（v1.1，安装包 `/workspace/vscode-mobile-arm64-v8a.apk`）

### 1. 内置运行时与「可编译产物」（无需联网即可运行）
- C++ 核心（`libvscmcore.so`）内置四个运行时，编辑器中点 `▶` 或命令「运行: 运行当前文件（内置编译器）」即可直接运行：
  - **Python**：PocketPy 解释器（f-string、列表/字典推导、类、异常、常用标准库子集）
  - **JavaScript**：QuickJS 引擎（ES2020 语法、JSON、Math、数组高阶函数）
  - **C / C++ / Java**：自研 `mini_c` 解释器（变量、函数、递归、数组、指针、结构体、类与 `System.out.println`、`cout`/`printf` 等）
- 示例工作区自带 `hello.py` / `hello.c` / `hello.cpp` / `demo.js` / `Main.java` 等可直接运行的样例；旧示例通过 `SAMPLE_VERSION` 自动升级覆盖。

### 2. 静态分析：红色波浪线 + 内存问题
- 每次编辑后自动扫描当前文件，C/C++ 专项检查：**空指针解引用（null-deref）**、**内存泄漏（memory-leak）**、**重复释放（double-free）**、未初始化变量、数组越界等。
- 问题位置在编辑器中以**红色波浪线**标出、行号旁红点、缩略图红色标记；「问题」面板逐条列出 `memory-leak / null-deref / double-free` 及行列号，状态栏显示 `⊗ N 个错误 ⚠ N 个警告`。

### 3. 左侧停靠式文件栏（像电脑版一样快速切换文件）
- 活动栏新增「文件」图标，编辑区左侧常驻 **116dp 文件栏**（可收起/展开）：
  - 上半部分「已打开」：所有标签、未保存圆点、当前标签高亮，点击切换、点 × 关闭
  - 下半部分「工作区」：工作区文件列表（含语言图标/相对路径），点击即开
  - 头部 `⌕` 快速打开、`«` 收起；底部 `＋ 新建文件`
- 打开欢迎页 / 侧边栏 / 软键盘弹出时自动让位隐藏，关闭后恢复；缩略图宽度随之自适应（40dp / 60dp）。

### 4. 编码快捷符号栏
- 编辑区底部横向滚动符号栏：`⇥ {} () [] ; : = " ' <> -> :: # // /* && || == != ++ -- _ * & ! | ~ ? ↵ 撤销 重做 保存`，一键插入，长代码输入提速。
- 可在设置 / 命令面板中开关。

### 5. 插件系统（多语言、模板市场、网址下载、本地导入）
- 插件为脚本文件（Python / JS / Shell / C / C++ / Java 等，按扩展名自动识别），带 `@name/@version/@author/@tags/@description` 元信息。
- **9 个示例/模板插件**：Python 问候、JS 行数统计、Shell 工作区信息、Python 词频统计、JS 文本转大写、Shell 系统信息、Java 九九乘法表、C++ 斐波那契、Python 括号检查。
- **插件市场**：内置模板列表，点选即安装；**从网址下载**（输入 URL → 弹窗询问是否下载 → 下载并识别语言，`raw.githubusercontent.com` 自动回退 jsDelivr 镜像）；**导入本地插件文件**（SAF 文件选择器）。
- 扩展面板显示版本 / 作者 / 标签，支持 运行 / 编辑 / 删除；命令面板 `>` 中也可直接「插件: 运行 … / 编辑 …」。

### 6. 按需下载语言包
- 支持语言包列表（Go / Rust / Ruby / PHP / Kotlin / Swift / SQL / Lua 等），本地未安装时弹出确认框询问是否下载；下载走 GitHub raw，失败自动回退 jsDelivr 镜像；下载后写入 `files/langpacks/<lang>.json` 并立即生效。
- 应用内置 Mozilla 113 张根证书（`assets/cacert.pem`），通过自建 `SSLContext` 校验证书，不依赖系统代理/旧版 TLS 栈。

### 7. 编辑体验与输入修复
- **输入法修复**：输入框改为普通文本类型 + 禁用联想纠错，解决安全键盘慢、不能粘贴、长按无菜单的问题；完整支持 `performContextMenuAction`（复制/剪切/粘贴/全选）与 `Ctrl+C/X/V/A`。
- **选区操作栏**：改为编辑区内自绘（复制 / 剪切 / 粘贴 / 全选），不依赖系统 ActionMode，双击选词/长按选词后必定出现。
- **自动保存**：停止输入 1.2 秒后自动保存（可关闭）。
- **紧凑模式**：行高从 1.55× 降至 1.24×，同屏多显示约 25% 行数（可开关）。
- **字号调节**：命令面板 / 设置中一键增大/减小字号。

### 8. 新增命令（命令面板 `>` 中搜索）
- 编辑：插入代码模板（10 种语言骨架）、插入当前日期时间、清除行尾空格、复制整个文件内容、选中文本转大写/小写、**排序选中行（升序/降序）**、**删除选中行中的重复行**、**统计选中文本…**、**在当前行上方/下方插入空行**。
- 文件：工作区统计（文件数/目录数/总大小/总行数/按扩展名分布）、最近打开的文件、**复制当前文件路径**。
- 查看：切换左侧文件栏、切换快捷符号栏、切换紧凑模式、增大/减小字号。
- 转到：**跳转到文件顶部 / 底部**。
- 插件：插件市场与示例插件、从网址下载安装插件、导入本地插件文件。
- 终端：长按输出面板可「复制全部内容 / 清空面板」。

---

## 一、功能清单

### 界面（对照 VS Code）

| VS Code 元素 | 本应用实现 |
| --- | --- |
| 标题栏 | 主菜单（☰ 文件/编辑/选择/查看/转到/运行/终端/帮助）+ 标题 + 撤销 / 重做 / 保存 / 命令面板（⋮） |
| 活动栏 | 资源管理器 / 搜索 / 源代码管理（红点徽标）/ 运行和调试 / 扩展，**设置固定底部**（6 项，图标随高度自适应） |
| 侧边栏 | 抽屉式滑出（带遮罩，272dp）：资源管理器（文件树 + 底部 大纲 / 时间线）、搜索、源代码管理、运行和调试、扩展 |
| 标签栏 | 多标签、活动标签顶部蓝条、未保存铅笔标记、已保存显示关闭 ×、自动滚动到当前标签 |
| 面包屑 | `工作区 › src › Main.java › 当前符号`（符号取自大纲） |
| 编辑区 | 行号、折叠箭头、当前行高亮、选区、光标闪烁、括号匹配框、缩进参考线、匹配词高亮、缩略图（Minimap）、右侧滚动条 |
| 查找 / 替换 | 查找栏 + 替换行、匹配计数、上一个 / 下一个、Aa 大小写、ab 全词、全部替换 |
| 底部面板 | 4 个标签：问题（括号诊断 + 文件统计）/ 输出（打开·保存·终端日志）/ 调试控制台 / 终端 |
| 状态栏 | 工作区、问题计数 `⊗ N ⚠ 0`、终端开关、行:列、缩进、编码（UTF-8）、行尾（LF/CRLF，可点切换）、语言模式（可点切换） |
| 欢迎页 | Logo、"开始"（新建 / 打开文件 / 打开文件夹 / 示例工作区）、"最近打开"、"入门" 4 张卡片（命令面板 / 快捷键 / 设置 / 终端） |
| 命令面板 / 快速打开 | 统一输入框：`>` 命令、`@` 符号、`:` 行号、普通输入文件名；Fuzzy 过滤，列表项带副标题与快捷键 |
| 主菜单 | ☰ 打开 8 组菜单（文件 / 编辑 / 选择 / 查看 / 转到 / 运行 / 终端 / 帮助），每组列出对应命令与快捷键 |

### 编辑器能力

- **语法高亮**：C/C++、Java、Python、JavaScript/TypeScript、JSON、HTML/XML、CSS、Markdown、Shell、Properties、纯文本
  - 关键字 / 控制流 / 类型 / 字符串 / 注释 / 数字 / 函数名 / 变量 / 预处理 / 注解 / 标签 / 属性 / 常量 / 链接 共 17 种 token 类型
  - 启发式：`PascalCase` → 类型色，`ALL_CAPS` → 常量色，`name(` → 函数色
- **代码折叠**（C++ `foldingRanges`）
  - 括号块 `{ } [ ] ( )`（跳过注释与字符串）；Python / Shell / Properties 按缩进块（Python 需行尾 `:`）；Markdown 按 `#` 标题层级
  - 点击行号右侧 `>` / `v` 折叠或展开；折叠后行尾显示淡色 `}` 提示；折叠状态随标签保存
  - 视觉行映射：绘制、命中测试、光标移动、滚动、缩略图、滚动条全部按折叠后的视觉行计算
  - 命令：折叠所有区域 / 展开所有区域 / 切换当前行折叠；跳转到折叠块内部行时自动展开
- **自动闭合与配对**
  - 输入 `(` `[` `{` `"` `'` `` ` `` 自动补全闭合符；有选区时用括号 / 引号包裹选区
  - 已存在闭合符时自动跳过（不重复输入）；`{|}` 中间回车自动展开为三行并缩进；空括号对退格一次删除两个字符
  - `}` 回车自动反缩进；可整体关闭
- **行操作**
  - 上移行 / 下移行、复制行、删除行、选择当前行、切换行注释（Java/C/C++/JS 用 `//`，Python/Shell/Properties 用 `#`）、增加 / 减少缩进、CRLF / LF 转换
- **匹配词高亮**：光标处单词（≥3 字符、无选区）在全文中的相同出现以浅灰色高亮（C++ `search`）
- **缩进参考线**：按空格缩进层级绘制竖向参考线（4 空格步进或 tabSize，可关闭）
- **代码补全**：带图标候选列表（关键字 / 类型 / 函数 / 变量 / 代码片段），片段含 Java `main` `sout` `fori`、C++ `main` `fori` `cout`、Python `main` `def` `class`、JS `log` `func` `arrow`、Shell `if` `for` 及通用 `if` `for` `while`；插入片段时 `|` 为光标占位
- **括号匹配**：光标位于 `() [] {}` 旁时高亮配对括号（跳过字符串与注释）
- **括号诊断**：每次编辑后由 C++ 引擎扫描全文，列出多余 / 缺少 / 错配的括号（带行列号），显示在「问题」面板并计入状态栏 `⊗ N`
- **撤销 / 重做**：每个标签独立快照栈（最多 80 步），切换标签不丢
- **输入法**：完整支持中文组合输入（下划线标示组合区），回车、退格、Tab、方向键、Home/End、Ctrl+Del 删除前一个词
- **手势**：点按定位光标、拖动滚动 + 惯性滑动、长按选词并拖选、双击选词、边缘自动滚动、点击缩略图 / 拖动缩略图 / 拖动右侧滚动条
- **选择操作**：浮动工具栏「复制 / 剪切 / 粘贴 / 全选」
- **硬件键盘快捷键**（外接键盘）
  - 文件：`Ctrl+S` 保存、`Ctrl+Shift+S` 另存为、`Ctrl+O` 打开文件、`Ctrl+Shift+O` 打开文件夹、`Ctrl+N` 新建文件、`Ctrl+W` 关闭、`Ctrl+Tab` 切换标签、`Ctrl+,` 设置
  - 导航：`Ctrl+P` 快速打开、`Ctrl+Shift+P` 命令面板、`Ctrl+G` 跳转行、`Ctrl+B` 资源管理器、`Ctrl+Shift+F/G/X` 搜索 / 源代码管理 / 扩展、`Ctrl+\`` 终端面板
  - 编辑：`Ctrl+F` 查找、`Ctrl+H` 替换、`Ctrl+Z/Y` 撤销重做、`Ctrl+A` 全选、`Ctrl+C/X/V` 复制剪切粘贴、`Ctrl+/` 行注释、`Ctrl+L` 选择行、`Ctrl+Shift+K` 删除行、`Alt+↑/↓` 移动行、`Shift+Alt+↓` 复制行、`Tab / Shift+Tab` 缩进 / 反缩进、`Ctrl+] / Ctrl+[` 缩进 / 反缩进
- **自动保存**：应用退到后台（`onPause`）时自动写回当前文件

### 文件与工作区

- **示例工作区**：首次启动把 `assets/sample` 复制到私有目录，含 10 个不同语言的文件
- **本地工作区**：列表扫描、读取、写入全部走 C++（`scanTree` / `readFile` / `writeFile`）
- **原子写入**：先写 `*.vscm-tmp` 再 `rename`，避免写到一半损坏文件
- **外部文件夹（SAF）**：系统文件夹选择器授权后，可浏览、读取、写入、新建、重命名、删除
- **打开单个文件（SAF）**：直接读写原文件，无需复制
- **「用本应用打开」**：注册 `ACTION_VIEW`（`text/*`、JSON、XML 等），从文件管理器或其他应用选择本应用即可编辑并写回原文件
- **另存为**：`ACTION_CREATE_DOCUMENT` 导出当前内容为新文件，并作为新标签打开
- **最近打开**：欢迎页 + 命令「文件: 打开最近的文件…」列出最近 8 个本地文件；「清除列表」可清空
- **记住上次文件夹**：通过 `takePersistableUriPermission` 持久化授权
- **文件操作**：新建文件 / 新建文件夹 / 重命名 / 删除（带确认），重命名会同步更新已打开的标签、语言与历史键

### 源代码管理 / 本地历史 / 时间线

- **源代码管理面板**：列出所有未保存的标签（M 标记），点击跳转到对应标签；活动栏图标显示未保存数量红点徽标
- **本地历史（HistoryStore）**：每次保存前把磁盘上的旧版本记录为快照（SHA-1 键隔离文件；每文件最多 20 份；超过 1 MB 不存；内容相同不重复）
- **时间线**：资源管理器底部「时间线」列出当前文件的快照（时间 + 大小），点击可预览确认后恢复到编辑器（恢复后为未保存状态）
- **Git 提示**：面板内提示 Git 集成需系统安装 git，本地历史始终可用

### 运行和调试 / 扩展

- **运行和调试面板**：
  - 「在终端中运行当前文件」：按扩展名自动选择命令（`.py` → python3、`.js` → node、`.sh` → sh、`.java` → javac && java、`.c` → cc、`.cpp/.cc/.cxx` → c++），先静默保存再在终端面板执行并自动切换到终端
  - 「打开集成终端」
  - 「启动调试」：提示 DAP 调试器尚未接入
- **扩展面板**：11 个内置离线扩展（Dark+ 主题、C/C++、Java、Python、JavaScript/TypeScript、JSON、HTML/CSS、Markdown、Shell 脚本、集成终端、本地历史），支持搜索过滤与详情弹窗

### 终端

- 底部面板「终端」使用 `/system/bin/sh -c`，工作目录为本地工作区根目录，后台线程执行，不阻塞 UI
- 4 个标签：问题 / 输出 / 调试控制台 / 终端，各自独立缓冲，互不串台
- 快捷命令芯片：`ls`、`ls -la`、`pwd`、`date`、`whoami`、`cat README.md`、`clear`
- 命令历史：输入框 ↑ / ↓ 翻历史；`clear` 清空终端；标题栏垃圾桶按钮清空当前标签
- 内置 `cd`：支持引号、相对路径，解析 canonical path 并限制在当前本地工作区内
- 合并 stdout / stderr，清理 ANSI 转义序列，非 0 退出码追加 `[退出码 N]`；输出超过 8 万字符自动截断

### 设置

- 字号 10–24 sp（实时预览）
- 缩进宽度 2 / 4 / 8
- 空格缩进 / Tab 缩进
- 显示右侧缩略图
- 显示缩进参考线
- 自动闭合括号与引号
- 高亮匹配词
- **恢复默认**（一键重置全部偏好）
- 语言模式手动切换（11 种）
- 跳转到行（1 起始）

---

## 二、架构

```
┌──────────────────────────── Android (Java) ────────────────────────────┐
│  MainActivity          工作区 / 标签页 / 查找替换 / 快速打开 / 主菜单 / 设置│
│  CodeEditorView        自绘编辑器：行号、高亮、折叠、缩略图、补全、IME、手势│
│  SidebarView           文件树 / 搜索 / 源代码管理 / 运行调试 / 扩展 / 大纲 / 时间线│
│  ActivityBarView / TabStripView / TerminalPanelView / WelcomeView       │
│  SuggestionAdapter · HistoryStore · Prefs                               │
│  fs: LocalFs · SafFs · UriFileFs                                        │
└───────────────────────────────┬────────────────────────────────────────┘
                                │ JNI（UTF-8 ⇄ UTF-16 正确转换，含 emoji）
┌───────────────────────────────┴────────────────────────────────────────┐
│                    libvscmcore.so  (C++17, arm64-v8a)                   │
│  core.cpp                                                               │
│   ├─ 词法高亮 highlight(src, lang)       → 17 类 token                   │
│   ├─ 行索引 lineStarts(src)                                             │
│   ├─ 查找 searchAll(src, q, cs, ww)                                     │
│   ├─ 括号匹配 matchBracket(src, pos)                                    │
│   ├─ 单词范围 wordAt(src, pos)                                          │
│   ├─ 自动缩进 autoIndent(src, pos, tab, spaces)                         │
│   ├─ 代码折叠 foldingRanges(src, lang) → [startLine, endLine, ...]      │
│   ├─ 补全 completions(src, pos, lang, limit)                            │
│   ├─ 大纲 outlineJson(src, lang)                                        │
│   ├─ 统计 statsJson(src)                                                │
│   ├─ 文件树 scanTreeJson(root, depth)                                   │
│   └─ 读写 readFile / writeFile（临时文件 + rename 原子替换）            │
└─────────────────────────────────────────────────────────────────────────┘
```

**为什么这样分**：UI 用 Java 可以直接使用 Android 的 View / 输入法 / SAF；而词法分析、折叠范围、查找、索引、文件扫描这些纯计算与纯 IO 放进 C++，既满足"核心用 C++ 写"的要求，也便于在 PC 上用 `g++` 直接做单元测试（`tools/host_test.cpp`）。

---

## 三、目录结构

```
vscode-mobile/
├── app/
│   ├── build.gradle                     # arm64-v8a、CMake、Java 17
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/sample/               # 示例工作区（10 个文件）
│       ├── cpp/
│       │   ├── CMakeLists.txt
│       │   ├── core.hpp / core.cpp      # C++17 编辑器引擎
│       │   └── jni.cpp                  # JNI 桥（UTF-8/UTF-16）
│       ├── java/com/vscodemobile/
│       │   ├── MainActivity.java
│       │   ├── core/ NativeCore.java · Prefs.java · HistoryStore.java
│       │   ├── fs/   Fs · Entry · LocalFs · SafFs · UriFileFs
│       │   ├── ui/   CodeEditorView · SidebarView · ActivityBarView ·
│       │   │         TabStripView · TerminalPanelView · WelcomeView · LogoView · SuggestionAdapter
│       │   └── util/ Theme.java
│       └── res/                         # 矢量图标、主题、应用图标
├── tools/host_test.cpp                  # PC 上直接编译测试 C++ 引擎
├── build.gradle / settings.gradle / gradle.properties
├── gradlew / gradle/wrapper/            # Gradle 8.11.1 Wrapper
└── README.md
```

---

## 四、构建

### 环境

- JDK 17+（本机验证用的是 JDK 20）
- Android SDK：Platform 34、Build-Tools 34.0.0、Platform-Tools、CMake 3.22.1
- NDK 26.1.10909125
- Gradle 8.11.1（Wrapper 已附带）

### 命令行

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk17

# 发布包：仅 arm64-v8a
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk

# 仅本地测试：额外编入 x86_64，方便在模拟器上验证（不要发布）
./gradlew assembleDebug -PtestAbi=1
```

`local.properties` 中的 `sdk.dir` 改成自己的 SDK 路径，或直接设置 `ANDROID_HOME`。

### Android Studio

直接 `File → Open` 选择 `vscode-mobile/` 目录，等待 Gradle 同步后运行 `app` 即可。
（`local.properties` 会被 Android Studio 自动覆盖。）

### 安装

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 Android 7.0（API 24）及以上、arm64-v8a 设备。

---

## 五、PC 上测试 C++ 引擎

```bash
g++ -std=c++17 -O2 -o /tmp/host_test \
    tools/host_test.cpp app/src/main/cpp/core.cpp
/tmp/host_test
```

覆盖：词法高亮、行索引、查找、括号匹配（含跨行反向扫描回归用例）、单词范围、自动缩进、代码折叠范围（Java / Python / Markdown）、补全、大纲、统计、括号诊断、文件扫描、原子读写。

---

## 六、使用技巧

- 点代码定位光标；**长按**选词并拖选；**双击**选词；选中后出现「复制 / 剪切 / 粘贴 / 全选」浮动条
- 行号右侧的 `v` / `>` 点一下折叠或展开代码块；折叠后跳到块内行会自动展开
- 键入 `{` 后直接回车，会在 `{}` 中间展开并缩进；再输入 `}` 回车会自动退回上一级缩进
- 左右拖动是滚动，松手有惯性；右侧缩略图和 4dp 滚动条都可点按 / 拖动定位
- 顶部 ☰ 打开**主菜单**，⋮ 打开**快速打开 / 命令面板**
- 快速打开里：直接输文件名（Fuzzy 匹配）、`:15` 跳转到第 15 行、`@` 列出当前文件符号、`>` 列出命令
- 左侧活动栏依次是：文件 / 搜索 / 源代码管理 / 运行和调试 / 扩展，最底部齿轮是设置
- 资源管理器底部可展开「大纲」与「时间线」；时间线点击快照可恢复旧版本
- 状态栏点「行 x, 列 y」跳转行；点「空格: 4」打开设置；点 `UTF-8` 看编码说明；点 `LF` / `CRLF` 切换行尾；点语言名切换语言
- 底部面板 4 个标签：问题 / 输出 / 调试控制台 / 终端；终端上方有快捷命令芯片
- 输入 `Sys`、`pub`、`ret`、`main` 等前缀会弹出补全（含代码片段）
- 从系统文件管理器「用其他应用打开」选择本应用，可直接编辑外部文件并写回

---

## 七、验证记录

**构建**

| 项目 | 结果 |
| --- | --- |
| `gradle assembleRelease`（仅 arm64-v8a） | 成功，`app-release.apk` 约 1.1 MB |
| APK 内 `.so` | 仅 `lib/arm64-v8a/libvscmcore.so`，`ELF 64-bit LSB shared object, ARM aarch64, stripped` |
| 清单 | `minSdkVersion 24`、`targetSdkVersion 34`、`native-code: 'arm64-v8a'`、`application-label: VS Code 手机版` |
| `g++ -std=c++17 -O2 tools/host_test.cpp core.cpp` | 全部断言通过，输出 `ALL OK`（含折叠范围用例） |

**C++ 引擎（PC 主机测试）**

- 词法高亮 17 类 token、行索引、查找（大小写 / 全词）、括号匹配（正向 + 反向跨行）、`wordAt`、自动缩进、代码折叠（Java 括号块 `0 4 1 3`、Python 缩进块 `0 3 1 2`、Markdown 标题 `0 3 2 3`）、补全、大纲、统计、括号诊断、文件树扫描、原子写文件 —— 全部通过
- JNI 偏移换算：中文、emoji（代理对）下的光标 / 选区 / 高亮位置全部正确

**模拟器实测**（AOSP Android 11 x86_64，720×1280，无 KVM 的软件模拟环境，测试包 `-PtestAbi=1`）

| 功能 | 结果 |
| --- | --- |
| 启动 / 新欢迎页（开始区、最近打开、入门卡片）/ 打开示例工作区 | 通过 |
| 语法高亮、行号、当前行、缩略图、滚动条、标签栏、面包屑（含符号 `› main`）、状态栏 | 通过 |
| 点击折叠箭头折叠第 10 行代码块（行号 10 → 52，显示 `}` 提示符，缩略图同步） | 通过 |
| 快速打开：`:15` 跳转到第 15 行、文件名 `readme` 过滤并打开 README.md、`@` 符号、`>` 命令列表 | 通过 |
| 自动闭合：输入 `{` 自动生成 `{}` 且光标居中；回车展开为 `{` / 缩进行 / `}` | 通过 |
| 撤销 ×2 恢复原行；脏标记与源代码管理红点徽标（1 → 2）联动 | 通过 |
| 主菜单 8 组（文件 / 编辑 / 选择 / 查看 / 转到 / 运行 / 终端 / 帮助） | 通过 |
| 编辑菜单：切换行注释（第 1 行加 `// `，注释配色） | 通过 |
| 资源管理器：文件图标、树列表、底部「大纲 7」展开（class/method + 行号） | 通过 |
| 搜索面板：搜索 `Task` 返回 14 条结果（文件:行 + 预览） | 通过 |
| 源代码管理：未保存更改列表（M）、本地历史计数、Git 提示 | 通过 |
| 本地历史：编辑保存后生成快照（`files/history/<key>/<ts>.snap`），时间线列出，确认后恢复到编辑器（未保存态） | 通过 |
| 运行和调试面板：三项入口；「在终端中运行当前文件」运行 `deploy.sh`，终端输出脚本结果 | 通过 |
| 扩展面板：11 个内置扩展、搜索框、详情、计数 | 通过 |
| 底部面板 4 标签：问题 / 输出（打开·保存·终端日志）/ 调试控制台 / 终端；标签互不串台 | 通过 |
| 终端：点击 `ls` 芯片输出目录列表、快捷芯片、垃圾桶清空 | 通过 |
| 设置弹窗（字号 / 缩进 / 空格 / 缩略图 / 缩进参考线 / 自动闭合 / 匹配词 / 恢复默认） | 通过 |
| 状态栏：语言选择器（11 种）、LF ↔ CRLF 切换、UTF-8 编码说明弹窗 | 通过 |
| 键盘 / 触摸：点击定位、`adb input text` 输入、撤销重做、查找替换、长按选区、补全、保存写回 | 通过 |
| 「用本应用打开」（`ACTION_VIEW`）：打开 → 编辑 → 保存写回原文件 | 通过 |

**本轮修过的问题**

1. `TerminalPanelView`：`input` 为 blank final 字段却在构造器前部 lambda 中引用 → 去掉 `final`；`runCommand` 的参数 `cmd` 重赋值后被内部线程 lambda 捕获 → 复制为 `final String command`。
2. `KeyEvent.KEYCODE_OPEN_BRACKET` 不存在 → 改为 `KEYCODE_LEFT_BRACKET`。
3. 从侧边栏「运行和调试 → 打开集成终端」时侧边栏未收起，遮挡终端 → 回调中先 `closeSidebar()` 并统一走 `openTerminal()`（不会把已打开的终端误关掉）。
4. `MainActivity` 中新增的菜单 / 快速打开 / 快捷键 / 另存为 / 最近打开 / 终端运行等方法一次性补齐并接入编译。

**上一轮修过的关键问题（保留记录）**

1. **ANR（输入时卡死）**：C++ `matchBracket` 反向扫描遇到 `\n` 时 `i` 先 `++` 再 `continue`，随后 `i += dir`（-1）抵消，死循环 → 修复并加入跨行反向匹配回归用例。
2. 横向滚动后代码画到行号上 → `clipRect(gutterWidth, 0, rightLimit, h)`。
3. 换行后继承上一行横向滚动 → 插入 `\n` 时 `scrollX = 0`。
4. 问题面板恒为「未发现问题」→ 新增 C++ `diagnoseJson`。
5. 终端 / 问题 / 输出共用同一个 `TextView` 串台 → 拆成独立缓冲。
6. 长按选词轻微抖动扩大选区 → 增加 `TOUCH_SLOP`。
7. 对话框输入法自动纠错 → 输入框加 `TYPE_TEXT_FLAG_NO_SUGGESTIONS`。

---

## 八、已知边界（实话实说）

1. **不是真正的 VS Code**：没有 Monaco 内核、没有 LSP 语义补全、没有多光标、没有自动换行；内置 C/C++/Java 为**子集解释器**（覆盖教学与常见算法题，不支持模板元编程、STL 容器全量、多文件工程链接等完整语言特性），静态分析为启发式检查而非完整编译器前端。
2. **扩展与 Git**：插件为脚本插件（内置解释器运行，v5.4.0 支持 ZIP 插件包与 plugin.json 清单）及 v5.4.0 内部插件 `.vscm`（JSON 清单，可改界面与输入方式，含背景图、模块尺寸/配色与输入规则），不是 VS Code 的扩展 API；语言包仅提供语法/补全配置，不含完整语言服务；源代码管理只管理未保存更改与本地历史，未调用真实 `git`。
3. **调试**：「运行和调试」提供终端运行入口；DAP 调试器未接入，无法设置断点或单步执行。
4. **代码折叠**：基于括号 / 缩进 / Markdown 标题的启发式，不支持 `#region` 或自定义折叠；嵌套折叠按最内层起止行管理；超过 2 MB 的文档不计算折叠。
5. **本地历史**：每文件最多保留 20 份、单份上限 1 MB，仅保存前记录磁盘旧版本；不记录每次按键。
6. **快速打开**：工作区扫描在 UI 线程同步执行，最多收集 400 个条目（深度 6），超大目录需要等待；不支持跨工作区搜索。
7. **ABI 说明**：在线版提供 arm64-v8a 与 armeabi-v7a（32 位），完整离线版仅 arm64-v8a；x86 模拟器需使用 `-PtestAbi=1` 测试包（仅用于本地测试）。
8. **仅 UTF-8**：不支持 GBK / UTF-16 自动识别；含 NUL 的二进制文件不适合打开。
9. **大文件性能**：每次编辑都会全量做一次 C++ 词法分析并重建 token；几百 KB 以内流畅，超过 1 MB 会明显变慢。
10. **SAF 选择器未在模拟器上跑通**：本机 AOSP 镜像的 DocumentsUI 不响应 `adb` 注入的条目点击（文件夹 / 文件项均如此），因此「系统选择器选文件 / 选文件夹 / 另存为」入口未完成模拟器实测；同一套 `UriFileFs` 读写代码已通过 `ACTION_VIEW` 验证，`SafFs` 按 `DocumentsContract` 标准实现。
11. **终端**：只能执行 `/system/bin/sh` 中系统自带命令，不能 root、不能 `apt`；Java / Python / C / C++ / JS 通过编辑器「运行」使用内置解释器执行（不是生成真正的 ELF/class 文件，也不支持在终端里直接 `gcc`/`python`）；`cd` 限制在当前本地工作区内。
12. **自动保存**：退到后台时静默保存；开启「自动保存」后停止输入约 1.2 秒自动写盘（同时生成本地历史快照）。
13. **诊断范围**：括号配对检查 + C/C++ 启发式静态分析（空指针、内存泄漏、重复释放等）；不是完整编译器，可能存在误报/漏报。
14. **联网下载**：语言包与网址插件下载依赖设备网络；若处于需要额外根证书的企业/沙箱代理之后，需要代理信任应用内置根证书（或由系统信任对应 CA）才能下载成功。

---

## 九、v4.1.0 内置 AI 工作区助手构建记录（本轮）

- 移除 `OperitLauncher` / `OperitInstallReceiver`、Manifest 中对应 receiver、`assets/operit/Operit-AI-v1.12.2.apk`（约 386 MB）与 `scripts/fetch-operit.sh`；`app/build.gradle` 不再对 `apk` 资产免压缩。
- 恢复并修复自研 `com.vscodemobile.ai` 模块（`AiConfig` / `AiMessage` / `AiChatClient` / `AiWorkspace` / `AiStudioView`），修复反编译/迁移代码中的语法与泛型编译错误。
- `MainActivity` 重新接入标题栏 AI 图标、上下可拖动分屏容器、当前工作区与当前文件绑定、`FileChangeListener` 自动刷新编辑器与文件树、返回键收起、AI 设置与命令面板入口；欢迎页文案同步更新。
- `./gradlew compileReleaseJavaWithJavac --offline` 通过；`./gradlew assembleRelease --offline` 通过，产物 `app/build/outputs/apk/release/app-release.apk` 约 3.7 MB。
- 说明：本轮构建未启动模拟器做界面回归；AI 端到端流程依赖使用者配置的 OpenAI 兼容端点，上一版自研 AI 面板已在 Android 9 x86_64 模拟器用本地 mock SSE 验证过 `read_file → replace_in_file → diff → 编辑器刷新 → 撤销` 主链路，本轮恢复后逻辑同源，界面接入部分以待真机/模拟器回归为准。

