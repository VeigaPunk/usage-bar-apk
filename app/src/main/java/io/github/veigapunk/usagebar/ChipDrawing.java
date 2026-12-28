package io.github.veigapunk.usagebar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/** Paints a chip exactly as the bar lays it out: logo, meters, amounts, warning underline. */
final class ChipDrawing {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    ChipDrawing(Context c, float textDp) {
        density = c.getResources().getDisplayMetrics().density;
        paint.setTypeface(Ui.mono(c, false));
        paint.setTextSize(textDp * density);
    }

    /** Draws left-aligned, or ending at `width` when `right` is set. */
    void draw(Canvas canvas, Chip chip, boolean logo, boolean underline, float width, float height, boolean right) {
        float gap = 8 * density, meterH = Math.min(14 * density, height * 0.6f), fixed = 0;
        int meters = 0, items = chip.parts.size() + (logo ? 1 : 0);
        if (logo) fixed += Math.max(paint.measureText(chip.logo), 14 * density);
        for (Chip.Part p : chip.parts) {
            if (p.text == null) meters++;
            else fixed += paint.measureText(p.text);
        }
        float room = width - fixed - gap * (items - 1);
        // Many accounts share the space rather than run off the edge.
        float meterW = meters == 0 ? 0 : Math.max(4 * density, Math.min(48 * density, room / meters));
        float used = fixed + gap * (items - 1) + meterW * meters;
        if (used > width) {
            gap = Math.max(2 * density, gap - (used - width) / Math.max(1, items - 1));
            used = fixed + gap * (items - 1) + meterW * meters;
        }
        float x = right ? Math.max(0, width - used) : 0, start = x;
        float mid = height / 2, baseline = mid - (paint.ascent() + paint.descent()) / 2;
        if (logo) {
            paint.setColor(Ui.FG);
            canvas.drawText(chip.logo, x, baseline, paint);
            x += Math.max(paint.measureText(chip.logo), 14 * density) + gap;
        }
        for (Chip.Part p : chip.parts) {
            if (p.text == null) {
                bar(canvas, paint, x, mid - meterH / 2, meterW, meterH, p.pct, density);
                x += meterW + gap;
            } else {
                paint.setColor(p.text.equals(Fmt.NONE) ? Ui.MUTED : Ui.FG);
                canvas.drawText(p.text, x, baseline, paint);
                x += paint.measureText(p.text) + gap;
            }
        }
        int level = chip.level();
        if (underline && level != Chip.OK) {
            paint.setColor(level == Chip.CRITICAL ? Ui.CRITICAL : Ui.WARN);
            canvas.drawRect(start, height - 2 * density, Math.min(width, x - gap), height, paint);
        }
    }

    static void bar(Canvas canvas, Paint paint, float x, float y, float w, float h, Double pct, float density) {
        paint.setColor(Ui.TRACK);
        canvas.drawRect(x, y, x + w, y + h, paint);
        if (pct == null || pct <= 0) return;
        paint.setColor(Ui.FG);
        // A sliver stays visible, and a full bar means 100%.
        float fill = (float) (w * pct / 100);
        if (pct < 100) fill = Math.max(density, Math.min(w - density, fill));
        canvas.drawRect(x, y, x + fill, y + h, paint);
    }
}
