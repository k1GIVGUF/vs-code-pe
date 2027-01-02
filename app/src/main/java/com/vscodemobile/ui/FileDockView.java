package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.graphics.Color;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vscodemobile.R;
import com.vscodemobile.fs.Entry;
import com.vscodemobile.util.Theme;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面版风格的左侧文件栏：停靠在编辑区左侧的一列大文件列表，
 * 上半部分为「已打开」的编辑器（带未保存圆点与关闭按钮），
 * 下半部分为工作区全部文件。点击即可瞬间切换文件，无需关闭侧栏。
 */
public class FileDockView extends LinearLayout {

    public interface Listener {
        void onSelectTab(int index);
        void onCloseTab(int index);
        void onOpenFile(Entry e);
        void onQuickOpen();
        void onCollapse();
        void onNewFile();
        /** 长按文件行（v3.0：弹出编译 / 创建桌面快捷方式等菜单） */
        default void onFileLongPress(Entry e) {
        }
    }

    public static class OpenInfo {
        public String name;
        public boolean dirty;
        public boolean active;
    }

    public static class FileInfo {
        public String name;
        public String rel;
        public String lang;
        public boolean active;
        public Entry entry;
    }

    private final TextView headerCount;
    private final LinearLayout content;
    private final ScrollView scroll;
    private Listener listener;
    private final int d;
    private LinearLayout headerView;
    private TextView headerTitleView;
    private TextView headerQuickView;
    private TextView headerCollapseView;
    private TextView newBtnView;
    private int pluginBg = -1;
    private int pluginHeaderBg = -1;
    private int pluginFg = -1;

    /** v5.3.1：内部插件模块配色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg, int headerBg, int fg) {
        pluginBg = bg;
        pluginHeaderBg = headerBg;
        pluginFg = fg;
        setBackgroundColor(bg == -1 ? 0xFF252526 : bg);
        if (headerView != null) headerView.setBackgroundColor(headerBg == -1 ? 0xFF2D2D30 : headerBg);
        if (fg != -1) {
            if (headerTitleView != null) headerTitleView.setTextColor(fg);
            if (headerQuickView != null) headerQuickView.setTextColor(fg);
            if (headerCollapseView != null) headerCollapseView.setTextColor(fg);
            if (newBtnView != null) newBtnView.setTextColor(fg);
        } else {
            if (headerTitleView != null) headerTitleView.setTextColor(0xFFDDDDDD);
            if (headerQuickView != null) headerQuickView.setTextColor(0xFFCCCCCC);
            if (headerCollapseView != null) headerCollapseView.setTextColor(0xFFCCCCCC);
            if (newBtnView != null) newBtnView.setTextColor(0xFF9CDCFE);
        }
    }

    private int nameColor(int def) {
        return pluginFg != -1 ? pluginFg : def;
    }

    private int dp(int v) {
        return v * d;
    }

    public FileDockView(Context c) {
        super(c);
        d = Theme.dp(c, 1);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF252526);

        // 右侧分隔线
        LinearLayout outer = this;

        LinearLayout header = new LinearLayout(c);
        headerView = header;
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(0xFF2D2D30);
        header.setPadding(dp(8), 0, dp(2), 0);

        TextView title = new TextView(c);
        headerTitleView = title;
        title.setText("文件");
        title.setTextColor(0xFFDDDDDD);
        title.setTextSize(11);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        headerCount = new TextView(c);
        headerCount.setTextColor(0xFF8A8A8A);
        headerCount.setTextSize(9.5f);
        headerCount.setPadding(dp(5), 0, 0, 0);
        header.addView(headerCount, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView quick = new TextView(c);
        headerQuickView = quick;
        quick.setText("⌕");
        quick.setTextColor(0xFFCCCCCC);
        quick.setTextSize(14);
        quick.setGravity(Gravity.CENTER);
        quick.setPadding(dp(5), dp(2), dp(5), dp(2));
        quick.setOnClickListener(v -> {
            if (listener != null) listener.onQuickOpen();
        });
        header.addView(quick);

        TextView collapse = new TextView(c);
        headerCollapseView = collapse;
        collapse.setText("«");
        collapse.setTextColor(0xFFCCCCCC);
        collapse.setTextSize(13);
        collapse.setGravity(Gravity.CENTER);
        collapse.setPadding(dp(6), dp(2), dp(6), dp(2));
        collapse.setOnClickListener(v -> {
            if (listener != null) listener.onCollapse();
        });
        header.addView(collapse);

        outer.addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, dp(30)));

        View divider = new View(c);
        divider.setBackgroundColor(Theme.BORDER);
        outer.addView(divider, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(c);
        content.setOrientation(VERTICAL);
        content.setPadding(0, dp(2), 0, dp(8));
        scroll.addView(content, new FrameLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        outer.addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部：新建文件
        TextView newBtn = new TextView(c);
        newBtnView = newBtn;
        newBtn.setText("＋ 新建文件");
        newBtn.setTextColor(0xFF9CDCFE);
        newBtn.setTextSize(10.5f);
        newBtn.setGravity(Gravity.CENTER);
        newBtn.setBackgroundColor(0xFF2D2D30);
        newBtn.setPadding(0, dp(7), 0, dp(7));
        newBtn.setOnClickListener(v -> {
            if (listener != null) listener.onNewFile();
        });
        outer.addView(newBtn, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    /** 简单占位：FrameLayout.LayoutParams 在 ScrollView 下使用 */
    private static class FrameLayoutParams extends android.widget.FrameLayout.LayoutParams {
        FrameLayoutParams(int w, int h) {
            super(w, h);
        }
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setData(List<OpenInfo> open, List<FileInfo> files, boolean hasWorkspace) {
        content.removeAllViews();
        int total = open.size() + files.size();
        headerCount.setText("· " + total);

        // ---------- 已打开 ----------
        addSectionHeader("已打开  " + open.size());
        if (open.isEmpty()) {
            addHint("尚未打开文件\n可从下方文件列表选择，或使用快速打开");
        }
        for (int i = 0; i < open.size(); i++) {
            final int idx = i;
            final OpenInfo o = open.get(i);
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(o.active ? 0xFF37373D : 0x00000000);
            row.setPadding(0, 0, 0, 0);

            View bar = new View(getContext());
            bar.setBackgroundColor(o.active ? Theme.ACCENT : 0x00000000);
            row.addView(bar, new LayoutParams(dp(2), LayoutParams.MATCH_PARENT));

            ImageView icon = new ImageView(getContext());
            icon.setImageResource(R.drawable.ic_file);
            icon.setColorFilter(Theme.fileColor(o.name));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(12), dp(12));
            ilp.leftMargin = dp(6);
            row.addView(icon, ilp);

            TextView name = new TextView(getContext());
            name.setText(o.name);
            name.setTextColor(nameColor(o.active ? 0xFFFFFFFF : 0xFFCCCCCC));
            name.setTextSize(10.5f);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            nlp.leftMargin = dp(5);
            row.addView(name, nlp);

            TextView close = new TextView(getContext());
            close.setText(o.dirty ? "●" : "×");
            close.setTextColor(o.dirty ? 0xFFE7E7E7 : 0xFF8A8A8A);
            close.setTextSize(o.dirty ? 9 : 13);
            close.setGravity(Gravity.CENTER);
            close.setPadding(dp(4), 0, dp(5), 0);
            close.setOnClickListener(v -> {
                if (listener != null) listener.onCloseTab(idx);
            });
            row.addView(close, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)));

            row.setOnClickListener(v -> {
                if (listener != null) listener.onSelectTab(idx);
            });
            content.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(32)));
        }

        // ---------- 工作区 ----------
        if (hasWorkspace) {
            addSectionHeader("工作区  " + files.size());
            if (files.isEmpty()) addHint("工作区暂无文件");
            for (int i = 0; i < files.size(); i++) {
                final FileInfo f = files.get(i);
                LinearLayout row = new LinearLayout(getContext());
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(f.active ? 0xFF2A2D2E : 0x00000000);
                row.setPadding(0, 0, 0, 0);

                View bar = new View(getContext());
                bar.setBackgroundColor(f.active ? Theme.ACCENT : 0x00000000);
                row.addView(bar, new LayoutParams(dp(2), LayoutParams.MATCH_PARENT));

                ImageView icon = new ImageView(getContext());
                icon.setImageResource(R.drawable.ic_file);
                icon.setColorFilter(Theme.fileColor(f.name));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(11), dp(11));
                ilp.leftMargin = dp(7);
                row.addView(icon, ilp);

                LinearLayout texts = new LinearLayout(getContext());
                texts.setOrientation(VERTICAL);
                texts.setPadding(dp(5), 0, dp(2), 0);
                TextView name = new TextView(getContext());
                name.setText(f.name);
                name.setTextColor(nameColor(f.active ? 0xFFFFFFFF : 0xFFD0D0D0));
                name.setTextSize(10.5f);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                texts.addView(name);
                boolean showPath = f.rel != null && !f.rel.equals(f.name) && f.rel.contains("/");
                if (showPath) {
                    TextView sub = new TextView(getContext());
                    int slash = f.rel.lastIndexOf('/');
                    sub.setText(f.rel.substring(0, slash));
                    sub.setTextColor(0xFF7E7E7E);
                    sub.setTextSize(8.5f);
                    sub.setSingleLine(true);
                    sub.setEllipsize(TextUtils.TruncateAt.START);
                    texts.addView(sub);
                }
                row.addView(texts, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

                row.setOnClickListener(v -> {
                    if (listener != null && f.entry != null) listener.onOpenFile(f.entry);
                });
                row.setOnLongClickListener(v -> {
                    if (listener != null && f.entry != null) {
                        listener.onFileLongPress(f.entry);
                        return true;
                    }
                    return false;
                });
                content.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, showPath ? dp(38) : dp(28)));
            }
        }
    }

    private void addSectionHeader(String text) {
        TextView h = new TextView(getContext());
        h.setText(text);
        h.setTextColor(0xFF8A8A8A);
        h.setTextSize(9f);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setLetterSpacing(0.06f);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(9), dp(6), dp(6), dp(3));
        content.addView(h, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void addHint(String text) {
        TextView h = new TextView(getContext());
        h.setText(text);
        h.setTextColor(0xFF7A7A7A);
        h.setTextSize(9.5f);
        h.setPadding(dp(9), dp(4), dp(8), dp(8));
        h.setLineSpacing(0, 1.2f);
        content.addView(h, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }
}
