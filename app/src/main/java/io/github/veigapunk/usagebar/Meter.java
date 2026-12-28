package io.github.veigapunk.usagebar;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Arrays;

/**
 * Level meters built from lit segments, like a mixing desk's: one bar lying
 * down, or several standing side by side. The last fifth of every bar is
 * tinted, so where amber (80%) and red (95%) begin shows before a reading gets there.
 */
final class Meter extends View {
    private final Paint paint = new Paint();
    private final boolean upright;
    private Double[] target = {};
    private float[] from = {}, shown = {};
    private ValueAnimator run;

    private Meter(Context c, boolean upright) {
        super(c);
        this.upright = upright;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** One horizontal bar, as wide as the view. */
    static Meter bar(Context c) {
        return new Meter(c, false);
    }

    /** Vertical bars, one per reading, centered in the view. */
    static Meter levels(Context c) {
        return new Meter(c, true);
    }

    /**
     * Shows these readings; a null one is a bar with nothing lit. When
     * `animate` is set, fills rise from where they were, or from empty the first time.
     */
    void show(Double[] next, boolean animate, long delayMs) {
        if (Arrays.equals(next, target)) return;
        float[] start = shown.length == next.length ? shown.clone() : new float[next.length];
        if (run != null) run.cancel();
        target = next.clone();
        from = start;
        shown = start.clone();
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            for (int i = 0; i < shown.length; i++) shown[i] = at(i);
            invalidate();
            return;
        }
        run = ValueAnimator.ofFloat(0, 1);
        run.setDuration(520);
        run.setStartDelay(delayMs);
        run.setInterpolator(new DecelerateInterpolator(1.8f));
        run.addUpdateListener(a -> {
            float t = a.getAnimatedFraction();
            for (int i = 0; i < shown.length; i++) shown[i] = from[i] + (at(i) - from[i]) * t;
            invalidate();
        });
        run.start();
        invalidate();
    }

    private float at(int i) {
        return target[i] == null ? 0 : (float) (double) target[i];
    }

    @Override
    protected void onDetachedFromWindow() {
        if (run != null) run.end();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        int n = target.length;
        if (n == 0) return;
        if (!upright) {
            draw(canvas, paint, 0, 0, getWidth(), getHeight(), target[0] == null ? null : Double.valueOf(shown[0]), false, d);
            return;
        }
        float gap = 3 * d, wide = Math.min(12 * d, (getWidth() - gap * (n - 1)) / n);
        float x = (getWidth() - wide * n - gap * (n - 1)) / 2;
        for (int i = 0; i < n; i++) {
            draw(canvas, paint, x, 0, wide, getHeight(), target[i] == null ? null : Double.valueOf(shown[i]), true, d);
            x += wide + gap;
        }
    }

    /**
     * Draws one bar in the given box. A reading above zero always lights a
     * sliver, and only 100% lights the whole bar. Null means no reading.
     */
    static void draw(Canvas canvas, Paint paint, float x, float y, float w, float h, Double pct, boolean upright, float d) {
        float length = upright ? h : w;
        // Segments of about 4dp with a hairline between them, sized to end flush with the bar.
        int count = Math.max(4, Math.round(length / (4.5f * d)));
        float gap = Math.max(1, Math.round(d)), pitch = (length + gap) / count;
        float lit = 0;
        if (pct != null && pct > 0) {
            lit = (float) (length * Math.min(100, pct) / 100);
            if (pct < 100) lit = Math.max(d, Math.min(length - d, lit));
        }
        float[] zones = {0, 0.8f * length, 0.95f * length, length};
        int[] on = {Ui.COOL, Ui.WARM, Ui.HOT}, off = {Ui.TRACK, Ui.WARM_DIM, Ui.HOT_DIM};
        for (int i = 0; i < count; i++) {
            float a = i * pitch, b = Math.min(length, a + pitch - gap);
            for (int z = 0; z < 3; z++) {
                float za = Math.max(a, zones[z]), zb = Math.min(b, zones[z + 1]);
                if (zb <= za) continue;
                float edge = Math.max(za, Math.min(zb, lit));
                if (edge > za) piece(canvas, paint, x, y, w, h, za, edge, upright, on[z]);
                if (zb > edge) piece(canvas, paint, x, y, w, h, edge, zb, upright, pct == null ? Ui.TRACK : off[z]);
            }
        }
    }

    /** Fills the stretch from `a` to `b` along the bar, measured from its empty end. */
    private static void piece(Canvas canvas, Paint paint, float x, float y, float w, float h, float a, float b,
            boolean upright, int color) {
        paint.setColor(color);
        // Whole pixels, so every gap between segments is the same width.
        if (upright) canvas.drawRect(Math.round(x), Math.round(y + h - b), Math.round(x + w), Math.round(y + h - a), paint);
        else canvas.drawRect(Math.round(x + a), Math.round(y), Math.round(x + b), Math.round(y + h), paint);
    }
}
