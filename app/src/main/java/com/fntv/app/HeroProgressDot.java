package com.fntv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/** 首页 banner 指示点：当前胶囊空心起步，8 秒内填满；未选中为半透明实心白圆。 */
public class HeroProgressDot extends View {
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final RectF inner = new RectF();
    private final Path clip = new Path();
    private boolean active;
    private float progress;
    private long fillStart;
    private long fillDuration;
    private final Runnable fillTick = new Runnable() {
        @Override
        public void run() {
            if (fillDuration <= 0) return;
            long elapsed = SystemClock.elapsedRealtime() - fillStart;
            progress = Math.min(1f, elapsed / (float) fillDuration);
            invalidate();
            if (progress < 1f) postOnAnimation(this);
        }
    };

    public HeroProgressDot(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(0xFFFFFFFF);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xFFFFFFFF);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        if (Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false);
        setActive(false);
    }

    public void setActive(boolean active) {
        if (this.active == active) {
            if (!active) stopFill(true);
            return;
        }
        this.active = active;
        if (!active) stopFill(true);
        invalidate();
    }

    public void startFill(long durationMs) {
        stopFill(true);
        if (!active || durationMs <= 0) return;
        fillDuration = durationMs;
        fillStart = SystemClock.elapsedRealtime();
        progress = 0f;
        invalidate();
        postOnAnimation(fillTick);
    }

    public void stopFill(boolean reset) {
        removeCallbacks(fillTick);
        fillDuration = 0;
        if (reset) progress = 0f;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopFill(true);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        if (!active) {
            fillPaint.setColor(0x61FFFFFF);
            fillPaint.setShadowLayer(4f * density, 0f, 1f * density, 0x7A000000);
            float radius = Math.min(3.5f * density, Math.min(getWidth(), getHeight()) / 2f);
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, radius, fillPaint);
            fillPaint.clearShadowLayer();
            fillPaint.setColor(0xFFFFFFFF);
            return;
        }
        float stroke = Math.max(1f, density * 1.5f);
        strokePaint.setStrokeWidth(stroke);
        float inset = stroke / 2f;
        bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        float radius = bounds.height() / 2f;
        canvas.drawRoundRect(bounds, radius, radius, strokePaint);
        if (progress <= 0f) return;

        float innerInset = stroke;
        inner.set(innerInset, innerInset, getWidth() - innerInset, getHeight() - innerInset);
        if (inner.width() <= 0f || inner.height() <= 0f) return;
        float innerRadius = inner.height() / 2f;
        clip.reset();
        addRoundRect(clip, inner, innerRadius);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(inner.left, inner.top, inner.left + inner.width() * progress, inner.bottom, fillPaint);
        canvas.restore();
        if (progress >= 1f) {
            bounds.set(0f, 0f, getWidth(), getHeight());
            canvas.drawRoundRect(bounds, getHeight() / 2f, getHeight() / 2f, fillPaint);
        }
    }

    private static void addRoundRect(Path path, RectF rect, float radius) {
        if (Build.VERSION.SDK_INT >= 21) {
            path.addRoundRect(rect, radius, radius, Path.Direction.CW);
            return;
        }
        float r = Math.min(radius, Math.min(rect.width(), rect.height()) / 2f);
        path.moveTo(rect.left + r, rect.top);
        path.lineTo(rect.right - r, rect.top);
        path.arcTo(new RectF(rect.right - 2f * r, rect.top, rect.right, rect.top + 2f * r), -90f, 90f);
        path.lineTo(rect.right, rect.bottom - r);
        path.arcTo(new RectF(rect.right - 2f * r, rect.bottom - 2f * r, rect.right, rect.bottom), 0f, 90f);
        path.lineTo(rect.left + r, rect.bottom);
        path.arcTo(new RectF(rect.left, rect.bottom - 2f * r, rect.left + 2f * r, rect.bottom), 90f, 90f);
        path.lineTo(rect.left, rect.top + r);
        path.arcTo(new RectF(rect.left, rect.top, rect.left + 2f * r, rect.top + 2f * r), 180f, 90f);
        path.close();
    }
}
