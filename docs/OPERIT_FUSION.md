# VS Code PE × Operit AI 融合说明（v5.0.0）

本文档说明把 Operit AI 的 Agent 内核、工具系统、记忆、MCP、Skills、工作流等能力融合进 VS Code PE（`com.vscodemobile`）的方案、对应关系、许可证说明与未完成项。实现全部在 `vs-code-pe` 工程内，不依赖外部 APK，不引入第二个应用。

## 1. 基线与来源

| 项 | 值 |
| --- | --- |
| PE 基线 | `k1GIVGUF/vs-code-pe` tag `v4.9.2` / commit `40a5755`（versionCode 18，versionName 4.9.2） |
| 参考仓库 | `AAswordman/Operit`（克隆到 `operit-reference/`，仅作源码参考与迁移来源，不包含其 APK、Logo、Compose 页面） |
| PE 原包名 / 签名 | `com.vscodemobile`；旧版调试证书 SHA-256 `5597b2b00b7761e642e4da478357ec93b74815655bd86b7cfa9cf99ca79b870f`。**本环境无该 keystore 私钥**，未重新生成证书；`signingConfigs.debug` 使用环境自带 Debug 证书（SHA-256 `78a39c5c0c8c18031f79d960b50fddcbcec9820d7d205026ef564a7be10e1f72`），详见 `UNFINISHED.md` |
| 新版本 | versionCode 19 / versionName 5.0.0 |

## 2. 许可证与版权说明

- Operit 仓库根目录 `LICENSE` 为 **MITNC-1.0**（MIT + NO CLAUDE 条款）：允许复制、修改、合并、发布、分发、再许可及销售，但要求保留版权与许可声明；Anthropic 及其关联方为排除方（Excluded Party）。
- 本工程（VS Code PE）不属于排除方；**未复制 Operit 的 Logo / 图标美术作品**（该美术作品有独立著作权登记，明确不在许可范围），也未复制其 Compose 页面、Kotlin 协程 UI 代码与第三方 APK。
- 部分 Operit 组件为 LGPL-3.0-only（见其 `LICENSES/`）；本工程只迁移设计思路与协议格式（工具注册表、权限模型、MCP JSON-RPC、SKILL.md、工作流 JSON 等），没有粘贴其 Kotlin 源码，所有实现均以 Java 在 `com.vscodemobile.agent` 包中重新编写。
- 迁移/参考清单与原始声明副本见 `docs/third_party/OPERIT_LICENSE.txt`。
- 本工程新增代码以与 PE 工程一致的许可发布。

## 3. Operit 模块 → PE 模块对应关系

| Operit 模块（Kotlin） | 作用 | PE 对应实现（Java） | 迁移方式 |
| --- | --- | --- | --- |
| `core/tools/AIToolHandler.kt`、`ToolRegistration.kt`、`ToolPackage.kt` | 工具注册表、参数校验、结果模型、执行限制 | `agent/ToolSpec.java`、`agent/ToolRegistry.java`、`agent/ToolContext.java` | 以 Java 重写：注册表 + JSON Schema 定义 + 按模式过滤 + 超时/取消 + 审批钩子 |
| `core/tools/defaultTool/standard/StandardFileSystemTools.kt` 等 | 文件/终端/HTTP/系统工具 | `agent/BuiltinTools.java` | 复用 PE 的 `AiWorkspace`、`ToolchainManager`（proot 工具链）、`GitManager`、系统服务，重新注册为统一工具 |
| `core/tools/defaultTool/PathValidator.kt` | 工作区路径校验 | `AiWorkspace.resolve()` 已有 | 复用 PE 原有安全解析（禁止越出工作区） |
| `core/tools/mcp/MCPToolExecutor.kt`、`McpRuntimeSession.kt` | MCP 客户端、工具调用、结果提取 | `agent/McpClient.java`、`agent/McpManager.java` | 以 Java 实现 JSON-RPC 2.0 over Streamable HTTP/SSE：`initialize`、`tools/list`、`tools/call`、`resources/read` |
| `core/tools/skill/SkillManager.kt`、`SkillPackage.kt` | SKILL.md 扫描、frontmatter 解析、技能包 | `agent/SkillManager.java` | Java 重写：YAML frontmatter 解析、目录/zip/URL 安装、启用停用、渐进式加载（索引 + 按需 `read_skill`） |
| `core/workflow/WorkflowExecutor.kt`、`WorkflowScheduler.kt` | 工作流执行与调度 | `agent/WorkflowEngine.java` | Java 重写：JSON 步骤（tool / llm / condition / loop / confirm）、变量插值、导入导出；定时调度见未完成项 |
| `data/model/Memory.kt`、`MemorySpace.kt` | 多层记忆 | `agent/MemoryStore.java` | Java 重写：会话/项目/用户三层 JSON 存储 + 关键词检索 + 向量检索接口预留 + AGENT.md 规则加载 |
| `core/chat/AIMessageManager.kt` | 会话与消息管理 | `agent/SessionStore.java` + 原 `AiStudioView` 会话保存 | 在 PE 原会话 JSON 基础增加会话列表/分支/搜索/导出 |
| `data/mcp/MCPRepository.kt` | MCP 服务器配置 | `agent/McpManager.java` 内 JSON 配置 | 文件存储 + 管理界面 |
| `plugins/toolpkg/*`、`core/tools/javascript/*` | 自定义工具包（JS 等） | `agent/ToolPackageManager.java` | Java 重写：`.vcp` JSON 工具包（shell / python / js），经内置工具链执行，缺工具链时回退内置运行时 |
| `core/tools/ToolPermission*`、`ui/permissions/*` | 工具权限审批 | `agent/PermissionStore.java` + `ToolRegistry.approve()` + `AiStudioView` 弹窗 | Java 重写：每工具 Allow/Ask/Deny，默认 Ask，本次允许/永久允许/拒绝，危险操作展示命令、路径或 diff |
| `data/model/Workflow.kt`、`ui/features/chat/*` | 规划/任务清单/步骤 | `agent/AgentEngine.java`（`update_plan` 工具、步骤列表） | 以 Java 重建任务计划与步骤记录 |
| `core/tools/defaultTool/accessbility/*` | 无障碍设备自动化 | —— | **未迁移**（需独立 AccessibilityService 与用户逐项授权，见第 5 节） |
| Compose UI（`ui/features/*`、`ui/theme/*`） | 全量界面 | —— | **不迁移**：保留 PE 原生 Java View 界面，仅在现有 AI 面板增加模式切换、Agent 菜单、权限弹窗 |

## 4. 新增能力与落点

### 4.1 Agent 内核（`agent/AgentEngine.java`）
- 同进程、同工作区多步循环：请求模型 → 解析 `tool_calls` → 审批 → 执行工具 → 回传结果 → 继续，直到无工具调用或达到轮次/Token 预算上限。
- 流式输出（复用 `AiChatClient` 的 SSE）、思考过程折叠（原界面能力）、停止（`CancelToken`）、重试。
- 统计 `promptTokens / completionTokens / totalTokens`，预算上限可在 AI 面板「Agent」菜单设置。
- 上下文压缩：消息字符数超过阈值时调用模型生成摘要，替换较早消息。
- 工作模式：Ask / Plan / Agent / Code，模式提示词与工具可用集合随模式变化（Ask/Plan 只允许只读工具，Plan 额外要求先输出计划；Agent/Code 允许写文件与终端）。

### 4.2 工具与权限（`agent/ToolRegistry.java`、`BuiltinTools.java`、`PermissionStore.java`）
- 工具全部带 JSON Schema 参数定义；每次调用默认走「Ask」审批（可在权限管理里设为永久允许/拒绝/恢复询问）。
- 高危工具（终端、删除、覆盖、Git 提交、插件下载等）审批弹窗显示**完整命令 / 路径 / diff**。
- 内置工具清单（按类别）：
  - 文件：`list_files`、`read_file`、`search_code`、`write_file`、`replace_in_file`、`delete_path`、`file_info`、`todo_scan`、`zip_workspace`
  - 终端/构建：`run_terminal`、`compile_run`、`git_status`、`git_diff`、`git_commit`、`git_log`
  - 网络：`web_search`、`web_fetch`（真实 HTTP 请求 + 正文提取 + 来源 URL）
  - 系统：`device_info`、`battery_info`、`notify`、`clipboard`、`share_text`、`vibrate`、`open_app`
  - Agent：`update_plan`、`spawn_agent`（Architect / Coder / Reviewer / Tester / Researcher）、`memory_add` / `memory_search` / `memory_list`、`list_skills` / `read_skill`
  - 动态工具：MCP 工具 `mcp_<服务器>_<工具>`、工具包 `pkg_<名称>`
- 超时与取消：每个工具在独立线程执行并带超时；`CancelToken` 取消时中断等待。

### 4.3 记忆（`agent/MemoryStore.java`）
- 三份 JSON：`files/agent/memory/session.json`、`project.json`、`user.json`。
- 支持查看、添加、删除、导入导出、关键词检索（FTS 风格打分），预留 `VectorIndex` 接口（未内置向量模型，见未完成项）。
- 自动加载工作区 `.vscodepe/AGENT.md`（以及根目录 `AGENT.md`）作为项目规则注入系统提示词。

### 4.4 检查点与计划
- `agent/CheckpointManager.java`：每次写入前复制原文件到 `files/agent/checkpoints/<id>/`，记录清单；可从 AI 面板一键回滚到检查点并通知编辑器刷新。
- `update_plan` 工具维护任务清单（步骤 + 状态），AI 面板显示当前计划与进度。

### 4.5 Skills、MCP、ToolPkg、工作流、多模型
- `SkillManager`：目录 `files/agent/skills/`，内置 7 个技能（编码、调试、重构、测试、安全审计、APK 分析、项目初始化），首次运行写入；SKILL.md 带 frontmatter（name/description/tools）。支持 zip 与 URL 安装。
- `McpClient` / `McpManager`：`files/agent/mcp.json` 保存服务器（名称、URL、Token），支持添加/测试/删除、拉取工具并注册进 `ToolRegistry`；Streamable HTTP（含 `text/event-stream` 响应解析）与普通 JSON 响应均支持。
- `ToolPackageManager`：`files/agent/toolpkg/*.vcp` JSON 工具包（`runtime`: shell/python/js、`entry`/`file`、`parameters` JSON Schema）。
- `WorkflowEngine`：`files/agent/workflows/*.json`，步骤类型 tool/llm/condition/loop/confirm，支持 `{{变量}}` 插值、导入导出、一键运行。
- `ModelProfiles`：`files/agent/models.json` 多档案（名称/类型/端点/Key 池/模型/额外请求头），聊天、摘要、视觉可分配不同档案；失败自动切换 Key 与回退档案。
- `LlmClient`：OpenAI 兼容（流式，复用原 `AiChatClient`）、Anthropic Messages、Gemini generateContent（非流式适配）；Ollama / LM Studio 直接填 OpenAI 兼容端点。

### 4.6 语音与多模态
- 系统 `RecognizerIntent` 语音输入按钮、`TextToSpeech` 朗读按钮，权限/能力不可用时隐藏或提示（不显示假按钮）。
- 图片附件：模型支持视觉时（OpenAI 兼容 image_url 内容）可附带，UI 从系统选择器选择后以 base64 data URL 发送。

### 4.7 会话与任务
- 会话存储升级为 `files/agent/sessions/*.json`，支持列表、重命名、置顶、归档、搜索、分支、导出 Markdown/JSON；任务步骤记录保存在会话目录，失败可重试。

## 5. 未完成项（同步写入 UNFINISHED.md）

1. 无障碍设备自动化（点击/滑动/读屏）未实现：需要独立 `AccessibilityService`、用户逐项授权及前台服务，涉及面大，本轮只保留接口位，不影响编辑器主流程。
2. MCP stdio 传输未实现（Android 上子进程管道与进程保活复杂）；仅支持 Streamable HTTP / SSE。
3. 工作流定时调度未接入系统闹钟/后台任务（无 AndroidX WorkManager）；当前为手动一键运行。
4. 向量检索仅有接口，未内置 embedding 模型。
5. MNN / llama.cpp 本地模型未接入，仅支持 OpenAI 兼容端点（Ollama、LM Studio 等）。
6. Anthropic / Gemini 仅支持非流式；OpenAI 兼容走流式。
7. 无障碍/Shizuku/Root 增强、工具包市场在线下载等未做。
8. 动态真机验证未执行（沙箱无 arm64 Android 运行环境），仅完成静态编译与签名/包信息校验。
