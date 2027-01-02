package com.vscodemobile.core;

import android.content.Context;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * v5.3.0 内部插件引擎（.vscm）。
 *
 * 与“脚本插件”（.py/.js/.sh/.java/.cpp，只能跑一段程序）不同，内部插件直接参与应用
 * 内核状态拼装：可以修改界面（配色 / 隐藏组件 / 行高 / 字号 / 快捷符号栏 / 状态栏文案），
 * 也可以修改输入方式（Tab、空格缩进、自动闭合、单字符触发补全、输入替换规则等）。
 * 多个已启用插件按安装顺序叠加，后启用的覆盖先启用的同名字段；禁用后立即恢复。
 *
 * 插件文件是 UTF-8 JSON（扩展名 .vscm），最小示例：
 * {
 *   "vscmPlugin": "1.0",
 *   "name": "我的插件",
 *   "version": "1.0.0",
 *   "author": "作者",
 *   "description": "说明",
 *   "ui": { ... },
 *   "input": { ... }
 * }
 */
public final class InternalPluginEngine {
    private InternalPluginEngine() {}

    public static final String EXT = ".vscm";

    public static class InputRule {
        /** literal / regex / suffix */
        public String mode = "literal";
        public String pattern = "";
        public String replace = "";
    }

    public static class Overlay {
        public final JSONObject ui = new JSONObject();
        public final JSONObject input = new JSONObject();
        public final List<InputRule> rules = new ArrayList<>();
        public final List<String> applied = new ArrayList<>();

        public boolean isEmpty() {
            return ui.length() == 0 && input.length() == 0 && rules.isEmpty();
        }

        public String uiString(String key, String def) {
            if (!ui.has(key) || ui.isNull(key)) return def;
            return String.valueOf(ui.opt(key));
        }

        public boolean uiBool(String key, boolean def) {
            return ui.has(key) ? ui.optBoolean(key, def) : def;
        }

        public int uiColor(String key, int def) {
            if (!ui.has(key)) return def;
            return parseColor(ui.optString(key, ""), def);
        }

        public float uiFloat(String key, float def) {
            if (!ui.has(key)) return def;
            try {
                Object v = ui.opt(key);
                if (v instanceof Number) return ((Number) v).floatValue();
                return Float.parseFloat(String.valueOf(v));
            } catch (Exception e) {
                return def;
            }
        }

        public int uiInt(String key, int def) {
            if (!ui.has(key)) return def;
            try {
                Object v = ui.opt(key);
                if (v instanceof Number) return ((Number) v).intValue();
                return Integer.parseInt(String.valueOf(v).trim());
            } catch (Exception e) {
                return def;
            }
        }

        public boolean inputBool(String key, boolean def) {
            return input.has(key) ? input.optBoolean(key, def) : def;
        }

        public int inputInt(String key, int def) {
            if (!input.has(key)) return def;
            try {
                Object v = input.opt(key);
                if (v instanceof Number) return ((Number) v).intValue();
                return Integer.parseInt(String.valueOf(v).trim());
            } catch (Exception e) {
                return def;
            }
        }

        public String inputString(String key, String def) {
            if (!input.has(key) || input.isNull(key)) return def;
            return String.valueOf(input.opt(key));
        }
    }

    public static int parseColor(String s, int def) {
        if (s == null) return def;
        String t = s.trim();
        if (t.isEmpty()) return def;
        if (!t.startsWith("#")) return def;
        try {
            String h = t.substring(1);
            if (h.length() == 6) h = "FF" + h;
            if (h.length() != 8) return def;
            return (int) Long.parseLong(h, 16);
        } catch (Exception e) {
            return def;
        }
    }

    /** 解析并校验插件清单；返回错误信息，合法时返回 null。 */
    public static String validate(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!o.has("vscmPlugin")) return "缺少 \"vscmPlugin\": \"1.0\" 字段，不是内部插件";
            String name = o.optString("name", "").trim();
            if (name.isEmpty()) return "缺少插件名称 name";
            JSONObject ui = o.optJSONObject("ui");
            if (ui != null) {
                JSONArray syms = ui.optJSONArray("symbolBar");
                if (syms != null) {
                    for (int i = 0; i < syms.length(); i++) {
                        if (syms.optString(i, "").isEmpty()) return "ui.symbolBar 中存在空符号";
                    }
                }
                for (String key : new String[]{"editorBg", "editorFg", "gutterFg", "cursor", "selection",
                        "lineHighlight", "statusBg", "accent"}) {
                    if (ui.has(key) && parseColor(ui.optString(key, ""), Integer.MIN_VALUE) == Integer.MIN_VALUE) {
                        return "ui." + key + " 不是合法的 #RRGGBB / #AARRGGBB 颜色";
                    }
                }
            }
            JSONObject in = o.optJSONObject("input");
            if (in != null) {
                JSONArray arr = in.optJSONArray("rules");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject r = arr.optJSONObject(i);
                        if (r == null) return "input.rules[" + i + "] 不是对象";
                        String mode = r.optString("mode", "literal");
                        String pat = r.optString("pattern", "");
                        if (pat.isEmpty()) return "input.rules[" + i + "].pattern 不能为空";
                        if ("regex".equals(mode)) {
                            try {
                                java.util.regex.Pattern.compile(pat);
                            } catch (Exception e) {
                                return "input.rules[" + i + "] 正则无效：" + e.getMessage();
                            }
                        } else if (!"literal".equals(mode) && !"suffix".equals(mode)) {
                            return "input.rules[" + i + "].mode 只能是 literal / regex / suffix";
                        }
                    }
                }
            }
            return null;
        } catch (Exception e) {
            return "JSON 解析失败：" + e.getMessage();
        }
    }

    /** 汇总所有已启用的内部插件，生成叠加后的内核补丁。 */
    public static Overlay build(Context c, List<PluginManager.Plugin> plugins) {
        Overlay ov = new Overlay();
        if (plugins == null) return ov;
        for (PluginManager.Plugin p : plugins) {
            if (p == null || !p.internal || p.manifest == null) continue;
            boolean enabled = p.enabled;
            if (!enabled) {
                try {
                    enabled = new Prefs(c).isInternalPluginEnabled(p.path);
                } catch (Exception ignored) {
                }
            }
            if (!enabled) continue;
            JSONObject ui = p.manifest.optJSONObject("ui");
            if (ui != null) mergeObject(ov.ui, ui);
            JSONObject in = p.manifest.optJSONObject("input");
            if (in != null) mergeObject(ov.input, in);
            JSONArray arr = p.manifest.optJSONArray("rules");
            if (arr == null && in != null) arr = in.optJSONArray("rules");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject r = arr.optJSONObject(i);
                    if (r == null) continue;
                    InputRule rule = new InputRule();
                    rule.mode = r.optString("mode", "literal");
                    rule.pattern = r.optString("pattern", "");
                    rule.replace = r.optString("replace", "");
                    if (!rule.pattern.isEmpty()) ov.rules.add(rule);
                }
            }
            ov.applied.add(p.name);
        }
        return ov;
    }

    private static void mergeObject(JSONObject dst, JSONObject src) {
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            try {
                dst.put(k, src.opt(k));
            } catch (Exception ignored) {
            }
        }
    }

    // ================================================================ 示例插件清单

    public static String sampleMinimal() {
        return "{\n"
                + "  \"vscmPlugin\": \"1.0\",\n"
                + "  \"name\": \"极简专注 UI\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"author\": \"内置示例\",\n"
                + "  \"description\": \"隐藏活动栏与缩略图，收紧行高，修改编辑器与状态栏配色\",\n"
                + "  \"ui\": {\n"
                + "    \"editorBg\": \"#101418\",\n"
                + "    \"editorFg\": \"#D7DEE6\",\n"
                + "    \"gutterFg\": \"#5C6773\",\n"
                + "    \"cursor\": \"#7FE7FF\",\n"
                + "    \"selection\": \"#264F78\",\n"
                + "    \"lineHighlight\": \"#18212A\",\n"
                + "    \"statusBg\": \"#123B4A\",\n"
                + "    \"statusText\": \"专注模式\",\n"
                + "    \"hideActivityBar\": true,\n"
                + "    \"hideMinimap\": true,\n"
                + "    \"lineHeight\": 1.32\n"
                + "  },\n"
                + "  \"input\": {\n"
                + "    \"tabSize\": 2,\n"
                + "    \"insertSpaces\": true\n"
                + "  }\n"
                + "}\n";
    }

    public static String sampleInput() {
        return "{\n"
                + "  \"vscmPlugin\": \"1.0\",\n"
                + "  \"name\": \"中文标点转英文 + 箭头\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"author\": \"内置示例\",\n"
                + "  \"description\": \"输入中文标点时自动转成代码标点，输入 -> 自动变成 →，并开启单字符补全\",\n"
                + "  \"ui\": {\n"
                + "    \"compact\": false\n"
                + "  },\n"
                + "  \"input\": {\n"
                + "    \"autoClosing\": true,\n"
                + "    \"completionSingleChar\": true,\n"
                + "    \"rules\": [\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"，\", \"replace\": \",\" },\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"。\", \"replace\": \".\" },\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"；\", \"replace\": \";\" },\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"：\", \"replace\": \":\" },\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"（\", \"replace\": \"(\" },\n"
                + "      { \"mode\": \"literal\", \"pattern\": \"）\", \"replace\": \")\" },\n"
                + "      { \"mode\": \"suffix\", \"pattern\": \"->\", \"replace\": \"→\" }\n"
                + "    ]\n"
                + "  }\n"
                + "}\n";
    }

    public static String sampleStatus() {
        return "{\n"
                + "  \"vscmPlugin\": \"1.0\",\n"
                + "  \"name\": \"状态栏与符号栏改造\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"author\": \"内置示例\",\n"
                + "  \"description\": \"把状态栏改成墨绿色并写入自定义文字，替换底部快捷符号栏\",\n"
                + "  \"ui\": {\n"
                + "    \"statusBg\": \"#1B5E20\",\n"
                + "    \"statusText\": \"我的工作区\",\n"
                + "    \"hideBreadcrumb\": true,\n"
                + "    \"symbolBar\": [\";\", \":\", \"=\", \"(\", \")\", \"{\", \"}\", \"->\", \"=>\", \"<\", \">\", \"?\", \"!\"]\n"
                + "  }\n"
                + "}\n";
    }

    /** 内置插件开发说明（插件管理与设置中展示）。 */
    public static String docs() {
        return "内部插件（.vscm）是一段 JSON，可直接修改 VS Code PE 的界面与输入方式，\n"
                + "不再只是“跑一段脚本”。安装并启用后立即生效，禁用后立即恢复默认。\n\n"
                + "【最小清单】\n"
                + "{\n"
                + "  \"vscmPlugin\": \"1.0\",\n"
                + "  \"name\": \"插件名\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"author\": \"作者\",\n"
                + "  \"description\": \"说明\",\n"
                + "  \"ui\": { ... },\n"
                + "  \"input\": { ... }\n"
                + "}\n\n"
                + "【ui：修改界面】\n"
                + "• editorBg / editorFg / gutterFg / cursor / selection / lineHighlight / statusBg / accent：#RRGGBB 或 #AARRGGBB\n"
                + "• hideActivityBar / hideStatusBar / hideBreadcrumb / hideMinimap / hideIndentGuides / hideSymbolBar：true / false\n"
                + "• compact：true / false；lineHeight：0.9～2.2；fontSizeDelta：-4～+12\n"
                + "• font：\"mono\"（内置 JetBrains Mono）/ \"sans\" / \"serif\" / 字体文件绝对路径\n"
                + "• statusText：替换状态栏左侧“工作区”文字\n"
                + "• symbolBar：字符串数组，启用期间替换底部快捷符号（撤销/重做/保存始终保留）\n"
                + "• sidebarWidth / dockWidth / panelHeight：dp 数值（重启界面后完全生效）\n\n"
                + "【input：修改输入方式】\n"
                + "• tabSize：2 / 4 / 8；insertSpaces：true / false\n"
                + "• autoClosing：true / false；autoIndent：true / false\n"
                + "• completionSingleChar：true 时输入 1 个字符也弹出普通补全（收藏项本来就支持首字母触发）\n"
                + "• rules：输入替换规则数组，每条为 { mode, pattern, replace }\n"
                + "  – literal：输入内容恰好等于 pattern 时替换为 replace（如 “，” → “,”）\n"
                + "  – regex：输入内容完整匹配正则 pattern 时用 replace 替换（Java 正则）\n"
                + "  – suffix：把光标前已输入文本与本次输入拼在一起，若以 pattern 结尾则整体替换（如 -> → →）\n\n"
                + "多个已启用插件按安装顺序叠加，后启用的覆盖同名字段；规则按数组顺序匹配，命中即停。\n"
                + "插件文件放在应用私有 plugins/ 或当前工作区 plugins/ 目录，扩展名为 .vscm。";
    }
}
