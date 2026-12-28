package io.github.veigapunk.usagebar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Either a provider's chip or one full-width meter. */
final class ChipView extends View {
    private final Chip chip;
    private final Double pct;
    private final ChipDrawing drawing;
    private final Paint paint = new Paint();

    private ChipView(Context c, Chip chip, Double pct) {
        super(c);
        this.chip = chip;
        this.pct = pct;
        drawing = chip == null ? null : new ChipDrawing(c, 13);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    static ChipView chip(Context c, Chip chip) {
        return new ChipView(c, chip, null);
    }

    static ChipView meter(Context c, Double pct) {
        return new ChipView(c, null, pct);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (chip != null) drawing.draw(canvas, chip, false, true, getWidth(), getHeight(), true);
        else ChipDrawing.bar(canvas, paint, 0, 0, getWidth(), getHeight(), pct, getResources().getDisplayMetrics().density);
    }
}
