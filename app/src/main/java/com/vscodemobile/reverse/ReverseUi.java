package com.vscodemobile.reverse;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vscodemobile.util.Theme;

/** 逆向工作室通用控件：延续 VS Code Dark+ 风格的卡片、按钮与标题栏 */
public final class ReverseUi {
    private ReverseUi() {
    }

    public static TextView tv(Context c, String text, int color, float size, boolean mono) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(size);
        if (mono) t.setTypeface(Typeface.MONOSPACE);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    public static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vertical(c);
        l.setPadding(Theme.dp(c, 12), Theme.dp(c, 12), Theme.dp(c, 12), Theme.dp(c, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF252526);
        bg.setStroke(Math.max(1, Theme.dp(c, 1)), 0xFF3C3C3C);
        bg.setCornerRadius(Theme.dpf(c, 6));
        l.setBackground(bg);
        return l;
    }

    public static Button btn(Context c, String text, boolean primary) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.DEFAULT, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setTextColor(0xFFFFFFFF);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(Theme.dp(c, 10), Theme.dp(c, 9), Theme.dp(c, 10), Theme.dp(c, 9));
        b.setBackground(buttonBg(c, primary));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private static StateListDrawable buttonBg(Context c, boolean primary) {
        int normal = primary ? Theme.ACCENT : 0xFF2D2D2D;
        int pressed = primary ? 0xFF02629E : 0xFF3A3D41;
        int disabled = 0xFF3A3A3A;
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{-android.R.attr.state_enabled}, round(c, disabled, primary ? 0xFF02629E : 0xFF454545));
        sd.addState(new int[]{android.R.attr.state_pressed}, round(c, pressed, primary ? 0xFF1F9CF0 : 0xFF555555));
        sd.addState(new int[]{}, round(c, normal, primary ? 0xFF1F9CF0 : 0xFF454545));
        return sd;
    }

    private static GradientDrawable round(Context c, int color, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setStroke(Math.max(1, Theme.dp(c, 1)), stroke);
        g.setCornerRadius(Theme.dpf(c, 5));
        return g;
    }

    public static LinearLayout topBar(Context c, String title, String subtitle, Runnable onBack,
                                      String actionText, Runnable onAction) {
        LinearLayout bar = horizontal(c);
        bar.setBackgroundColor(Theme.BG_TITLEBAR);
        bar.setPadding(Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6));
        Button back = btn(c, "返回", false);
        back.setOnClickListener(v -> {
            if (onBack != null) onBack.run();
        });
        bar.addView(back, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Theme.dp(c, 38)));

        LinearLayout col = vertical(c);
        TextView t = tv(c, title, Theme.FG_BRIGHT, 15f, false);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = tv(c, subtitle, Theme.FG_DIM, 9.5f, false);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(s);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Theme.dp(c, 6);
        bar.addView(col, clp);

        if (actionText != null && !actionText.isEmpty()) {
            Button act = btn(c, actionText, false);
            act.setOnClickListener(v -> {
                if (onAction != null) onAction.run();
            });
            bar.addView(act, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Theme.dp(c, 38)));
        }
        return bar;
    }

    public static View gap(Context c, int widthDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(Theme.dp(c, widthDp), 1));
        return v;
    }

    public static GradientDrawable chipBg(Context c, int color, int stroke) {
        return round(c, color, stroke);
    }

    public static View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Theme.dp(c, heightDp)));
        return v;
    }

    public static void weight(LinearLayout row, View child, float weight, int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        if (heightDp > 0) lp.height = Theme.dp(row.getContext(), heightDp);
        row.addView(child, lp);
    }
}