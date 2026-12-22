package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.vscodemobile.R;

/**
 * Visual Studio Code 风格的应用标志：蓝色折叠带状图形，透明背景，与桌面图标保持一致。
 * 使用高清位图按视图尺寸等比居中绘制，边缘开启双线性过滤。
 */
public class LogoView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private Bitmap logo;

    public LogoView(Context c) {
        this(c, null);
    }

    public LogoView(Context c, AttributeSet attrs) {
        super(c, attrs);
        logo = BitmapFactory.decodeResource(getResources(), R.drawable.ic_vscode_logo);
        if (logo != null) src.set(0, 0, logo.getWidth(), logo.getHeight());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (logo == null) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        float left = (w - size) / 2f;
        float top = (h - size) / 2f;
        dst.set(left, top, left + size, top + size);
        canvas.drawBitmap(logo, src, dst, paint);
    }
}