package com.fntv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;

/** 首页 banner 指示点：当前项为实心白胶囊，其余为空心白圆。 */
public class HeroProgressDot extends View {
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private boolean active;

    public HeroProgressDot(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(0xFFFFFFFF);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xFFFFFFFF);
        if (Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false);
        setActive(false);
    }

    public void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;
        invalidate();
    }

    public void startFill(long durationMs) {
    }

    public void stopFill(boolean reset) {
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float stroke = Math.max(1f, density * 1.5f);
        float radius = getHeight() / 2f;
        bounds.set(0f, 0f, getWidth(), getHeight());
        if (active) {
            canvas.drawRoundRect(bounds, radius, radius, fillPaint);
            return;
        }
        float inset = stroke / 2f;
        bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        float ringRadius = bounds.height() / 2f;
        strokePaint.setStrokeWidth(stroke);
        canvas.drawRoundRect(bounds, ringRadius, ringRadius, strokePaint);
    }
}
