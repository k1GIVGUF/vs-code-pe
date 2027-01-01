# VS Code PE v5.0.2 代码评审与修复记录

评审对象：WorkBuddy 提供的 v5.0.1 源码（`VS-Code-PE-source-v5.0.1.zip`）
评审重点：工具链下载、在线/离线双版本、版本信息一致性、发行与源码卫生
结论：**已修复 5 个影响发布与下载可用性的问题，v5.0.2 可构建、可选双版本发布。**

## 一、发现的问题与处理

| 级别 | 位置 | 问题 | 处理 |
| --- | --- | --- | --- |
| 高 | `ToolchainManager.probeUrls()` | 只对 HEAD 405 回退 Range GET；部分加速源对 HEAD 返回 403/400；更严重的是回退后 `getContentLengthLong()` 拿到的是 206 分片的 1 字节，会覆盖期望大小并触发 `clearDownloadCache()`，造成已下载缓存被误删、下载反复失败 | 403/400/405 均回退 Range GET；解析 `Content-Range` 中的总大小；动态赋期望大小时只接受 > 500 MB 的值 |
| 高 | `app/build.gradle`、`ToolchainManager.installInternal()` | 只有单一下载路径，没有真正的离线版；用户要求的“安装包内置全部工具”无法实现 | 增加 `online` / `offline` 两个 productFlavor；`offline` 打入 `assets/toolchain.pak`；离线版跳过网络直接校验并流式解压，解压前检查约 2.9 GB 空间 |
| 高 | `ToolchainManager` 下载源 | 默认源 `toolchain-v3` Release 实际不存在，实测 404；仅 GitHub + ghproxy 两条源，单点故障即是评论区 403 的根因 | 改为 5 条内置源（GitHub 直链、ghproxy.net、gh-proxy.com、gh-proxy.org、ghproxy.cfd）+ 用户自定义源优先；新增 GitHub Actions 工作流 `publish-toolchain.yml` 把 10 个分片合并校验后发布到 `toolchain-v3` Release |
| 中 | `MainActivity.java` | 关于页仍写 5.0.0 / versionCode 19；在线包体积提示「约 4 MB」与实测 3.8 MB 有出入；“与旧版同证书可直接覆盖”表述不严谨 | 版本信息统一为 5.0.2 / 21；按版本分流文案；证书经 `apksigner verify --print-certs` 实测与 v4.9.2 一致（SHA-256 `5597b2b0…`），保留可覆盖安装说明并改为实测口径 |
| 中 | 仓库与源码包 | GitHub 仓库根目录历史提交了从 v4.3.0 到 v4.9.2 的大量 APK 和源码 zip；源码压缩包若把 1 GB `toolchain.pak` 硬链接一起打包会变成超大源码包 | `.gitignore` 增加 `*.apk`、`*.aab`、`*.idsig`、`app/src/offline/assets/toolchain.pak`；源码 zip 排除 `build/`、`.gradle/`、APK 与工具链资产，只留源码（GitHub 根目录历史文件清理见发布记录） |

## 二、验证记录

- `assembleOnlineRelease`：`BUILD SUCCESSFUL`，APK 约 3.8 MB，`unzip -l` 确认不含 `assets/toolchain.pak`。
- `assembleOfflineRelease`：`BUILD SUCCESSFUL`，APK 约 1005 MB，含 `assets/toolchain.pak`（1,049,165,189 字节，与 `/home/user/toolchain/toolchain.tar.gz` 硬链接同源）。
- `aapt dump badging`：两包均为 `com.vscodemobile`、versionCode 21、versionName 5.0.2。
- `apksigner verify --print-certs`：两包签名证书 SHA-256 均为 `5597b2b00b7761e642e4da478357ec93b74815655bd86b7cfa9cf99ca79b870f`（与 v4.9.2 一致）。
- `sha256sum` 工具链归档：`160a6ba20be534d804b2411db42b7500fad0c2fcd664aa7410c3bc0f28fe8076`。

## 三、仍存在的已知边界（如实说明）

1. **工具链仅 arm64-v8a**：离线包与工具链均为 64 位；32 位设备不在 v5.0.2 支持范围。
2. **离线包体积大**：约 1005 MB，首次安装需要约 2.9 GB 可用空间用于解压，安装前请确认存储。
3. **`ghproxy.cfd` 可能返回人机校验 HTML**：已放在 5 条源的最后兜底；若该源返回 HTML，下载引擎会因大小/内容校验失败自动尝试其他源。后续可再观察替换为更稳定的镜像。
4. **未在真机上完整跑完离线首次解压**：本环境为 Linux 构建机，已完成构建、解包内容核对与签名校验；首次启动解压耗时与个别机型存储权限差异需真机回归。
5. **AI Agent 与反编译管理器代码**：本次只针对发布阻塞项做定向评审，未对 Operit Agent 全部工具做逐行审计；涉及 `run_terminal` 等能力有权限审批与超时保护，但 AI 生成内容仍需用户自行审阅。
