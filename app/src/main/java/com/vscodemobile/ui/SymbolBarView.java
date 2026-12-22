package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vscodemobile.util.Theme;

/** 手机端编码快捷符号栏：横向滚动的常用符号 / 撤销 / 重做 / 保存按钮 */
public class SymbolBarView extends HorizontalScrollView {

    public interface Listener {
        void onSymbol(String label);
    }

    private static final String[] SYMBOLS = {
            "⇥", "{}", "()", "[]", ";", ":", "=", "\"", "'", "<>", "->", "::",
            "#", "//", "/*", "&&", "||", "==", "!=", "++", "--", "_", "*", "&",
            "!", "|", "~", "?", "↵", "撤销", "重做", "保存"
    };

    private Listener listener;

    private int dp(int v) {
        return v * d;
    }

    private final int d;

    public SymbolBarView(Context c) {
        super(c);
        d = Theme.dp(c, 1);
        setBackgroundColor(0xFF252526);
        setHorizontalScrollBarEnabled(false);
        setFillViewport(false);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(3), dp(4), dp(3));
        for (String sym : SYMBOLS) {
            TextView tv = new TextView(c);
            tv.setText(sym);
            tv.setTextColor("保存".equals(sym) || "撤销".equals(sym) || "重做".equals(sym) ? 0xFF9CDCFE : 0xFFE0E0E0);
            tv.setTextSize(11.5f);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(9), dp(4), dp(9), dp(4));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF2D2D30);
            bg.setStroke(1, 0xFF3C3C3C);
            bg.setCornerRadius(d * 5);
            tv.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(4);
            tv.setOnClickListener(v -> {
                if (listener != null) listener.onSymbol(sym);
            });
            row.addView(tv, lp);
        }
        addView(row, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public void setListener(Listener l) {
        listener = l;
    }
}
