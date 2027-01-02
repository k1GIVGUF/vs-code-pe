# VS Code PE 内部插件（.vscm）开发说明（v5.3.1）

内部插件是一段 UTF-8 JSON，放在应用私有 `plugins/` 或当前工作区 `plugins/` 目录，扩展名 `.vscm`。在扩展面板点击即可启用 / 停用，启用后立即修改界面与输入方式。

v5.3.1 新增两类能力：**自定义背景图** 与 **按模块自定义尺寸 / 配色 / 显隐**。

## 最小清单

```json
{
  "vscmPlugin": "1.0",
  "name": "我的插件",
  "version": "1.0.0",
  "author": "你的名字",
  "description": "说明文字",
  "ui": {},
  "input": {}
}
```

## ui：修改界面

### 编辑器与全局（v5.3.0 已有）

| 字段 | 取值 | 作用 |
| --- | --- | --- |
| `editorBg` / `editorFg` | `#RRGGBB` / `#AARRGGBB` | 编辑区背景 / 默认文字颜色 |
| `gutterFg` / `cursor` / `selection` / `lineHighlight` | 颜色 | 行号、光标、选区、当前行高亮 |
| `statusBg` / `accent` | 颜色 | 状态栏背景 / 强调色（全栈按钮、面包屑文字） |
| `statusText` | 字符串 | 替换状态栏左侧“工作区”文字 |
| `hideActivityBar` / `hideStatusBar` / `hideBreadcrumb` | 布尔 | 隐藏对应组件 |
| `hideMinimap` / `hideIndentGuides` / `hideSymbolBar` | 布尔 | 隐藏缩略图、缩进参考线、底部快捷符号栏 |
| `compact` | 布尔 | 紧凑行距开关 |
| `lineHeight` | 0.9–2.2 | 行高倍率 |
| `fontSizeDelta` | -4–+12 | 编辑区字号增减 |
| `font` | `mono` / `sans` / `serif` / 绝对路径 | 编辑器字体（`mono` 为内置 JetBrains Mono） |
| `letterSpacing` | 0–0.3 | 额外字距 |
| `sidebarWidth` / `dockWidth` / `panelHeight` | dp 数值 | 侧栏 / 文件栏 / 底部面板尺寸 |
| `symbolBar` | 字符串数组 | 启用期间替换底部快捷符号（撤销/重做/保存始终保留） |

### 自定义背景图（v5.3.1 新增）

| 字段 | 取值 | 作用 |
| --- | --- | --- |
| `backgroundImage` | 字符串 | 图片路径：绝对路径、相对工作区根的路径、`@pick` / `@user`（使用设置里选择的图片）。设为 `@pick` 且尚未选图时，启用插件会自动弹出系统图片选择器 |
| `backgroundImageOpacity` | 0–1 数字 | 图片整体透明度，默认 0.45；为 0 时不显示 |
| `backgroundImageDim` | 0–1 数字 | 在图片上叠加黑色压暗层，默认 0；建议 0.2–0.5 保证文字可读 |
| `backgroundImageFit` | `cover` / `contain` / `stretch` / `center` | 填充方式，默认 `cover` |
| `backgroundImageScope` | `editor` / `all` | `editor`（默认）只在编辑区透出背景图；`all` 让整个界面透出（各模块自动半透明，也可在 `modules` 里自定义颜色） |

> 图片只在应用私有目录 / 工作区内读取；通过 `@pick` 选择的图片会复制到应用私有 `backgrounds/` 目录，单张上限 32 MB，解码时自动采样到最长边 2048px，避免 OOM。也可以在「设置 → 插件背景图」或命令面板「查看: 选择插件背景图…」里随时更换。

示例：编辑器背景图插件

```json
{
  "vscmPlugin": "1.0",
  "name": "自定义背景图",
  "version": "1.0.0",
  "author": "内置示例",
  "ui": {
    "backgroundImage": "@pick",
    "backgroundImageOpacity": 0.7,
    "backgroundImageDim": 0.25,
    "backgroundImageFit": "cover",
    "backgroundImageScope": "editor",
    "editorBg": "#661E1E1E",
    "editorFg": "#F2F2F2"
  }
}
```

### 模块尺寸与配色（v5.3.1 新增）

`ui.modules`（也可写在顶层 `modules`）是一个对象，键为模块名，值为该模块的覆盖项：

| 模块名 | 对应区域 | 可用尺寸字段（dp） |
| --- | --- | --- |
| `titleBar` | 顶部标题栏 | `height`（28–80，默认 38） |
| `activityBar` | 左侧活动栏 | `width`（28–80，默认 44） |
| `fileDock` | 文件栏 | `width`（76–260，默认取设置值） |
| `tabBar` | 标签栏 | `height`（24–72，默认 36） |
| `breadcrumb` | 面包屑 | `height`（16–48，默认 22） |
| `symbolBar` | 底部快捷符号栏 | `height`（20–72，默认 30） |
| `statusBar` | 底部状态栏 | `height`（16–48，默认 24） |
| `sidebar` | 侧栏抽屉 | `width`（180–460，默认取设置值） |
| `terminal` | 底部终端 / 问题面板 | `height`（90–460，默认取设置值） |
| `editor` | 编辑区 | 仅 `bg` / `fg`（由编辑器消费，优先于顶层 `editorBg` / `editorFg`） |

每个模块可写以下字段：

| 字段 | 取值 | 作用 |
| --- | --- | --- |
| `bg` | `#RRGGBB` / `#AARRGGBB` | 模块背景色，支持透明（如 `#00000000`、`#9911AA55`） |
| `fg` | 颜色 | 模块前景色（文字 / 图标着色） |
| `visible` | 布尔 | 是否显示该模块；不写则保持应用默认行为 |
| `height` / `width` | 正数 | 尺寸（dp），会按上下限夹取 |
| `minHeight` / `maxHeight` / `minWidth` / `maxWidth` | 正数 | 自定义上下限，同样受硬范围约束 |

多个插件同时启用时，`modules` 按模块名深合并：后面的插件只覆盖它写了的字段。未写 `bg` 时若 `backgroundImageScope` 为 `all` 会自动给默认底色加半透明，让背景图透出。

示例：模块尺寸与配色插件

```json
{
  "vscmPlugin": "1.0",
  "name": "模块尺寸与配色自定义",
  "version": "1.0.0",
  "author": "内置示例",
  "ui": {
    "modules": {
      "titleBar": { "height": 44, "bg": "#FF0F172A", "fg": "#FFE2E8F0" },
      "activityBar": { "width": 48, "bg": "#FF111827", "fg": "#FF94A3B8" },
      "fileDock": { "width": 152, "bg": "#FF111827" },
      "tabBar": { "height": 34, "bg": "#FF1E293B", "fg": "#FFE2E8F0" },
      "breadcrumb": { "height": 20, "bg": "#00000000", "fg": "#FF94A3B8" },
      "symbolBar": { "height": 34, "bg": "#FF111827", "fg": "#FFE2E8F0" },
      "statusBar": { "height": 26, "bg": "#FF0F172A", "fg": "#FFE2E8F0" },
      "sidebar": { "width": 280, "bg": "#FF111827" },
      "terminal": { "height": 170, "bg": "#FF0B1220" }
    }
  }
}
```

## input：修改输入方式

| 字段 | 取值 | 作用 |
| --- | --- | --- |
| `tabSize` | 1–8 | Tab 宽度 |
| `insertSpaces` | 布尔 | 使用空格缩进 |
| `autoClosing` | 布尔 | 自动闭合括号与引号 |
| `autoIndent` | 布尔 | 回车自动缩进 |
| `completionSingleChar` | 布尔 | 输入 1 个字符也弹出普通补全 |
| `rules` | 数组 | 输入替换规则 `{ mode, pattern, replace }` |

`rules[].mode`：

- `literal`：本次输入恰好等于 `pattern` 时替换为 `replace`；
- `regex`：本次输入完整匹配 Java 正则 `pattern` 时用 `replace` 替换；
- `suffix`：把光标前文本与本次输入拼在一起，若以 `pattern` 结尾则整体替换为 `replace`（如 `->` → `→`）。

## 示例：中文标点转英文 + 箭头

```json
{
  "vscmPlugin": "1.0",
  "name": "中文标点转英文 + 箭头",
  "version": "1.0.0",
  "author": "内置示例",
  "description": "输入中文标点时自动转成代码标点，输入 -> 自动变成 →",
  "input": {
    "completionSingleChar": true,
    "rules": [
      { "mode": "literal", "pattern": "，", "replace": "," },
      { "mode": "literal", "pattern": "。", "replace": "." },
      { "mode": "literal", "pattern": "；", "replace": ";" },
      { "mode": "suffix", "pattern": "->", "replace": "→" }
    ]
  }
}
```

多个已启用插件按文件名顺序叠加，后面的覆盖前面的同名字段；`modules` 深合并；规则按数组顺序匹配，命中即停。

## 校验规则速查

- 颜色只接受 `#RRGGBB` 或 `#AARRGGBB`；
- `backgroundImageFit` 只能是 `cover` / `contain` / `stretch` / `center`；
- `backgroundImageScope` 只能是 `editor` / `all`；
- `backgroundImageOpacity`、`backgroundImageDim` 必须是 0–1 的数字；
- `modules.<模块>.<数值字段>` 必须是正数，`visible` 必须是布尔；
- 未知模块名不会报错但不会生效；模块名字区分大小写；
- 插件文件上限 256 KB。

---

## 给其他 AI 助手的插件生成提示词

可直接把 [`AI-插件生成提示词-v5.3.1.txt`](AI-插件生成提示词-v5.3.1.txt) 全文发给任意 AI 助手，让它按规范生成 `.vscm` 插件。
