package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.vscodemobile.R;
import com.vscodemobile.util.Theme;

/** VS Code 左侧活动栏：资源管理器 / 搜索 / 源代码管理 / 运行和调试 / 扩展，底部为设置 */
public class ActivityBarView extends View {

    public interface OnSelectListener {
        void onSelect(int index);
    }

    public static final int IDX_EXPLORER = 0;
    public static final int IDX_SEARCH = 1;
    public static final int IDX_SOURCE = 2;
    public static final int IDX_RUN = 3;
    public static final int IDX_EXTENSIONS = 4;
    public static final int IDX_FILES = 5;
    public static final int IDX_SETTINGS = 6;

    private final int[] icons = {
            R.drawable.ic_explorer, R.drawable.ic_search, R.drawable.ic_source,
            R.drawable.ic_run, R.drawable.ic_extensions, R.drawable.ic_files, R.drawable.ic_settings
    };
    private final Drawable[] drawables = new Drawable[icons.length];
    private final int[] badges = new int[icons.length];
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBadgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBadgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int selected = IDX_EXPLORER;
    private float itemHeight;
    private float baseItemHeight;
    private float topPad;
    private int pluginBg = -1;
    private int pluginFg = -1;
    private OnSelectListener listener;

    /** v5.3.1：内部插件模块配色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg, int fg) {
        pluginBg = bg;
        pluginFg = fg;
        setBackgroundColor(bg == -1 ? 0xFF333333 : bg);
        invalidate();
    }

    public ActivityBarView(Context c) {
        this(c, null);
    }

    public ActivityBarView(Context c, AttributeSet attrs) {
        super(c, attrs);
        setBackgroundColor(0xFF333333);
        itemHeight = Theme.dpf(c, 46);
        baseItemHeight = itemHeight;
        topPad = Theme.dpf(c, 6);
        for (int i = 0; i < icons.length; i++) {
            drawables[i] = c.getDrawable(icons[i]);
        }
        pBadgeBg.setColor(0xFFC74E39);
        pBadgeText.setColor(0xFFFFFFFF);
        pBadgeText.setTextAlign(Paint.Align.CENTER);
        pBadgeText.setTypeface(Typeface.DEFAULT_BOLD);
        pBadgeText.setTextSize(Theme.sp(c, 8.5f));
    }

    public void setOnSelectListener(OnSelectListener l) {
        listener = l;
    }

    public void setSelected(int idx) {
        if (idx >= 0 && idx < icons.length && idx != IDX_SETTINGS) {
            selected = idx;
            invalidate();
        }
    }

    public int getSelected() {
        return selected;
    }

    public void setBadge(int idx, int count) {
        if (idx < 0 || idx >= badges.length) return;
        int c = Math.max(0, count);
        if (badges[idx] != c) {
            badges[idx] = c;
            invalidate();
        }
    }

    private float itemTop(int i) {
        if (i == IDX_SETTINGS) {
            return getHeight() - topPad - itemHeight;
        }
        return topPad + i * itemHeight;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) itemHeight = Math.min(baseItemHeight, (h - topPad * 2) / icons.length);
        else itemHeight = baseItemHeight;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < icons.length; i++) {
            float top = itemTop(i);
            float cx = w / 2f;
            float cy = top + itemHeight / 2f;
            Drawable d = drawables[i];
            float iconSize = Math.min(Theme.dpf(getContext(), 24), itemHeight * 0.58f);
            int size = (int) iconSize;
            d.setBounds((int) (cx - size / 2f), (int) (cy - size / 2f), (int) (cx + size / 2f), (int) (cy + size / 2f));
            int selColor = pluginFg != -1 ? pluginFg : 0xFFFFFFFF;
            int normColor = pluginFg != -1 ? Color.argb(165, Color.red(pluginFg), Color.green(pluginFg), Color.blue(pluginFg)) : 0xFF858585;
            if (i == selected && i != IDX_SETTINGS) {
                d.setTint(selColor);
                pFill.setColor(selColor);
                canvas.drawRect(0, top + itemHeight * 0.16f, 2 * density, top + itemHeight * 0.84f, pFill);
            } else {
                d.setTint(normColor);
            }
            d.draw(canvas);
            if (badges[i] > 0) {
                String txt = badges[i] > 99 ? "99+" : String.valueOf(badges[i]);
                float r = txt.length() > 2 ? 9 * density : 7.5f * density;
                float bx = cx + size * 0.34f;
                float by = cy - size * 0.34f;
                canvas.drawCircle(bx, by, r, pBadgeBg);
                canvas.drawText(txt, bx, by + 3.2f * density, pBadgeText);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float y = e.getY();
            for (int i = 0; i < icons.length; i++) {
                float top = itemTop(i);
                if (y >= top && y < top + itemHeight) {
                    if (i != IDX_SETTINGS) {
                        selected = i;
                        invalidate();
                    }
                    if (listener != null) listener.onSelect(i);
                    return true;
                }
            }
        }
        return true;
    }
}
