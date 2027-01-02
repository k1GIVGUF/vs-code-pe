package com.vscodemobile.core;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** 设置项：字号、缩进、编辑器增强开关、最近文件 */
public final class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("vscode_mobile", Context.MODE_PRIVATE);
    }

    public int fontSize() { return sp.getInt("font_size", 13); }
    public void setFontSize(int v) { sp.edit().putInt("font_size", v).apply(); }

    public int tabSize() { return sp.getInt("tab_size", 4); }
    public void setTabSize(int v) { sp.edit().putInt("tab_size", v).apply(); }

    public boolean insertSpaces() { return sp.getBoolean("insert_spaces", true); }
    public void setInsertSpaces(boolean v) { sp.edit().putBoolean("insert_spaces", v).apply(); }

    public boolean minimap() { return sp.getBoolean("minimap", true); }
    public void setMinimap(boolean v) { sp.edit().putBoolean("minimap", v).apply(); }

    public boolean indentGuides() { return sp.getBoolean("indent_guides", true); }
    public void setIndentGuides(boolean v) { sp.edit().putBoolean("indent_guides", v).apply(); }

    public boolean autoClosing() { return sp.getBoolean("auto_closing", true); }
    public void setAutoClosing(boolean v) { sp.edit().putBoolean("auto_closing", v).apply(); }

    public boolean matchWords() { return sp.getBoolean("match_words", true); }
    public void setMatchWords(boolean v) { sp.edit().putBoolean("match_words", v).apply(); }

    public boolean autoSave() { return sp.getBoolean("auto_save", false); }
    public void setAutoSave(boolean v) { sp.edit().putBoolean("auto_save", v).apply(); }

    public boolean compact() { return sp.getBoolean("compact", true); }
    public void setCompact(boolean v) { sp.edit().putBoolean("compact", v).apply(); }

    public boolean fileDock() { return sp.getBoolean("file_dock", true); }
    public void setFileDock(boolean v) { sp.edit().putBoolean("file_dock", v).apply(); }

    public boolean symbolBar() { return sp.getBoolean("symbol_bar", true); }
    public void setSymbolBar(boolean v) { sp.edit().putBoolean("symbol_bar", v).apply(); }

    // ---- 界面密度与布局自定义（v3.0 新增） ----
    /** 全局界面缩放：0.70 ~ 1.20，默认 0.88（一屏显示更多内容） */
    public float uiScale() { return clampFloat(sp.getFloat("ui_scale", 0.88f), 0.70f, 1.20f); }
    public void setUiScale(float v) { sp.edit().putFloat("ui_scale", clampFloat(v, 0.70f, 1.20f)).apply(); }

    /** 侧边抽屉宽度（dp）：200 ~ 380 */
    public int sidebarWidth() { return clampInt(sp.getInt("sidebar_width", 250), 200, 380); }
    public void setSidebarWidth(int v) { sp.edit().putInt("sidebar_width", clampInt(v, 200, 380)).apply(); }

    /** 文件栏宽度（dp）：76 ~ 220 */
    public int dockWidth() { return clampInt(sp.getInt("dock_width", 108), 76, 220); }
    public void setDockWidth(int v) { sp.edit().putInt("dock_width", clampInt(v, 76, 220)).apply(); }

    /** 终端/问题面板高度（dp）：110 ~ 380 */
    public int panelHeight() { return clampInt(sp.getInt("panel_height", 170), 110, 380); }
    public void setPanelHeight(int v) { sp.edit().putInt("panel_height", clampInt(v, 110, 380)).apply(); }

    /** 文件栏停靠位置：false=编辑区左侧（默认），true=编辑区右侧 */
    public boolean dockRight() { return sp.getBoolean("dock_right", false); }
    public void setDockRight(boolean v) { sp.edit().putBoolean("dock_right", v).apply(); }

    /** 自定义工具链下载源；为空时使用内置 CDN 源 */
    public String toolchainUrl() { return sp.getString("toolchain_url", ""); }
    public void setToolchainUrl(String v) { sp.edit().putString("toolchain_url", v == null ? "" : v.trim()).apply(); }

    private static int clampInt(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float clampFloat(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }


    // ================================================================ v5.3.0：字体 / 快捷符号 / 补全收藏 / 内部插件

    /** 编辑器字体："" 或 "mono" 表示内置 JetBrains Mono；也支持 "sans" / "serif" / 导入字体的绝对路径。 */
    public String editorFontPath() { return sp.getString("editor_font", ""); }
    public void setEditorFontPath(String path) { sp.edit().putString("editor_font", path == null ? "" : path.trim()).apply(); }

    /** v5.3.1：插件背景图（@pick / @user 模式使用的用户自定义图片路径）。 */
    public String backgroundImage() { return sp.getString("background_image", ""); }
    public void setBackgroundImage(String path) { sp.edit().putString("background_image", path == null ? "" : path.trim()).apply(); }

    public static final String[] DEFAULT_SYMBOLS = {
            "⇥", "{}", "()", "[]", ";", ":", "=", "\"", "'", "<>", "->", "::", "#", "//", "/*",
            "&&", "||", "==", "!=", "++", "--", "_", "*", "&", "!", "|", "~", "?", "↵"
    };

    /** 自定义底部快捷符号（仅符号区；撤销/重做/保存由工具栏固定提供）。 */
    public List<String> symbolBarItems() {
        List<String> out = new ArrayList<>();
        String raw = sp.getString("symbol_bar_items", "");
        if (raw == null || raw.isEmpty()) {
            for (String x : DEFAULT_SYMBOLS) out.add(x);
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String x = arr.optString(i, "");
                if (!x.isEmpty()) out.add(x);
            }
        } catch (Exception ignored) {
        }
        if (out.isEmpty()) for (String x : DEFAULT_SYMBOLS) out.add(x);
        return out;
    }

    public void setSymbolBarItems(List<String> items) {
        JSONArray arr = new JSONArray();
        if (items != null) {
            for (String x : items) {
                if (x != null && !x.isEmpty()) arr.put(x);
            }
        }
        sp.edit().putString("symbol_bar_items", arr.toString()).apply();
    }

    public void resetSymbolBarItems() { sp.edit().remove("symbol_bar_items").apply(); }

    /** 语法补全收藏项：label 为触发缩写，body 为插入内容（为空表示只插入 label；| 表示光标位置）。 */
    public static class Favorite {
        public String label;
        public String body;
        public Favorite(String label, String body) { this.label = label; this.body = body == null ? "" : body; }
    }

    public List<Favorite> favoriteCompletions() {
        List<Favorite> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("completion_favorites", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String label = o.optString("label", "").trim();
                if (label.isEmpty()) continue;
                out.add(new Favorite(label, o.optString("body", "")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public void saveFavoriteCompletions(List<Favorite> list) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (Favorite f : list) {
                if (f == null || f.label == null || f.label.trim().isEmpty()) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("label", f.label.trim());
                    o.put("body", f.body == null ? "" : f.body);
                    arr.put(o);
                } catch (Exception ignored) {
                }
            }
        }
        sp.edit().putString("completion_favorites", arr.toString()).apply();
    }

    /** 收藏或取消收藏一条补全；返回 true 表示现在处于已收藏状态。 */
    public boolean toggleFavorite(String label, String body) {
        if (label == null || label.trim().isEmpty()) return false;
        String l = label.trim();
        List<Favorite> list = favoriteCompletions();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).label.equals(l)) {
                list.remove(i);
                saveFavoriteCompletions(list);
                return false;
            }
        }
        list.add(new Favorite(l, body == null ? "" : body));
        saveFavoriteCompletions(list);
        return true;
    }

    public boolean isFavorite(String label) {
        if (label == null) return false;
        for (Favorite f : favoriteCompletions()) if (f.label.equals(label)) return true;
        return false;
    }

    /** 已启用的内部插件绝对路径集合（.vscm：可改界面 / 输入规则 / 快捷键提示等）。 */
    public Set<String> enabledInternalPlugins() {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("internal_plugins_enabled", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) out.add(p);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public boolean isInternalPluginEnabled(String path) {
        return path != null && enabledInternalPlugins().contains(path);
    }

    public void setInternalPluginEnabled(String path, boolean enabled) {
        if (path == null) return;
        Set<String> set = enabledInternalPlugins();
        if (enabled) set.add(path); else set.remove(path);
        JSONArray arr = new JSONArray();
        for (String p : set) arr.put(p);
        sp.edit().putString("internal_plugins_enabled", arr.toString()).apply();
    }

    public int sampleVersion() { return sp.getInt("sample_version", 0); }
    public void setSampleVersion(int v) { sp.edit().putInt("sample_version", v).apply(); }

    public String lastFolder() { return sp.getString("last_folder", null); }
    public void setLastFolder(String uri) { sp.edit().putString("last_folder", uri).apply(); }

    public int lineHeight() { return sp.getInt("line_height", 0); }
    public void setLineHeight(int v) { sp.edit().putInt("line_height", v).apply(); }

    public void resetDefaults() {
        sp.edit()
                .putInt("font_size", 13)
                .remove("editor_font")
                .remove("background_image")
                .remove("symbol_bar_items")
                .putInt("tab_size", 4)
                .putBoolean("insert_spaces", true)
                .putBoolean("minimap", true)
                .putBoolean("indent_guides", true)
                .putBoolean("auto_closing", true)
                .putBoolean("match_words", true)
                .putBoolean("auto_save", false)
                .putBoolean("compact", true)
                .putBoolean("file_dock", true)
                .putBoolean("symbol_bar", true)
                .putFloat("ui_scale", 0.88f)
                .putInt("sidebar_width", 250)
                .putInt("dock_width", 108)
                .putInt("panel_height", 170)
                .putBoolean("dock_right", false)
                .apply();
    }

    // ---- 最近打开的文件（本地绝对路径） ----

    public List<String> recentFiles() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("recent_files", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) out.add(p);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public void addRecent(String path) {
        if (path == null || path.isEmpty()) return;
        List<String> list = recentFiles();
        list.remove(path);
        list.add(0, path);
        while (list.size() > 8) list.remove(list.size() - 1);
        JSONArray arr = new JSONArray();
        for (String p : list) arr.put(p);
        sp.edit().putString("recent_files", arr.toString()).apply();
    }

    public void clearRecent() {
        sp.edit().putString("recent_files", "[]").apply();
    }
}
