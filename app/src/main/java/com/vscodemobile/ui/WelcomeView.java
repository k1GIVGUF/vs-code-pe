package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vscodemobile.util.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 欢迎页（延续桌面版 VS Code 的“开始 / 最近打开 / 入门”结构，采用克制的纯文字排版） */
public class WelcomeView extends ScrollView {

    public interface Listener {
        void onNewFile();

        void onOpenFile();

        void onOpenFolder();

        void onOpenSample();

        void onOpenRecent(String path);

        void onOpenShortcuts();

        void onOpenSettings();

        void onOpenCommands();

        void onOpenTerminal();

        default void onOpenCompiler() {
        }

        default void onOpenReverseStudio() {
        }

        default void onOpenAiStudio() {
        }

    }

    private Listener listener;
    private final LinearLayout content;
    private final LinearLayout recentBox;
    private final List<String> recent = new ArrayList<>();

    public WelcomeView(Context c) {
        super(c);
        setBackgroundColor(Theme.BG_EDITOR);
        setFillViewport(true);
        setVerticalScrollBarEnabled(false);

        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Theme.dp(c, 22), Theme.dp(c, 26), Theme.dp(c, 22), Theme.dp(c, 24));
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LogoView logo = new LogoView(c);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Theme.dp(c, 72), Theme.dp(c, 72));
        llp.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(logo, llp);

        TextView title = new TextView(c);
        title.setText("VS Code PE");
        title.setTextColor(0xFFE7E7E7);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Theme.dp(c, 12);
        content.addView(title, tlp);

        TextView sub = new TextView(c);
        sub.setText("桌面级移动开发环境 · 内置编译器 · APK 逆向工作室 · 内置 Operit AI 原版");
        sub.setTextColor(Theme.FG_DIM);
        sub.setTextSize(11);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Theme.dp(c, 4);
        slp.bottomMargin = Theme.dp(c, 10);
        content.addView(sub, slp);

        content.addView(sectionTitle("开始"));
        content.addView(linkRow("新建文件", () -> fire(l -> l.onNewFile())));
        content.addView(linkRow("打开文件…", () -> fire(l -> l.onOpenFile())));
        content.addView(linkRow("打开文件夹…", () -> fire(l -> l.onOpenFolder())));
        content.addView(linkRow("打开示例工作区", () -> fire(l -> l.onOpenSample())));

        content.addView(sectionTitle("最近打开"));
        recentBox = new LinearLayout(c);
        recentBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(recentBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        rebuildRecent();

        content.addView(sectionTitle("入门"));
        content.addView(walkCard("命令面板与快速打开", "输入 > 执行命令，@ 跳转符号，:行号 跳转行",
                () -> fire(l -> l.onOpenCommands())));
        content.addView(walkCard("键盘快捷键", "Ctrl+S 保存 · Ctrl+F 查找 · Ctrl+P 快速打开",
                () -> fire(l -> l.onOpenShortcuts())));
        content.addView(walkCard("设置与界面布局", "界面缩放、侧栏 / 文件栏 / 面板尺寸、左右停靠、字号与编辑器增强",
                () -> fire(l -> l.onOpenSettings())));
        content.addView(walkCard("集成终端", "内置 Bash 与 proot 工具链，支持 cd、管道与命令历史",
                () -> fire(l -> l.onOpenTerminal())));
        content.addView(walkCard("离线语言工具链", "按需下载并解压（约 1 GB）· Clang · OpenJDK · Python · Node.js · Go · Rust · Git",
                () -> fire(l -> l.onOpenCompiler())));
        content.addView(walkCard("APK 逆向工作室", "反编译 · Manifest 回编 · 资源表 · 逆向雷达 · 条目编辑 · 双包对比 · 重打包签名",
                () -> fire(l -> l.onOpenReverseStudio())));
        content.addView(walkCard("Operit AI（内置官方原版）", "安装包内置 Operit 官方原版 APK，首次点击释放安装，完成后自动系统分屏打开原版界面，UI 与功能零改动",
                () -> fire(l -> l.onOpenAiStudio())));

        TextView hint = new TextView(c);
        hint.setText("点击编辑区定位光标 · 长按文件可编译或创建桌面快捷方式 · 点击行号旁标记折叠代码 · 拖动右侧缩略图快速滚动");
        hint.setTextColor(0xFF7A7A7A);
        hint.setTextSize(10.5f);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0, 1.35f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Theme.dp(c, 18);
        content.addView(hint, hlp);
    }

    private void fire(java.util.function.Consumer<Listener> f) {
        if (listener != null) f.accept(listener);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setRecent(List<String> paths) {
        recent.clear();
        if (paths != null) recent.addAll(paths);
        rebuildRecent();
    }

    private void rebuildRecent() {
        if (recentBox == null) return;
        Context c = getContext();
        recentBox.removeAllViews();
        if (recent.isEmpty()) {
            TextView empty = new TextView(c);
            empty.setText("暂无最近打开的文件");
            empty.setTextColor(0xFF7A7A7A);
            empty.setTextSize(12);
            empty.setPadding(Theme.dp(c, 6), Theme.dp(c, 6), 0, Theme.dp(c, 6));
            recentBox.addView(empty);
            return;
        }
        for (String path : recent) {
            File f = new File(path);
            String name = f.getName();
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 4), Theme.dp(c, 6));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                if (listener != null) listener.onOpenRecent(path);
            });
            TextView t = new TextView(c);
            t.setText(name);
            t.setTextColor(0xFFCCCCCC);
            t.setTextSize(13);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(t);
            TextView p = new TextView(c);
            p.setText(path);
            p.setTextColor(0xFF7A7A7A);
            p.setTextSize(10);
            p.setSingleLine(true);
            p.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            row.addView(p);
            recentBox.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
    }

    private TextView sectionTitle(String text) {
        Context c = getContext();
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(0xFFBBBBBB);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.06f);
        tv.setPadding(Theme.dp(c, 2), Theme.dp(c, 16), 0, Theme.dp(c, 4));
        return tv;
    }

    private LinearLayout linkRow(String text, Runnable action) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(c, 6), Theme.dp(c, 8), Theme.dp(c, 4), Theme.dp(c, 8));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(0xFF3794FF);
        tv.setTextSize(14);
        row.addView(tv, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout walkCard(String title, String desc, Runnable action) {
        Context c = getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(Theme.dp(c, 12), Theme.dp(c, 10), Theme.dp(c, 10), Theme.dp(c, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF252526);
        bg.setStroke(Math.max(1, Theme.dp(c, 1)), 0xFF3C3C3C);
        bg.setCornerRadius(Theme.dpf(c, 6));
        card.setBackground(bg);
        card.setClickable(true);
        card.setOnClickListener(v -> action.run());

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextColor(0xFFE7E7E7);
        t.setTextSize(13);
        col.addView(t);
        TextView d = new TextView(c);
        d.setText(desc);
        d.setTextColor(0xFF9A9A9A);
        d.setTextSize(10.5f);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(d);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        card.addView(col, clp);

        TextView arrow = new TextView(c);
        arrow.setText("›");
        arrow.setTextColor(0xFF8A8A8A);
        arrow.setTextSize(18);
        card.addView(arrow);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Theme.dp(c, 7);
        card.setLayoutParams(lp);
        return card;
    }
}