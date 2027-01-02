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

import com.vscodemobile.util.Fonts;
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
        /** v5.3.0：已收藏的语法提示，排序时优先置顶 */
        public boolean favorite;
        /** 收藏项的插入内容（为空表示只插入 label） */
        public String favoriteBody;
    }

    public interface OnFavoriteToggleListener {
        void onToggleFavorite(Item item);
    }

    private final Context context;
    private final List<Item> items;
    private final int itemHeight;
    private int selectedIndex = 0;
    private OnFavoriteToggleListener favoriteListener;

    public SuggestionAdapter(Context c, List<Item> items) {
        this.context = c;
        this.items = items;
        this.itemHeight = Theme.dp(c, 32);
    }

    public void setOnFavoriteToggleListener(OnFavoriteToggleListener l) {
        favoriteListener = l;
    }

    /** v5.2.0：高亮当前补全项，回车 / 点击都确认这一项。 */
    public void setSelectedIndex(int index) {
        selectedIndex = index;
        notifyDataSetChanged();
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
            glyph.setTypeface(Fonts.bundledMono(c));
            glyph.setTextSize(13);
            glyph.setGravity(Gravity.CENTER);
            row.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(c, 22), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView label = new TextView(c);
            label.setTag("label");
            label.setTypeface(Fonts.bundledMono(c));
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

            TextView star = new TextView(c);
            star.setTag("star");
            star.setTextSize(15);
            star.setGravity(Gravity.CENTER);
            star.setPadding(Theme.dp(c, 4), 0, Theme.dp(c, 2), 0);
            row.addView(star, new LinearLayout.LayoutParams(Theme.dp(c, 24), ViewGroup.LayoutParams.MATCH_PARENT));
        }
        Item it = items.get(position);
        TextView glyph = (TextView) row.findViewWithTag("glyph");
        TextView label = (TextView) row.findViewWithTag("label");
        TextView detail = (TextView) row.findViewWithTag("detail");
        TextView star = (TextView) row.findViewWithTag("star");
        boolean sel = position == selectedIndex;
        row.setBackgroundColor(sel ? 0xFF094771 : 0x00000000);
        glyph.setText(it.glyph);
        glyph.setTextColor(it.color);
        label.setText(it.label);
        label.setTextColor(sel ? 0xFFFFFFFF : 0xFFE7E7E7);
        detail.setText(it.detail);
        detail.setTextColor(sel ? 0xFFD6E9FF : 0xFF8A8A8A);
        // 星标：实心金色=已收藏；空心灰色=未收藏。点按即可收藏 / 取消（长按整行同样有效）。
        star.setText(it.favorite ? "★" : "☆");
        star.setTextColor(it.favorite ? 0xFFFFD54F : (sel ? 0xFFB8C7D9 : 0xFF666A70));
        star.setOnClickListener(v -> {
            if (favoriteListener != null) favoriteListener.onToggleFavorite(it);
        });
        return row;
    }
}
