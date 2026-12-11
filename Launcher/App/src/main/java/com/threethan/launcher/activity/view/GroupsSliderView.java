package com.threethan.launcher.activity.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.List;
















public class GroupsSliderView extends View {
    
    public interface MotionListener {
        void onMotionChanged(boolean moving);
    }

    private static final long DURATION_MS = 380;
    



    private static final long MAX_FRAME_STEP_MS = 20;
    
    private static final float TRAIL_DELAY = 0.16f;
    private static final float INSET_DP = 2f;
    private static final float EPS_PX = 0.5f;
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF drawRect = new RectF();
    private final Rect clip = new Rect();
    private boolean hasClip = false;
    private float insetPx;
    private int fillColor = 0x88222222;
    private int strokeColor = 0x22FFFFFF;

    
    private final List<RectF> targets = new ArrayList<>();
    
    private List<RectF> origins = null;
    
    private int[] originOf = new int[0];

    
    private float elapsedMs = 0f;
    private long lastFrameMs = 0L;
    private boolean moving = false;
    private MotionListener motionListener;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!moving) return;
            
            final long now = AnimationUtils.currentAnimationTimeMillis();
            if (lastFrameMs != 0L) elapsedMs += Math.min(now - lastFrameMs, MAX_FRAME_STEP_MS);
            lastFrameMs = now;
            invalidate();
            if (progress() >= 1f) stopMoving();
            else postOnAnimation(this);
        }
    };

    public GroupsSliderView(Context context) { super(context); init(); }
    public GroupsSliderView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public GroupsSliderView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        final float density = getResources().getDisplayMetrics().density;
        insetPx = INSET_DP * density;
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, density));
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Keep this overlay from expanding its wrap_content parent.
        // FrameLayout remeasures match_parent children after measuring the content sibling.
        setMeasuredDimension(
                resolveSize(0, widthMeasureSpec),
                resolveSize(0, heightMeasureSpec));
    }

    public void setMotionListener(MotionListener l) { motionListener = l; }
    public boolean isMoving() { return moving; }

    public void setFillColor(int color) {
        if (fillColor == color) return;
        fillColor = color;
        invalidate();
    }

    public void setStrokeColor(int color) {
        if (strokeColor == color) return;
        strokeColor = color;
        invalidate();
    }

    
    public void setContentBounds(Rect bounds) {
        if (bounds == null) {
            if (!hasClip) return;
            hasClip = false;
        } else {
            if (hasClip && clip.equals(bounds)) return;
            clip.set(bounds);
            hasClip = true;
        }
        invalidate();
    }

    
    public void finishAnimation() {
        if (moving) stopMoving();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (moving) stopMoving();
    }

    




    public boolean setTargets(List<RectF> newTargets, boolean animate) {
        if (sameRects(newTargets, targets)) return false;

        
        final List<RectF> shownNow = currentShape();
        
        final boolean smooth = (animate || moving) && getWidth() > 0 && isShown();

        targets.clear();
        for (RectF r : newTargets) targets.add(new RectF(r));

        if (!smooth || shownNow.isEmpty() || targets.isEmpty()) {
            origins = null;
            if (moving) stopMoving();
            invalidate();
            return true;
        }

        origins = shownNow;
        matchOrigins();
        elapsedMs = 0f;
        lastFrameMs = 0L;
        if (!moving) {
            moving = true;
            if (motionListener != null) motionListener.onMotionChanged(true);
        }
        removeCallbacks(frame);
        postOnAnimation(frame);
        invalidate();
        return true;
    }

    private void stopMoving() {
        moving = false;
        origins = null;
        removeCallbacks(frame);
        invalidate();
        if (motionListener != null) motionListener.onMotionChanged(false);
    }

    private float progress() {
        if (!moving) return 1f;
        return Math.min(1f, elapsedMs / (float) DURATION_MS);
    }

    
    private void matchOrigins() {
        originOf = new int[targets.size()];
        final boolean[] used = new boolean[origins.size()];
        for (int i = 0; i < targets.size(); i++) {
            int best = -1;
            float bestDist = Float.MAX_VALUE;
            final float tc = targets.get(i).centerX();
            for (int j = 0; j < origins.size(); j++) {
                if (used[j]) continue;
                final float d = Math.abs(origins.get(j).centerX() - tc)
                        + Math.abs(origins.get(j).centerY() - targets.get(i).centerY()) * 4f;
                if (d < bestDist) { bestDist = d; best = j; }
            }
            originOf[i] = best;
            if (best >= 0) used[best] = true;
        }
    }

    
    private List<RectF> currentShape() {
        final List<RectF> out = new ArrayList<>();
        if (!moving || origins == null) {
            for (RectF r : targets) out.add(new RectF(r));
            return out;
        }
        final float p = progress();
        for (int i = 0; i < targets.size(); i++) {
            out.add(interpolate(originOf[i] >= 0 ? origins.get(originOf[i]) : null, targets.get(i), p));
        }
        return out;
    }

    private static RectF interpolate(RectF a, RectF b, float p) {
        if (a == null) return new RectF(b);
        final boolean right = b.centerX() >= a.centerX();
        
        final float lead = EASE.getInterpolation(p);
        final float trail = EASE.getInterpolation(Math.max(0f, (p - TRAIL_DELAY) / (1f - TRAIL_DELAY)));
        final float pl = right ? trail : lead;
        final float pr = right ? lead : trail;
        final float pv = EASE.getInterpolation(p);
        return new RectF(
                a.left + (b.left - a.left) * pl,
                a.top + (b.top - a.top) * pv,
                a.right + (b.right - a.right) * pr,
                a.bottom + (b.bottom - a.bottom) * pv);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (targets.isEmpty()) return;
        fillPaint.setColor(fillColor);
        strokePaint.setColor(strokeColor);

        final int save = canvas.save();
        if (hasClip) canvas.clipRect(clip);

        final List<RectF> shape = currentShape();
        
        final float p = progress();
        for (int i = 0; i < shape.size(); i++) {
            final RectF r = shape.get(i);
            drawRect.set(r.left + insetPx, r.top + insetPx, r.right - insetPx, r.bottom - insetPx);
            if (drawRect.width() <= 0 || drawRect.height() <= 0) continue;
            final float radius = drawRect.height() / 2f;
            final boolean fadeIn = moving && originOf.length > i && originOf[i] < 0;
            final int baseA = fillPaint.getAlpha();
            final int baseS = strokePaint.getAlpha();
            if (fadeIn) {
                fillPaint.setAlpha((int) (baseA * p));
                strokePaint.setAlpha((int) (baseS * p));
            }
            canvas.drawRoundRect(drawRect, radius, radius, fillPaint);
            if (strokeColor != 0) canvas.drawRoundRect(drawRect, radius, radius, strokePaint);
            if (fadeIn) {
                fillPaint.setAlpha(baseA);
                strokePaint.setAlpha(baseS);
            }
        }
        canvas.restoreToCount(save);
    }

    private static boolean sameRects(List<RectF> a, List<RectF> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            final RectF x = a.get(i), y = b.get(i);
            if (Math.abs(x.left - y.left) > EPS_PX || Math.abs(x.top - y.top) > EPS_PX
                    || Math.abs(x.right - y.right) > EPS_PX || Math.abs(x.bottom - y.bottom) > EPS_PX)
                return false;
        }
        return true;
    }
}
