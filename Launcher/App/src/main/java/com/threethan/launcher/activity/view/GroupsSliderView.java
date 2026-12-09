package com.threethan.launcher.activity.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Скользящая "таблетка" под выбранными вкладками групп (Игры / Приложения и т.д.).
 * <p>
 * Сама ничего не знает про адаптеры: активити отдаёт ей готовые прямоугольники выбранных вкладок
 * (в координатах этой view), а она плавно перетягивает таблетку со старого места на новое.
 * <p>
 * Эффект "жидкости": передний край таблетки бежит чуть быстрее заднего, поэтому при переходе
 * она на мгновение растягивается и потом собирается обратно.
 * Если выбрано несколько вкладок подряд, это одна длинная таблетка.
 * Если выбор поменялся посреди анимации, новая стартует с того места, где таблетка сейчас.
 */
public class GroupsSliderView extends View {
    private static final long DURATION_MS = 380;
    /** Какую долю анимации задний край ждёт перед стартом (чем больше, тем сильнее растяжение) */
    private static final float TRAIL_DELAY = 0.16f;
    private static final float EPS_PX = 0.5f;

    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    /** Один нарисованный сегмент таблетки */
    private static final class Piece {
        final RectF rect;
        final float alpha;
        Piece(RectF rect, float alpha) {
            this.rect = rect;
            this.alpha = alpha;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect contentBounds = new Rect();
    private boolean hasContentBounds = false;
    private int fillColor = 0x88222222;

    /** Куда таблетка должна прийти (или уже пришла) */
    private final List<RectF> targets = new ArrayList<>();
    /** Откуда она стартовала в текущей анимации */
    private List<Piece> from = new ArrayList<>();
    /** Для каждой цели индекс подходящего сегмента из from, либо -1 */
    private int[] matchFrom = new int[0];
    private boolean[] fromUsed = new boolean[0];

    private float progress = 1f;
    private ValueAnimator animator;

    public GroupsSliderView(Context context) {
        super(context);
        init();
    }

    public GroupsSliderView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public GroupsSliderView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        paint.setStyle(Paint.Style.FILL);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Цвет заливки таблетки (вместе с собственной прозрачностью) */
    public void setFillColor(int color) {
        if (fillColor == color) return;
        fillColor = color;
        invalidate();
    }

    /** Область, за пределы которой таблетка не рисуется (нужна, когда список вкладок скроллится) */
    public void setContentBounds(Rect bounds) {
        if (bounds == null) {
            hasContentBounds = false;
        } else {
            contentBounds.set(bounds);
            hasContentBounds = true;
        }
        invalidate();
    }

    /**
     * Задаёт новое положение таблетки.
     * Одинаковые координаты повторно не перезапускают анимацию, поэтому вызывать можно сколько угодно.
     *
     * @param newTargets прямоугольники выбранных вкладок в координатах этой view
     * @param animate    true: плавно доехать, false: сразу встать на место
     */
    public void setTargets(List<RectF> newTargets, boolean animate) {
        if (sameRects(newTargets, targets)) return;

        final List<Piece> start = currentPieces();

        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }

        targets.clear();
        for (RectF r : newTargets) targets.add(new RectF(r));

        if (!animate || start.isEmpty() || getWidth() == 0 || targets.isEmpty()) {
            from = new ArrayList<>();
            progress = 1f;
            invalidate();
            return;
        }

        from = start;
        buildMatching();
        progress = 0f;

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                progress = 1f;
                from = new ArrayList<>();
                invalidate();
            }
        });
        animator.start();
    }

    /** Подбирает каждой новой цели старый сегмент, из которого она "вытечет" */
    private void buildMatching() {
        matchFrom = new int[targets.size()];
        fromUsed = new boolean[from.size()];
        for (int i = 0; i < matchFrom.length; i++) matchFrom[i] = -1;

        // Жадно: сначала самые большие пересечения по горизонтали в той же строке
        while (true) {
            float bestScore = 0f;
            int bestTo = -1, bestFrom = -1;
            for (int i = 0; i < targets.size(); i++) {
                if (matchFrom[i] != -1) continue;
                RectF to = targets.get(i);
                for (int j = 0; j < from.size(); j++) {
                    if (fromUsed[j]) continue;
                    RectF f = from.get(j).rect;
                    if (!sameRow(f, to)) continue;
                    float overlap = Math.min(f.right, to.right) - Math.max(f.left, to.left);
                    if (overlap > bestScore) {
                        bestScore = overlap;
                        bestTo = i;
                        bestFrom = j;
                    }
                }
            }
            if (bestTo == -1) break;
            matchFrom[bestTo] = bestFrom;
            fromUsed[bestFrom] = true;
        }

        // Остальным: ближайший свободный сегмент по центру (например, при переходе Игры -> Приложения
        // пересечения нет, но таблетка всё равно должна ехать, а не гаснуть и появляться)
        for (int i = 0; i < targets.size(); i++) {
            if (matchFrom[i] != -1) continue;
            RectF to = targets.get(i);
            float bestDist = Float.MAX_VALUE;
            int best = -1;
            for (int j = 0; j < from.size(); j++) {
                if (fromUsed[j]) continue;
                RectF f = from.get(j).rect;
                float dx = f.centerX() - to.centerX();
                float dy = f.centerY() - to.centerY();
                float d = dx * dx + dy * dy;
                if (d < bestDist) {
                    bestDist = d;
                    best = j;
                }
            }
            if (best != -1) {
                matchFrom[i] = best;
                fromUsed[best] = true;
            }
        }
    }

    private static boolean sameRow(RectF a, RectF b) {
        float overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
        return overlap > 0.5f * Math.min(a.height(), b.height());
    }

    private static boolean sameRects(List<RectF> a, List<RectF> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            RectF x = a.get(i), y = b.get(i);
            if (Math.abs(x.left - y.left) > EPS_PX || Math.abs(x.top - y.top) > EPS_PX
                    || Math.abs(x.right - y.right) > EPS_PX || Math.abs(x.bottom - y.bottom) > EPS_PX)
                return false;
        }
        return true;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** То, что сейчас реально нарисовано (или должно быть нарисовано, если анимации нет) */
    private List<Piece> currentPieces() {
        if (progress >= 1f || from.isEmpty()) {
            List<Piece> out = new ArrayList<>();
            for (RectF r : targets) out.add(new Piece(new RectF(r), 1f));
            return out;
        }
        return piecesAt(progress);
    }

    private List<Piece> piecesAt(float t) {
        final float tEase = EASE.getInterpolation(t);
        final float tLead = tEase;
        final float tTrail = EASE.getInterpolation(
                Math.max(0f, Math.min(1f, (t - TRAIL_DELAY) / (1f - TRAIL_DELAY))));

        List<Piece> out = new ArrayList<>();

        for (int i = 0; i < targets.size(); i++) {
            RectF to = targets.get(i);
            int m = i < matchFrom.length ? matchFrom[i] : -1;

            if (m >= 0 && m < from.size()) {
                Piece fp = from.get(m);
                RectF f = fp.rect;
                float dir = to.centerX() - f.centerX();
                float tl, tr;
                if (dir > 1f) {            // едем вправо: правый край впереди
                    tl = tTrail;
                    tr = tLead;
                } else if (dir < -1f) {    // едем влево: левый край впереди
                    tl = tLead;
                    tr = tTrail;
                } else {
                    tl = tEase;
                    tr = tEase;
                }
                RectF r = new RectF(
                        lerp(f.left, to.left, tl),
                        lerp(f.top, to.top, tEase),
                        lerp(f.right, to.right, tr),
                        lerp(f.bottom, to.bottom, tEase));
                out.add(new Piece(r, lerp(fp.alpha, 1f, tEase)));
            } else {
                // Новый сегмент без пары: вырастает из своего центра
                float halfW = to.width() / 2f * tEase;
                RectF r = new RectF(to.centerX() - halfW, to.top, to.centerX() + halfW, to.bottom);
                out.add(new Piece(r, tEase));
            }
        }

        // Старые сегменты без пары: просто гаснут на месте
        for (int j = 0; j < from.size(); j++) {
            if (j < fromUsed.length && fromUsed[j]) continue;
            Piece fp = from.get(j);
            out.add(new Piece(new RectF(fp.rect), fp.alpha * (1f - tEase)));
        }
        return out;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (targets.isEmpty()) return;

        final List<Piece> pieces = currentPieces();
        final int save = canvas.save();
        if (hasContentBounds) canvas.clipRect(contentBounds);

        final int baseAlpha = Color.alpha(fillColor);
        paint.setColor(fillColor);
        for (Piece p : pieces) {
            if (p.rect.width() <= 0f || p.alpha <= 0f) continue;
            paint.setAlpha(Math.round(baseAlpha * Math.max(0f, Math.min(1f, p.alpha))));
            float radius = p.rect.height() / 2f;
            canvas.drawRoundRect(p.rect, radius, radius, paint);
        }
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
        progress = 1f;
        from = new ArrayList<>();
    }
}
