package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.vscodemobile.util.Theme;

import java.util.List;

/** VS Code 风格代码补全列表项：图标 + 名称 + 类型说明 */
public class SuggestionAdapter extends BaseAdapter {

    public static class Item {
        public String label;
        public String detail;
        public String glyph;
        public String body;
        public int color;
        public boolean snippet;
    }

    private final Context context;
    private final List<Item> items;
    private final int itemHeight;

    public SuggestionAdapter(Context c, List<Item> items) {
        this.context = c;
        this.items = items;
        this.itemHeight = Theme.dp(c, 32);
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Context c = context;
        LinearLayout row;
        if (convertView instanceof LinearLayout) {
            row = (LinearLayout) convertView;
        } else {
            row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLayoutParams(new ListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHeight));
            row.setPadding(Theme.dp(c, 8), 0, Theme.dp(c, 10), 0);

            TextView glyph = new TextView(c);
            glyph.setTag("glyph");
            glyph.setTypeface(Typeface.MONOSPACE);
            glyph.setTextSize(13);
            glyph.setGravity(Gravity.CENTER);
            row.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(c, 22), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView label = new TextView(c);
            label.setTag("label");
            label.setTypeface(Typeface.MONOSPACE);
            label.setTextSize(12.5f);
            label.setSingleLine(true);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            llp.leftMargin = Theme.dp(c, 6);
            row.addView(label, llp);

            TextView detail = new TextView(c);
            detail.setTag("detail");
            detail.setTextSize(10.5f);
            detail.setSingleLine(true);
            row.addView(detail);
        }
        Item it = items.get(position);
        TextView glyph = (TextView) row.findViewWithTag("glyph");
        TextView label = (TextView) row.findViewWithTag("label");
        TextView detail = (TextView) row.findViewWithTag("detail");
        glyph.setText(it.glyph);
        glyph.setTextColor(it.color);
        label.setText(it.label);
        label.setTextColor(0xFFE7E7E7);
        detail.setText(it.detail);
        detail.setTextColor(0xFF8A8A8A);
        return row;
    }
}
