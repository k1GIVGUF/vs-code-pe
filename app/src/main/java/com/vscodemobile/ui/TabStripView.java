package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vscodemobile.R;
import com.vscodemobile.util.Theme;

import java.util.ArrayList;
import java.util.List;

/** VS Code 编辑器标签栏：活动标签顶部蓝色指示条、未保存圆点、关闭按钮 */
public class TabStripView extends HorizontalScrollView {

    public interface Listener {
        void onSelectTab(int index);
        void onCloseTab(int index);
    }

    public static class TabInfo {
        public String name;
        public boolean dirty;
        public boolean active;
    }

    private final LinearLayout row;
    private Listener listener;
    private final float density;
    private int pluginBg = -1;
    private int pluginFg = -1;
    private final List<TabInfo> lastTabs = new ArrayList<>();
    private int lastActive = -1;

    /** v5.3.1：内部插件模块配色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg, int fg) {
        pluginBg = bg;
        pluginFg = fg;
        applyBaseStyle();
        renderTabs();
    }

    private void applyBaseStyle() {
        int bg = pluginBg != -1 ? pluginBg : 0xFF252526;
        setBackgroundColor(bg);
        row.setBackgroundColor(bg);
    }

    private static int withAlpha(int c, int alpha) {
        return Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c));
    }

    private static int dim(int c, float f) {
        return Color.argb(Color.alpha(c), Math.max(0, Math.min(255, (int) (Color.red(c) * f))),
                Math.max(0, Math.min(255, (int) (Color.green(c) * f))),
                Math.max(0, Math.min(255, (int) (Color.blue(c) * f))));
    }

    public TabStripView(Context c) {
        this(c, null);
    }

    public TabStripView(Context c, AttributeSet attrs) {
        super(c, attrs);
        density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xFF252526);
        setHorizontalScrollBarEnabled(false);
        setFillViewport(false);
        row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(0xFF252526);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setTabs(java.util.List<TabInfo> tabs, int activeIndex) {
        lastActive = activeIndex;
        lastTabs.clear();
        if (tabs != null) {
            for (TabInfo t : tabs) {
                TabInfo cp = new TabInfo();
                cp.name = t.name;
                cp.dirty = t.dirty;
                cp.active = t.active;
                lastTabs.add(cp);
            }
        }
        renderTabs();
    }

    private void renderTabs() {
        row.removeAllViews();
        applyBaseStyle();
        int activeBg = pluginBg != -1 ? pluginBg : Theme.BG_TAB_ACTIVE;
        int inactiveBg = pluginBg != -1 ? dim(pluginBg, 0.88f) : Theme.BG_TAB_INACTIVE;
        int activeFg = pluginFg != -1 ? pluginFg : 0xFFFFFFFF;
        int inactiveFg = pluginFg != -1 ? withAlpha(pluginFg, 165) : 0xFF969696;
        for (int i = 0; i < lastTabs.size(); i++) {
            final int index = i;
            TabInfo t = lastTabs.get(i);
            LinearLayout tab = new LinearLayout(getContext());
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setBackgroundColor(t.active ? activeBg : inactiveBg);
            tab.setClickable(true);
            tab.setLayoutParams(new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));

            View indicator = new View(getContext());
            indicator.setBackgroundColor(t.active ? Theme.ACCENT : 0x00000000);
            tab.addView(indicator, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(getContext(), 2)));

            LinearLayout content = new LinearLayout(getContext());
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Theme.dp(getContext(), 8);
            content.setPadding(pad, 0, Theme.dp(getContext(), 4), 0);

            ImageView icon = new ImageView(getContext());
            icon.setImageResource(R.drawable.ic_file);
            icon.setColorFilter(Theme.fileColor(t.name));
            int isz = Theme.dp(getContext(), 14);
            content.addView(icon, new LinearLayout.LayoutParams(isz, isz));

            TextView name = new TextView(getContext());
            name.setText(t.name);
            name.setTextColor(t.active ? activeFg : inactiveFg);
            name.setTextSize(12);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            name.setMaxWidth(Theme.dp(getContext(), 130));
            name.setTypeface(Typeface.DEFAULT);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            nlp.leftMargin = Theme.dp(getContext(), 6);
            content.addView(name, nlp);

            ImageView action = new ImageView(getContext());
            int asz = Theme.dp(getContext(), 22);
            action.setPadding(Theme.dp(getContext(), 4), Theme.dp(getContext(), 4), Theme.dp(getContext(), 4), Theme.dp(getContext(), 4));
            if (t.dirty) {
                action.setImageResource(R.drawable.ic_edit);
                action.setColorFilter(pluginFg != -1 ? withAlpha(pluginFg, 235) : 0xFFE7E7E7);
                action.setAlpha(0.95f);
            } else {
                action.setImageResource(R.drawable.ic_close);
                action.setColorFilter(pluginFg != -1 ? withAlpha(pluginFg, 200) : 0xFFC5C5C5);
                action.setAlpha(0.75f);
            }
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(asz, asz);
            alp.leftMargin = Theme.dp(getContext(), 4);
            content.addView(action, alp);

            tab.addView(content, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f));

            tab.setOnClickListener(v -> {
                if (listener != null) listener.onSelectTab(index);
            });
            action.setOnClickListener(v -> {
                if (listener != null) listener.onCloseTab(index);
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            lp.rightMargin = Theme.dp(getContext(), 1);
            row.addView(tab, lp);
        }
        post(() -> {
            if (lastActive >= 0 && lastActive < row.getChildCount()) {
                View v = row.getChildAt(lastActive);
                smoothScrollTo(Math.max(0, v.getLeft() - Theme.dp(getContext(), 40)), 0);
            }
        });
    }

    public void setEmpty() {
        lastTabs.clear();
        lastActive = -1;
        row.removeAllViews();
    }
}
