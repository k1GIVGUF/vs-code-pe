# 构建与开发说明（VS Code PE v5.0.2）

> **v5.0.2 双版本构建**：`./gradlew assembleOnlineRelease -PtargetAbi=arm64-v8a` 产出在线版（不内置工具链）；`./gradlew assembleOfflineRelease -PtargetAbi=arm64-v8a` 产出完整离线版（需先把约 1.0 GB 的工具链归档放到 `app/src/offline/assets/toolchain.pak`，例如 `ln /path/to/toolchain.tar.gz app/src/offline/assets/toolchain.pak`）。源码仓库不包含该 1 GB 归档，`.gitignore` 已忽略它。


本文档说明项目结构、环境要求、编译方法、内置工具链的打包机制，以及如何继续扩展功能。功能清单见 `README.md`，尚未完成/未验证的功能见 `UNFINISHED.md`。

---

## 1. 项目概览

| 项 | 说明 |
| --- | --- |
| 应用名 | VS Code PE（`com.vscodemobile`，与旧版同包名可直接覆盖升级） |
| 版本 | 4.0.0（versionCode 6） |
| 架构 | 仅 `arm64-v8a`（64 位 ARM） |
| UI | Java，纯 Android Framework（API 24+），**无 AndroidX、无第三方依赖** |
| 核心 | C++17（NDK / CMake / JNI），产出 `libvscmcore.so` |
| 轻量内置运行时 | PocketPy（Python）、QuickJS（JavaScript）、自研 `mini_c` 解释器（C / C++ / Java 子集） |
| 真实内置工具链 | Clang/LLVM 21、OpenJDK 21、Kotlin 2.5、Gradle、Maven、Python 3（numpy/pandas/scipy/pillow）、Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4 + lua-language-server、SQLite 3、Git、Bash、ripgrep、jq、CMake/Make/Ninja/binutils、proot |
| 最低系统 | Android 7.0（API 24） |
| targetSdk | **28**（Android 10+ 对 targetSdk≥29 禁止执行可写目录中的二进制；Termux 采用同一方案） |
| APK 体积 | 约 4 MB（精简安装包，不含 1 GB 工具链；工具链首次使用时一次性下载 + 解压） |

---

## 2. 目录结构

```
vscode-mobile/
├── README.md                     # 功能清单、使用说明、已知边界
├── BUILD.md                      # 本文件：构建与开发说明
├── UNFINISHED.md                 # 未完成 / 未验证功能清单（如实说明）
├── build.gradle / settings.gradle / gradle.properties
├── tools/
│   ├── host_test.cpp             # C++ 核心宿主机单元测试
│   ├── build_toolchain.py        # （源码包内，参考脚本）重建离线 Termux 工具链并生成 toolchain.tar.gz
│   └── vscm-api.c                # 脚本 API 客户端 C 源码（NDK 静态编译为 assets/api/vscm-api）
└── app/
    ├── build.gradle              # 模块配置：ABI、NDK、CMake、签名、超大 asset noCompress
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/
        │   ├── cacert.pem        # 内置 Mozilla 根证书，用于语言包/插件/工具链 HTTPS 下载校验
        │   ├── api/vscm-api     # 431 KB 静态 arm64 脚本 API 客户端（类 Termux:API）
        │   └── sample/           # 示例工作区（25 个文件，新增 demo-api.sh；不含 1 GB toolchain.pak）
        ├── res/                  # 图标（含 ic_build.xml）、主题、字符串
        ├── java/com/vscodemobile/
        │   ├── MainActivity.java             # 主界面装配、标签/文件/命令/设置/布局自定义/编译/快捷方式/脚本 API 入口
        │   ├── ScriptApiManager.java         # 本机脚本能力桥（127.0.0.1 + token：toast/notify/vibrate/clipboard/battery/open/share/overlay）
        │   ├── ShortcutPinReceiver.java      # 桌面快捷方式固定结果轻提示
        │   ├── core/
        │   │   ├── NativeCore.java           # JNI 声明（高亮/查找/折叠/分析/运行等）
        │   │   ├── RuntimeEngine.java        # 轻量内置运行时封装（PocketPy / QuickJS / mini_c）
        │   │   ├── DownloadEngine.java       # 纯 Java 下载引擎：4 线程分段 Range/断点续传/多镜像/单连接降级（主机可测）
        │   │   ├── ToolchainManager.java     # 离线工具链：在线下载→校验→流式解压（gzip+tar）→删包、proot 启动、runSync、自检
        │   │   ├── GitManager.java           # 真实 git：status / diff / run（基于内置工具链）
        │   │   ├── PluginManager.java        # 插件解析、模板库、网址下载、本地导入
        │   │   ├── LanguagePackManager.java  # 语言包按需下载（可选）
        │   │   ├── Net.java                  # 用内置 CA 创建 SSLContext
        │   │   ├── Prefs.java                # SharedPreferences 偏好项
        │   │   └── HistoryStore.java         # 本地历史快照（每文件 20 份）
        │   ├── fs/                           # Fs / LocalFs / SafFs / UriFileFs / Entry
        │   ├── util/Theme.java               # Dark+ 配色与 dp/sp 换算
        │   └── ui/
        │       ├── CodeEditorView.java       # 自绘编辑器（含正则查找替换、替换展开 $1/${name}）
        │       ├── TerminalPanelView.java    # 终端/问题/输出/调试控制台（优先 proot Bash）
        │       ├── SidebarView.java          # 资源管理器/搜索/真实 Git 更改/运行调试/扩展
        │       ├── WelcomeView.java / ActivityBarView.java / TabStripView.java 等
        └── cpp/
            ├── CMakeLists.txt
            ├── core.hpp / core.cpp           # 24 种语言高亮、折叠、查找、补全、大纲、扩展名检测
            ├── analyze.cpp                   # 静态分析（括号 + C/C++ 内存/空指针规则）
            ├── runtime.hpp / runtime.cpp     # 轻量运行时调度（PocketPy / QuickJS / mini_c）
            ├── mini_c.cpp                    # 自研 C/C++/Java 子集解释器
            ├── jni.cpp                       # JNI 桥接层
            └── third_party/                  # pocketpy / quickjs 源码
```

---

## 3. 环境要求（本项目实测通过的环境）

| 工具 | 版本 / 路径 |
| --- | --- |
| JDK | 17 |
| Android SDK | Platform 34（compileSdk 34），Build-Tools 34+ |
| Android NDK | 27.2.12479018（`app/build.gradle` 中 `ndkVersion` 已固定） |
| CMake | 3.22.1（Android SDK 内 `cmake/3.22.1/bin/{cmake,ninja}`） |
| Gradle | 8.14.3 |
| Android Gradle Plugin | 8.12.1（根目录 `build.gradle`） |

`local.properties`（不要提交到版本库）：

```properties
sdk.dir=/path/to/android-sdk
```

环境变量示例：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
```

> 若公司/沙箱网络使用代理证书，Gradle 联网解析依赖时需要额外信任本机 CA：
> `-Djavax.net.ssl.trustStore=/tmp/cacerts -Djavax.net.ssl.trustStorePassword=changeit`。

---

## 4. 编译方法

### 4.1 只做静态编译检查（最快，只编译 Java）

```bash
./gradlew compileReleaseJavaWithJavac --no-daemon
```

### 4.2 构建发布包（Release，仅 arm64-v8a）

```bash
./gradlew assembleRelease --no-daemon
# 产物：app/build/outputs/apk/release/app-release.apk（约 1 GB，含内置工具链）
```

> 首次构建会把 `app/src/main/assets/toolchain.pak`（1 GB）复制到 `app/build/intermediates/assets/...` 并打包，
> 磁盘读写量较大，通常需要数分钟；请保证磁盘剩余空间 ≥ 10 GB、Gradle 堆内存 ≥ 4 GB（`gradle.properties` 已设 `-Xmx4g`）。
> `app/build.gradle` 中已配置 `androidResources { noCompress += ['tar', 'gz'] }`，避免 AAPT2 对已压缩的 `.tar.gz` 二次压缩。

### 4.3 构建 Debug 包

```bash
./gradlew assembleDebug --no-daemon
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

- 当前 Release 使用 **Debug 签名**（`signingConfig signingConfigs.debug`），可直接安装测试；正式发布请自行配置 keystore。
- 未开启混淆（`minifyEnabled false`）。
- 模拟器调试可追加 `-PtestAbi=1` 同时编入 x86_64（**不要用于发布包**）。

### 4.4 C++ 核心宿主机测试（可选）

```bash
g++ -std=c++17 -O2 -Iapp/src/main/cpp tools/host_test.cpp \
    app/src/main/cpp/core.cpp app/src/main/cpp/analyze.cpp app/src/main/cpp/mini_c.cpp \
    -o /tmp/host_test && /tmp/host_test
```

`runtime.cpp` 依赖 Android 日志与 JNI，宿主机测试不链接它。

---

## 5. 内置工具链：原理与打包

### 5.1 为什么 targetSdk 必须是 28
Android 10（API 29）起对 `targetSdk >= 29` 的应用禁止执行应用私有可写目录中的可执行文件（W^X 限制）。Termux 等终端类应用通过把 `targetSdk` 固定在 28 来允许执行私有目录二进制，同时用 `android:requestLegacyExternalStorage="true"` 兼容旧存储行为。本应用沿用同一机制。**不要把 targetSdk 改回 34**，否则 `proot` / `clang` / `python3` 等都会 `Permission denied`。

### 5.2 工具链来源与结构
- 基础 bootstrap：Termux 官方 `bootstrap-aarch64.zip`（2026.12.20-r1+apt.android-7）。
- 额外软件包：从 Termux 官方仓库镜像（如 `https://mirrors.pku.edu.cn/termux/apt/termux-main`）解析依赖闭包，共 124 个 `.deb`，解包合并到统一前缀。
- 注意：Termux `.deb` 内部路径是 `data/data/com.termux/files/usr/...`，必须解到临时目录后把 `.../usr` 合并到统一前缀，**不能直接 `dpkg-deb -x deb prefix/`**（否则会嵌套出 `prefix/data/data/...`，二进制不在 `bin/` 下）。
- 二进制 ELF 的 interpreter 是 `/system/bin/linker64`，`RUNPATH` 写死 `/data/data/com.termux/files/usr/lib`。
- `proot` 需要在 proot 之外直接运行，因此用 `patchelf --set-rpath /data/data/com.vscodemobile/files/usr/lib` 修补：
  - `bin/proot`、`lib/libtalloc.so.2`、`lib/libandroid-shmem.so`
- 额外别名（软链）：`cc -> clang-21`、`c++ -> clang-21`、`python -> python3`、`pip -> pip3`、`lua -> lua5.4`、`lua54 -> lua5.4`、`java/javac/jar/... -> ../lib/jvm/java-21-openjdk/bin/...`。
- 最后以 GNU tar 格式打包并 gzip 压缩为 `toolchain.pak`（归档顶层为 `usr/...`，保留符号链接与权限）。参考脚本见 `tools/build_toolchain.py`（在源码包中，不参与 Gradle 构建；`app/src/main/assets/` 中已直接内置成品 `toolchain.pak`，无需再下载）。

### 5.3 首次启动解压（`ToolchainManager`）
1. `MainActivity.onCreate()` 调用 `ensureToolchainOnLaunch()`；若 `files/usr/.vscm_toolchain_ready` 不存在，就弹出不可取消进度对话框并启动后台线程。
2. 预检查可用空间 ≥ 2800 MB（不足时明确报错并删除半成品）。
3. 通过 `AssetManager.open("toolchain.pak")` → `GZIPInputStream` → `BufferedInputStream` 流式解析 tar（支持 GNU 长文件名 `L`、长链接 `K`、PAX `x/g`、普通文件 `0/7`、目录 `5`、符号链接 `2`、硬链接 `1`），按 `files/` 为根还原 `usr/...`，并做路径穿越防护、`Os.chmod` 还原可执行位、`Os.symlink` 统一在最后创建符号链接。
4. 完成写 `files/usr/.vscm_toolchain_ready`；`isReady()` 检查 marker、`bin/proot`、`bin/bash` 三者存在。
5. 失败时记录 `lastError`、清理半成品并回调错误对话框（可「重试」）；原 `/system/bin/sh` 与轻量解释器不受影响。
6. 「设置 → 内置语言编译器与工具链…」/ 欢迎页卡片 / 命令面板可查看 `selfCheck()` 的每个编译器版本摘要，或确认后 `reinstall()` 重新解压。

### 5.4 运行命令（`ToolchainManager.process`）
实际执行的宿主进程为：

```
files/usr/bin/proot -r / \
  -b files/usr:/data/data/com.termux/files/usr \
  -b files/home:/data/data/com.termux/files/home \
  -w <cwd> \
  /data/data/com.termux/files/usr/bin/bash -c "<命令>"
```

- 环境变量：`PREFIX=/data/data/com.termux/files/usr`、`HOME=/data/data/com.termux/files/home`、
  `PATH=$PREFIX/bin:/system/bin:/system/xbin`、`LD_LIBRARY_PATH=<files/usr/lib>`、
  `JAVA_HOME=$PREFIX/lib/jvm/java-21-openjdk`、`LANG=C.UTF-8`、`PROOT_TMP_DIR=files/toolchain-tmp` 等。
- 因为 `-r /`，应用真实路径（如 `files/workspace`、`files/usr`、cache）在 guest 内仍可按绝对路径访问，因此编译/格式化/临时文件都能正常读写。
- `runSync(ctx, bashCmd, cwd, timeoutMs)` 供 Git、clang-format、自检等后台同步调用，带超时（超时 `destroy()`，退出码 124）与 200 KB 输出上限。
- 终端面板 `TerminalPanelView` 优先调用 `ToolchainManager.process`；若工具链尚未解压完成则等待（最多 300 秒）；若未就绪且未在解压，则回退 `/system/bin/sh`，保留原有终端可用性。

### 5.5 编译 / 运行命令生成（`MainActivity.buildRunCommand`）
| 扩展名 | 命令 |
| --- | --- |
| `.c` | `cc name.c -o name.out && ./name.out` |
| `.cpp/.cc/.cxx` | `c++ -std=c++17 name.cpp -o name.out && ./name.out` |
| `.java` | `javac -encoding UTF-8 Name.java && java -cp . Name` |
| `.kt/.kts` | `kotlinc Name.kt -include-runtime -d Name.jar && java -jar Name.jar` |
| `.py` | `python3 name.py` |
| `.js/.mjs/.cjs` | `node name.js` |
| `.ts/.tsx/.jsx` | `esbuild name.ts --outfile=name.js && node name.js` |
| `.go` | `go run name.go` |
| `.rs` | `rustc name.rs -o name.out && ./name.out` |
| `.rb` | `ruby name.rb` |
| `.php` | `php name.php` |
| `.lua` | `lua54 name.lua` |
| `.sql` | `sqlite3 :memory: < name.sql` |
| `.sh/.bash` | `bash name.sh` |

---

## 6. 新增代码说明

### 6.1 `core/ToolchainManager.java`
- 常量：`GUEST_PREFIX = /data/data/com.termux/files/usr`、`GUEST_HOME = /data/data/com.termux/files/home`、`ASSET_TAR = toolchain.pak`。
- 公共 API：`isReady` / `isInstalling` / `ensureInstalled` / `reinstall` / `awaitReady` / `getLastError` / `prefixDir` / `homeDir` / `tmpDir` / `process` / `runSync` / `selfCheck` / `selfCheckScript` / `deleteRecursive` / `shq`。
- 所有进度与完成回调都 post 到主线程。

### 6.2 `core/GitManager.java`
- `Status { isRepo, branch, message, changes }`、`Change { status, path, origPath, detail }`。
- `run(ctx, root, args, timeout)` 构造 `git -c safe.directory='*' -c core.quotepath=false -C <root> <args>` 走 `ToolchainManager.runSync`。
- `status(ctx, root)` 解析 `git rev-parse --abbrev-ref HEAD` 与 `git status --porcelain=v1`（最多 300 项，处理重命名 `old -> new` 与引号转义）。
- `diffFile(ctx, root, relPath, untracked)`：未跟踪文件用 `diff --no-index -- /dev/null <file>`，否则 `diff --`，若空再尝试 `diff --cached --`。

### 6.3 `MainActivity.java` 新增入口
- 标题栏新增 `ic_build`（🔧）按钮 → `compileAndRunCurrent()`（未就绪时自动触发解压并等待，就绪后 `runCurrentFileInTerminal()`）。
- `ensureToolchainOnLaunch()` / `confirmReinstallToolchain()` / `showToolchainInfo()` / `showToolchainError()`。
- `buildRunCommand` / `realCompilerName` / `hasRealToolchain` / `isBuiltinLangId`。
- `formatDocument()`（JSON 自研格式化 + 内置 clang-format）；`previewCurrent()` + `markdownToHtml()`（WebView 预览）。
- Git：`refreshGitNow()` / `gitInit()` / `gitShowStatus()` / `gitDiffCurrent()` / `gitCommitAll()` / `gitLog()` / `openGitDiff()` / `showGitOutput()`。
- 侧边栏新增回调：`onRunToolchain()`、`onOpenGitDiff(GitManager.Change)`、`onGitRefresh()`；欢迎页新增 `onOpenCompiler()`。

### 6.4 编辑器 `CodeEditorView`
- 保留原字面量 `find/findNext/findPrev/replaceCurrent/replaceAll/matches` 接口；
- 新增 `findRegex(...)`、`replaceCurrentRegex(...)`、`replaceAllRegex(...)`、`lastFindError()`、`expandReplacement(...)`（支持 `$1`、`$0`、`${name}`）；`MainActivity` 在 `findRegex` 开关打开时使用正则重载，非法正则显示错误提示。

### 6.5 C++ 核心 `core.cpp`
- `specs()` 新增 `sql`、`yaml`、`toml` 三种语言规则。
- `detectLang()` 新增大量扩展名与特殊文件名映射（详见 README 第 3 节）。
- `outlineJson()` 新增 Go / Rust / Ruby / PHP / Kotlin / C# / Lua / Swift / R 大纲正则。

---

## 7. 添加新功能的位置

| 想加的功能 | 修改位置 |
| --- | --- |
| 新命令（命令面板 `>` 可见） | `MainActivity.buildCommands()` 中 `c.add(new CmdDef(...))` |
| 新编译/运行语言 | `MainActivity.buildRunCommand()` + `realCompilerName()`；如需高亮再改 `core.cpp` 的 `specs()/detectLang()` 与 `LANG_IDS/LANG_NAMES` |
| 新工具链包 | 修改 `tools/build_toolchain.py` 的 `SEEDS`，重新生成 `toolchain.pak` 并替换 `app/src/main/assets/toolchain.pak` |
| 新 Git 操作 | `MainActivity` 中调用 `GitManager.run(...)`，输出走 `showGitOutput()` |
| 新格式化器 | `MainActivity.formatDocument()` 中增加分支（可调用内置 clang-format / 其他工具） |
| 新插件模板 | `PluginManager.templates()` |
| 新 C/C++ 静态分析规则 | `analyze.cpp` |
| 新语言高亮/注释/括号配置 | `core.cpp` 的 `specs()` 与 `detectLang()` |
| 新偏好项 | `Prefs.java` + `MainActivity.showSettings()`（已是 ScrollView）+ `applyUiPrefs()` |

---

## 8. 开发注意事项

1. **不要提交构建产物**：`app/build/`、`app/.cxx/`、`.gradle/`、`local.properties` 已在打包源码时排除；**源码包不包含 `assets/toolchain.pak`（gzip 压缩的 tar）**（1 GB 二进制），源码包只含文本与示例文件；APK 中已包含该资产。
2. **JNI 签名必须与 `NativeCore.java` 一致**：新增 native 方法时同步修改 `NativeCore.java` 与 `jni.cpp`。
3. **线程**：所有 `ToolchainManager.runSync` / `GitManager.*` 必须在后台线程调用，不要在 UI 线程阻塞；回调用 `runOnUiThread`。
4. **ABI 固定 arm64-v8a**：内置工具链所有 ELF 均为 aarch64 Android；x86_64 模拟器无法运行为 arm64 打包的工具链。
5. **不要改 targetSdk**：见 5.1。
6. **修改输入法相关逻辑**：请保留 `TYPE_TEXT_VARIATION_NORMAL` + `NO_SUGGESTIONS`。
7. **超时与输出**：`runSync` 输出上限 200 KB；编译长输出会截断，属预期行为。
8. **`assets/toolchain.pak`（gzip 压缩的 tar） 是硬链接/成品**：如果在本机构建时该文件不存在，APK 仍可编译但首次启动解压会失败提示；源码包刻意不附带它，需要按 5.2 重新生成后放入 `app/src/main/assets/toolchain.pak`。


---

## v3.0 轻量版构建与素材说明（新增）

### 1. 关键文件变化
- **已移除 `app/src/main/assets/toolchain.pak`**（不要放回 APK）。工具链归档单独托管，默认源见 `ToolchainManager.URL_PRIMARY / URL_SECONDARY`；也可在应用「设置 → 工具链下载源」自定义。
- 新增 `ScriptApiManager.java`、`ShortcutPinReceiver.java`、`core/DownloadEngine.java`、`tools/vscm-api.c`、`app/src/main/assets/api/vscm-api`、`assets/sample/demo-api.sh`。
- `app/build.gradle`：versionCode 6 / versionName `4.0.0`；无需再为 1 GB asset 设置 `noCompress pak`（保留也无害）。
- `AndroidManifest.xml`：新增 `VIBRATE`、`POST_NOTIFICATIONS`、`SYSTEM_ALERT_WINDOW`、`com.android.launcher.permission.INSTALL_SHORTCUT`；`MainActivity` 增加 `launchMode="singleTop"`；注册 `ShortcutPinReceiver`。

### 2. 编译脚本 API 客户端（仅当修改了 tools/vscm-api.c）
```bash
NDK=/home/user/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin
$NDK/aarch64-linux-android28-clang -static -Os -s \
  -o app/src/main/assets/api/vscm-api tools/vscm-api.c
```
产物约 431 KB，静态链接、无依赖；应用在工具链解压完成后自动复制到 `files/usr/bin/vscm-api` 并生成 `vscm-*` 快捷脚本。

### 3. 工具链归档下载源
- 归档：`/home/user/toolchain/toolchain.tar.gz`（1,049,165,189 字节，gzip 压缩 GNU tar，顶层 `usr/...`，保留 symlink/权限）。
- 本轮上传得到两个 CDN 短链（只支持 GET/Range，不支持 HEAD）：
  - 主镜像：`https://aka.doubaocdn.com/s/CI0UPBmesU`
  - 备镜像：`https://aka.doubaocdn.com/s/IVS4K24UlN`
- 若短链失效，重新上传归档后替换 `ToolchainManager` 中两个常量并重编 APK 即可。

### 4. 本轮宿主机测试
- `DownloadEngine`：用 Python 本地 HTTP 服务（302 重定向 + 206 Range + 每个分段首次中途断线）测试 4 线程下载、跨目录/跨运行续传、单连接续传、降级路径；输出文件 SHA-256 与源一致。
- `vscm-api`：编译 x86_64 主机版连接 mock server，验证 `toast / notify / battery / overlay / clipboard / vibrate / 错误返回` 的中英文 Base64 协议与参数拼接。
- Android 侧仍为编译期验证（本环境无 Android 模拟器/真机）；真机验证项见 `UNFINISHED.md`。

### 5. 构建命令（v3.0 实测约 1 分钟，APK 约 3.6–4 MB）
```bash
cd /home/user/Doubao/chats/38458794072151554/vscode-mobile
JAVA_HOME=/home/user/jdk17 ANDROID_HOME=/home/user/android-sdk ANDROID_SDK_ROOT=/home/user/android-sdk \
~/.gradle/wrapper/dists/gradle-8.14.3-bin/cv11ve7ro1n3o1j4so8xd9n66/gradle-8.14.3/bin/gradle \
  :app:assembleRelease --no-daemon \
  -Djavax.net.ssl.trustStore=/tmp/cacerts -Djavax.net.ssl.trustStorePassword=changeit
```
