package com.vscodemobile.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Fonts;
import com.vscodemobile.util.Theme;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 手机端编码快捷符号栏（v5.3.0：符号区可自定义）。
 * 常用符号来自设置（可长按符号栏或从设置进入编辑，持久化到 Prefs）；
 * 撤销 / 重做 / 保存三个动作按钮固定保留，不参与自定义。
 * 内部插件（.vscm）的 ui.symbolBar 启用期间会临时覆盖这里的符号区。
 */
public class SymbolBarView extends HorizontalScrollView {

    public interface Listener {
        void onSymbol(String label);
    }

    private static final String[] ACTIONS = {"撤销", "重做", "保存"};
    private static final int MAX_SYMBOLS = 60;

    private Listener listener;
    private final int d;
    private List<String> pluginSymbols = null; // 非 null 时由内部插件接管符号区
    private int pluginBg = -1;
    private int pluginFg = -1;

    /** v5.3.1：内部插件模块配色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg, int fg) {
        pluginBg = bg;
        pluginFg = fg;
        setBackgroundColor(bg == -1 ? 0xFF252526 : bg);
        buildRow();
    }

    private int dp(int v) {
        return v * d;
    }

    public SymbolBarView(Context c) {
        super(c);
        d = Math.max(1, Theme.dp(c, 1));
        setBackgroundColor(0xFF252526);
        setHorizontalScrollBarEnabled(false);
        setFillViewport(false);
        buildRow();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** 内部插件覆盖符号区；传 null 恢复用户自定义设置。 */
    public void setPluginSymbols(List<String> list) {
        pluginSymbols = list == null ? null : new ArrayList<>(list);
        buildRow();
    }

    public boolean hasPluginSymbols() {
        return pluginSymbols != null;
    }

    /** 设置变化后重新读取 Prefs 并刷新。 */
    public void reload() {
        buildRow();
    }

    private List<String> effectiveSymbols() {
        if (pluginSymbols != null) return new ArrayList<>(pluginSymbols);
        return new Prefs(getContext()).symbolBarItems();
    }

    private void buildRow() {
        removeAllViews();
        setBackgroundColor(pluginBg == -1 ? 0xFF252526 : pluginBg);
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(3), dp(4), dp(3));

        List<String> symbols = effectiveSymbols();
        if (symbols.isEmpty()) {
            for (String x : Prefs.DEFAULT_SYMBOLS) symbols.add(x);
        }
        for (String raw : symbols) {
            final String sym = raw;
            row.addView(makeChip(c, sym, false));
        }
        for (String act : ACTIONS) {
            row.addView(makeChip(c, act, true));
        }
        // 长按空白区域也可进入自定义；每个符号长按同样触发。
        row.setOnLongClickListener(v -> {
            showCustomizeDialog();
            return true;
        });
        addView(row, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView makeChip(Context c, final String sym, boolean action) {
        TextView tv = new TextView(c);
        tv.setText(sym);
        int fg = pluginFg != -1 ? pluginFg : (action ? 0xFF9CDCFE : 0xFFE0E0E0);
        tv.setTextColor(fg);
        tv.setTextSize(11.5f);
        // v5.3.0：符号栏统一使用内置 JetBrains Mono，避免符号宽窄不一、与编辑区字体不一致。
        tv.setTypeface(Fonts.bundledMono(c));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable bg = new GradientDrawable();
        int chipColor = 0xFF2D2D30;
        if (pluginBg != -1) {
            int a = Color.alpha(pluginBg);
            if (a == 0) {
                chipColor = 0x332D2D30;
            } else {
                chipColor = Color.argb(Math.max(a, 200), Math.min(255, Color.red(pluginBg) + 22),
                        Math.min(255, Color.green(pluginBg) + 22), Math.min(255, Color.blue(pluginBg) + 22));
            }
        }
        bg.setColor(chipColor);
        bg.setStroke(1, 0xFF3C3C3C);
        bg.setCornerRadius(d * 5);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(4);
        tv.setOnClickListener(v -> {
            if (listener != null) listener.onSymbol(action ? sym : mapSpecial(sym));
        });
        tv.setOnLongClickListener(v -> {
            showCustomizeDialog();
            return true;
        });
        return tv;
    }

    /** 支持在自定义栏里写 空格 / \t / \n 这类不可见符号。 */
    private static String mapSpecial(String s) {
        if ("空格".equals(s)) return " ";
        if ("\\t".equals(s)) return "\t";
        if ("\\n".equals(s)) return "\n";
        return s;
    }

    /** 自定义快捷符号对话框（设置与长按符号栏共用）。 */
    public void showCustomizeDialog() {
        Context c = getContext();
        StringBuilder sb = new StringBuilder();
        if (pluginSymbols != null) {
            for (String s : pluginSymbols) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(s);
            }
        } else {
            List<String> cur = new Prefs(c).symbolBarItems();
            for (String s : cur) {
                if (sb.length() > 0) sb.append(' ');
                if (" ".equals(s)) sb.append("空格");
                else if ("\t".equals(s)) sb.append("\\t");
                else if ("\n".equals(s)) sb.append("\\n");
                else sb.append(s);
            }
        }
        EditText input = new EditText(c);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(14);
        input.setText(sb.toString());
        input.setSelection(input.getText().length());
        input.setHint("用空格或逗号分隔，例如：⇥ {} () [] ; : = ->");
        int pad = dp(16);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, dp(8), pad, dp(4));
        TextView tip = new TextView(c);
        tip.setText("符号区可自由增删、排序（最多 " + MAX_SYMBOLS + " 个）。\n支持写：空格、\\t（Tab）、\\n（换行）。\n撤销 / 重做 / 保存由工具栏固定保留。");
        tip.setTextSize(12);
        tip.setTextColor(0xFF9A9A9A);
        tip.setPadding(0, 0, 0, dp(8));
        box.addView(tip);
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (pluginSymbols != null) {
            TextView warn = new TextView(c);
            warn.setText("当前有内部插件正在接管符号栏；这里的修改会保存为你的默认配置，禁用插件后生效。");
            warn.setTextSize(11.5f);
            warn.setTextColor(0xFFFFCC80);
            warn.setPadding(0, dp(6), 0, 0);
            box.addView(warn);
        }
        AlertDialog dlg = new AlertDialog.Builder(c)
                .setTitle("自定义底部快捷符号")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    List<String> parsed = parseSymbols(input.getText().toString());
                    if (parsed.isEmpty()) {
                        Toast.makeText(c, "至少保留一个符号（可点“恢复默认”）", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new Prefs(c).setSymbolBarItems(parsed);
                    reload();
                    Toast.makeText(c, "已保存 " + parsed.size() + " 个快捷符号", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("恢复默认", (d, w) -> {
                    new Prefs(c).resetSymbolBarItems();
                    reload();
                    Toast.makeText(c, "已恢复默认符号栏", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
    }

    /** 解析用户输入：支持空格 / 中英文逗号分隔，保留 <>、->、//、== 这类组合符号。 */
    public static List<String> parseSymbols(String raw) {
        Set<String> set = new LinkedHashSet<>();
        if (raw != null) {
            String[] parts = raw.trim().split("[\\s,，]+");
            for (String p : parts) {
                if (p == null) continue;
                String t = p.trim();
                if (t.isEmpty()) continue;
                // 允许通过转义输入空格 / 换行
                if ("\\s".equals(t)) t = "空格";
                if (t.length() > 12) t = t.substring(0, 12);
                set.add(t);
                if (set.size() >= MAX_SYMBOLS) break;
            }
        }
        return new ArrayList<>(set);
    }
}
