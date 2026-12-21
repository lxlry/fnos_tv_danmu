package com.fntv.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;

/**
 * 首页 banner：双层叠图切页。新图盖在旧图上推入，弹簧过冲时不会露出再下一张。
 * 多于一张时首尾循环。
 */
public class HeroPager extends FrameLayout {

    public interface Listener {
        void onPageSettled(int index);
        void onUserHold(boolean hold);
        void onTap();
    }

    private final java.util.ArrayList<View> pages = new java.util.ArrayList<>();
    private Listener listener;
    private boolean loop;
    private int index;
    private int pendingIndex = -1;
    private ValueAnimator scrollAnim;
    private float downX;
    private float downY;
    private float dragDx;
    private boolean horizontalDrag;
    private boolean dragging;
    private boolean tapCandidate;
    private final int touchSlop;
    /** AniBox 放映厅银幕弹簧：ζ=0.72，首峰过冲约 3.84%，随后收回停稳。 */
    private static final Interpolator STAGE_SPRING = new StageSpringInterpolator();
    private static final long STAGE_SPRING_MS = 960;
    private static final float BLEED = 0.07f;
    private static final float EXIT_SHIFT = 0.20f;

    public HeroPager(Context context) {
        this(context, null);
    }

    public HeroPager(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(true);
        setClipToPadding(true);
        setFocusable(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        touchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setPages(java.util.List<View> next, boolean loop) {
        cancelMotion();
        detachAllPages();
        pages.clear();
        if (next != null) pages.addAll(next);
        this.loop = loop && pages.size() > 1;
        index = 0;
        pendingIndex = -1;
        showIdle(index);
    }

    public void setPages(java.util.List<View> pages) {
        setPages(pages, false);
    }

    public void scrollToPage(int target, boolean smooth) {
        if (pages.isEmpty()) return;
        int count = pages.size();
        int safe = (target % count + count) % count;
        if (safe == index && pendingIndex < 0 && scrollAnim == null && !dragging) {
            showIdle(index);
            return;
        }
        int dir = slideDir(index, safe);
        if (getWidth() <= 0) {
            post(() -> scrollToPage(safe, smooth));
            return;
        }
        if (!smooth) {
            cancelMotion();
            index = safe;
            pendingIndex = -1;
            showIdle(index);
            return;
        }
        animateTo(safe, dir, 0f);
    }

    private int slideDir(int from, int to) {
        if (from == to) return 1;
        if (loop) {
            if (from == pages.size() - 1 && to == 0) return 1;
            if (from == 0 && to == pages.size() - 1) return -1;
        }
        return to > from ? 1 : -1;
    }

    private void animateTo(final int target, final int dir, float startProgress) {
        cancelMotion();
        if (target == index && startProgress <= 0f) {
            showIdle(index);
            return;
        }
        pendingIndex = target;
        preparePair(index, target, dir);
        final View outgoing = pages.get(index);
        final View incoming = pages.get(target);
        final float travel = Math.max(getWidth(), 1);
        final float from = Math.max(0f, Math.min(1f, startProgress));
        long duration = Math.max(420, Math.round(STAGE_SPRING_MS * (1f - from)));
        scrollAnim = ValueAnimator.ofFloat(from, 1f);
        scrollAnim.setDuration(duration);
        scrollAnim.setInterpolator(STAGE_SPRING);
        scrollAnim.addUpdateListener(animation -> {
            float t = (Float) animation.getAnimatedValue();
            applyTransition(outgoing, incoming, dir, travel, t);
        });
        scrollAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                scrollAnim = null;
                if (cancelled) return;
                index = target;
                pendingIndex = -1;
                showIdle(index);
            }
        });
        scrollAnim.start();
    }

    private void applyTransition(View outgoing, View incoming, int dir, float travel, float t) {
        if (incoming != null) {
            incoming.setTranslationX(dir * travel * (1f - t));
        }
        if (outgoing != null && outgoing != incoming) {
            float exitT = Math.max(0f, Math.min(1f, t));
            outgoing.setTranslationX(-dir * travel * EXIT_SHIFT * exitT);
        }
    }

    private void preparePair(int from, int to, int dir) {
        detachAllPages();
        View outgoing = pages.get(from);
        View incoming = pages.get(to);
        attach(outgoing);
        if (incoming != outgoing) attach(incoming);
        outgoing.setTranslationX(0f);
        if (incoming != outgoing) {
            incoming.setTranslationX(dir * Math.max(getWidth(), 1));
            incoming.bringToFront();
        }
    }

    private void showIdle(int pageIndex) {
        detachAllPages();
        if (pages.isEmpty()) return;
        int safe = Math.max(0, Math.min(pages.size() - 1, pageIndex));
        View page = pages.get(safe);
        attach(page);
        page.setTranslationX(0f);
    }

    private void attach(View page) {
        if (page == null) return;
        if (page.getParent() instanceof ViewGroup) {
            ((ViewGroup) page.getParent()).removeView(page);
        }
        addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void detachAllPages() {
        for (int i = 0; i < pages.size(); i++) {
            View page = pages.get(i);
            page.setTranslationX(0f);
            if (page.getParent() == this) removeView(page);
        }
        removeAllViews();
    }

    private void cancelMotion() {
        if (scrollAnim != null) {
            scrollAnim.cancel();
            scrollAnim = null;
        }
        if (pendingIndex >= 0) {
            index = pendingIndex;
            pendingIndex = -1;
        }
        dragging = false;
        dragDx = 0f;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int bleedX = Math.round(getMeasuredWidth() * BLEED);
        int childW = MeasureSpec.makeMeasureSpec(getMeasuredWidth() + bleedX * 2, MeasureSpec.EXACTLY);
        int childH = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(childW, childH);
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        int bleedX = Math.round(width * BLEED);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.layout(-bleedX, 0, width + bleedX, height);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelMotion();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && w != oldw && scrollAnim == null && !dragging) {
            showIdle(index);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                horizontalDrag = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(ev.getX() - downX);
                float dy = Math.abs(ev.getY() - downY);
                if (dy > touchSlop && dy > dx) return false;
                if (dx > touchSlop && dx >= dy) {
                    horizontalDrag = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                horizontalDrag = false;
                break;
            default:
                break;
        }
        return horizontalDrag;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelMotion();
                showIdle(index);
                tapCandidate = true;
                dragging = false;
                dragDx = 0f;
                downX = ev.getX();
                downY = ev.getY();
                if (listener != null) listener.onUserHold(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) tapCandidate = false;
                if (pages.size() < 2) return true;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) >= Math.abs(dy)) {
                    dragging = true;
                }
                if (dragging) {
                    dragDx = dx;
                    followDrag(dx);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean tap = ev.getActionMasked() == MotionEvent.ACTION_UP && tapCandidate;
                boolean wasDragging = dragging;
                float released = dragDx;
                dragging = false;
                dragDx = 0f;
                if (wasDragging) settleDrag(released);
                if (listener != null) listener.onUserHold(false);
                if (tap && listener != null) listener.onTap();
                return true;
            default:
                return true;
        }
    }

    private void followDrag(float dx) {
        int dir = dx < 0 ? 1 : -1;
        int target = neighbor(index, dir);
        if (target == index) {
            showIdle(index);
            return;
        }
        preparePair(index, target, dir);
        float travel = Math.max(getWidth(), 1);
        float progress = Math.max(0f, Math.min(1f, Math.abs(dx) / travel));
        applyTransition(pages.get(index), pages.get(target), dir, travel, progress);
    }

    private void settleDrag(float dx) {
        int dir = dx < 0 ? 1 : -1;
        int target = neighbor(index, dir);
        float travel = Math.max(getWidth(), 1);
        float progress = Math.max(0f, Math.min(1f, Math.abs(dx) / travel));
        boolean fling = Math.abs(dx) > travel * 0.18f;
        if (target != index && fling) {
            int settled = target;
            animateTo(settled, dir, progress);
            if (listener != null) listener.onPageSettled(settled);
        } else {
            animateBack(dir, progress);
        }
    }

    private void animateBack(final int dir, float startProgress) {
        if (startProgress <= 0f || pages.size() < 2) {
            showIdle(index);
            return;
        }
        final int from = index;
        final int target = neighbor(index, dir);
        if (target == from) {
            showIdle(index);
            return;
        }
        pendingIndex = from;
        preparePair(from, target, dir);
        final View outgoing = pages.get(from);
        final View incoming = pages.get(target);
        final float travel = Math.max(getWidth(), 1);
        scrollAnim = ValueAnimator.ofFloat(startProgress, 0f);
        scrollAnim.setDuration(Math.max(280, Math.round(STAGE_SPRING_MS * startProgress)));
        scrollAnim.setInterpolator(STAGE_SPRING);
        scrollAnim.addUpdateListener(animation -> {
            float t = (Float) animation.getAnimatedValue();
            applyTransition(outgoing, incoming, dir, travel, t);
        });
        scrollAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                scrollAnim = null;
                if (cancelled) return;
                pendingIndex = -1;
                showIdle(index);
            }
        });
        scrollAnim.start();
    }

    private int neighbor(int from, int dir) {
        if (pages.size() < 2) return from;
        int next = from + dir;
        if (loop) return (next % pages.size() + pages.size()) % pages.size();
        if (next < 0 || next >= pages.size()) return from;
        return next;
    }

    /** 对齐 AniBox 放映厅 --sphot-spring-stage 的 33 点 linear() 采样。 */
    private static final class StageSpringInterpolator implements Interpolator {
        private static final float[] SAMPLES = {
                0f, 0.0585f, 0.1938f, 0.3591f, 0.5243f, 0.6717f, 0.7928f, 0.8857f, 0.9521f, 0.9959f,
                1.0219f, 1.0347f, 1.0384f, 1.0364f, 1.0314f, 1.0251f, 1.0187f, 1.013f, 1.0083f, 1.0046f,
                1.002f, 1.0003f, 0.9992f, 0.9987f, 0.9985f, 0.9986f, 0.9988f, 0.999f, 0.9993f, 0.9995f,
                0.9997f, 0.9998f, 1f
        };

        @Override
        public float getInterpolation(float input) {
            if (input <= 0f) return 0f;
            if (input >= 1f) return 1f;
            float pos = input * (SAMPLES.length - 1);
            int i = (int) pos;
            float f = pos - i;
            return SAMPLES[i] + (SAMPLES[i + 1] - SAMPLES[i]) * f;
        }
    }
}
