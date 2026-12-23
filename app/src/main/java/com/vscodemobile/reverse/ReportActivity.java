package com.vscodemobile.reverse;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Theme;

/** 通用只读报告页：展示解剖报告、逆向雷达、资源表、搜索与对比结果 */
public class ReportActivity extends Activity {
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_SUBTITLE = "subtitle";
    public static final String EXTRA_TEXT = "text";

    private String reportText = "";
    private String reportTitle = "报告";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Theme.setUiScale(new Prefs(this).uiScale());
        } catch (Throwable ignored) {
        }
        Intent it = getIntent();
        reportTitle = it.getStringExtra(EXTRA_TITLE);
        if (reportTitle == null) reportTitle = "报告";
        String subtitle = it.getStringExtra(EXTRA_SUBTITLE);
        reportText = it.getStringExtra(EXTRA_TEXT);
        if (reportText == null) reportText = "";

        LinearLayout root = ReverseUi.vertical(this);
        root.setBackgroundColor(Theme.BG_EDITOR);
        root.addView(ReverseUi.topBar(this, reportTitle, subtitle == null ? "只读报告 · 可复制或分享" : subtitle,
                this::finish, "复制", this::copyReport), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Theme.dp(this, 52)));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Theme.BG_EDITOR);
        sv.setFillViewport(true);
        TextView tv = ReverseUi.tv(this, reportText, 0xFFD4D4D4, 11.5f, true);
        tv.setTextIsSelectable(true);
        tv.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 28));
        sv.addView(tv, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void copyReport() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(reportTitle, reportText));
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}