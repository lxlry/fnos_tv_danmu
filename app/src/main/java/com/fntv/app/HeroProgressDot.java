package com.fntv.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/** 首页 banner 指示点：未选中半透明白圆；当前拉长为同色胶囊，8 秒内填满。 */
public class HeroProgressDot extends View {
    private static final int TRACK_COLOR = 0x61FFFFFF;
    private static final int SHADOW_COLOR = 0x7A000000;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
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
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(TRACK_COLOR);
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
        float pad = 5f * density;
        float coreH = Math.min(7f * density, getHeight());
        float top = (getHeight() - coreH) / 2f;
        float left;
        float right;
        if (active) {
            left = Math.min(pad, getWidth() / 2f);
            right = Math.max(left, getWidth() - left);
        } else {
            left = (getWidth() - coreH) / 2f;
            right = left + coreH;
        }
        bounds.set(left, top, right, top + coreH);
        float radius = bounds.height() / 2f;

        fillPaint.setColor(TRACK_COLOR);
        fillPaint.setShadowLayer(4f * density, 0f, 1f * density, SHADOW_COLOR);
        canvas.drawRoundRect(bounds, radius, radius, fillPaint);
        fillPaint.clearShadowLayer();

        if (!active || progress <= 0f) return;

        fillPaint.setColor(0xFFFFFFFF);
        clip.reset();
        addRoundRect(clip, bounds, radius);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(bounds.left, bounds.top, bounds.left + bounds.width() * progress, bounds.bottom, fillPaint);
        canvas.restore();
        if (progress >= 1f) {
            canvas.drawRoundRect(bounds, radius, radius, fillPaint);
        }
        fillPaint.setColor(TRACK_COLOR);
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
