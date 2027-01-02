# VS Code PE 内部插件（.vscm）开发说明（v5.3.0）

内部插件是一段 UTF-8 JSON，放在应用私有 `plugins/` 或当前工作区 `plugins/` 目录，扩展名 `.vscm`。在扩展面板点击即可启用 / 停用，启用后立即修改界面与输入方式。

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

多个已启用插件按文件名顺序叠加，后面的覆盖前面的同名字段；规则按数组顺序匹配，命中即停。


---

## 给其他 AI 助手的插件生成提示词

可直接把 [`AI-插件生成提示词-v5.3.0.txt`](AI-插件生成提示词-v5.3.0.txt) 全文发给任意 AI 助手，让它按规范生成 `.vscm` 插件。
