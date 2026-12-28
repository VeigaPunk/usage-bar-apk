package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The app's look. Colors are Tokyo Night, the theme Omarchy starts with; type is JetBrains Mono.
 * Color means heat: a meter is blue while there is room, amber from 80% and red from 95%.
 */
final class Ui {
    static final int BG = 0xFF1A1B26, RAISED = 0xFF24283B, FG = 0xFFC0CAF5, MUTED = 0xFF9AA5CE, FAINT = 0xFF737AA2;
    static final int TRACK = 0xFF2F334D, LINE = 0xFF292E42, EDGE = 0xFF414868;
    static final int COOL = 0xFF7AA2F7, WARM = 0xFFE0AF68, HOT = 0xFFF7768E, WARM_DIM = 0xFF4C4037, HOT_DIM = 0xFF513240;
    /** One type scale for every screen. */
    static final float TINY = 11, SMALL = 12, BODY = 14, NAME = 15, HEAD = 16, TITLE = 20, FIGURE = 22, HERO = 44;
    /** The screen's side margin, and the logo column that names and details line up behind. */
    static final int SIDE = 16, LOGO = 26;
    private static final int PRESSED = 0x33C0CAF5;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Typeface mono(Context c, boolean bold) {
        return c.getResources().getFont(bold ? R.font.mono_bold : R.font.mono);
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(mono(c, bold));
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Running text: a little air between lines. */
    static TextView prose(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color, false);
        t.setLineSpacing(dp(c, 3), 1);
        return t;
    }

    /** The color of a reading at this warning level. */
    static int heat(int level) {
        return level == Chip.CRITICAL ? HOT : level == Chip.WARN ? WARM : FG;
    }

    static void heading(View v) {
        if (android.os.Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
    }

    private static GradientDrawable box(Context c, int fill, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(c, 4));
        shape.setColor(fill);
        if (stroke != 0) shape.setStroke(dp(c, 1), stroke);
        return shape;
    }

    static Drawable panel(Context c) {
        return box(c, RAISED, 0);
    }

    static Drawable field(Context c) {
        return box(c, BG, EDGE);
    }

    private static Button label(Context c, String s, float sp, boolean bold, int color, Runnable action) {
        Button b = new Button(c, null, 0);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(sp);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(mono(c, bold));
        b.setTextColor(color);
        b.setIncludeFontPadding(false);
        b.setMinHeight(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        b.setMinWidth(dp(c, 48));
        b.setMinimumWidth(dp(c, 48));
        b.setStateListAnimator(null);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** The one thing to do on a screen when filled, a plain choice when outlined. */
    static Button button(Context c, String s, boolean filled, Runnable action) {
        Button b = label(c, s, BODY, filled, filled ? BG : FG, action);
        b.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        Drawable shape = box(c, filled ? FG : 0, filled ? 0 : EDGE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(filled ? 0x331A1B26 : PRESSED), shape, box(c, FG, 0)));
        b.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        return b;
    }

    /** A quieter outlined button for use inside a row. It looks 36dp tall and still takes a 48dp touch. */
    static Button chip(Context c, String s, Runnable action) {
        Button b = label(c, s, 13, false, FG, action);
        int inset = dp(c, 6);
        Drawable shape = new InsetDrawable(box(c, 0, EDGE), 0, inset, 0, inset);
        Drawable mask = new InsetDrawable(box(c, FG, 0), 0, inset, 0, inset);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(PRESSED), shape, mask));
        // After the background, whose insets would otherwise become the padding.
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        return b;
    }

    static ImageButton icon(Context c, int drawable, String name, Runnable action) {
        ImageButton b = new ImageButton(c, null, 0);
        b.setImageResource(drawable);
        b.setImageTintList(ColorStateList.valueOf(FG));
        b.setScaleType(ImageButton.ScaleType.CENTER);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(PRESSED), null, null));
        b.setContentDescription(name);
        b.setTooltipText(name);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Press feedback over whatever lies behind a tappable row. */
    static Drawable press() {
        return new RippleDrawable(ColorStateList.valueOf(PRESSED), null, new ColorDrawable(FG));
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** Full width, with space above. */
    static LinearLayout.LayoutParams fill(Context c, float topDp) {
        LinearLayout.LayoutParams p = fill();
        p.topMargin = dp(c, topDp);
        return p;
    }

    static LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    static LinearLayout.LayoutParams wrap(Context c, float startDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginStart(dp(c, startDp));
        return p;
    }

    /** A hairline, held off both edges by `insetDp`. */
    static View rule(Context c, float insetDp) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1));
        p.setMarginStart(dp(c, insetDp));
        p.setMarginEnd(dp(c, insetDp));
        v.setLayoutParams(p);
        return v;
    }

    /** One limit or amount: its name and value, a meter when it has one, and a note such as its reset. */
    static View line(Context c, Detail.Line l, boolean animate) {
        LinearLayout group = column(c);
        group.setFocusable(true);
        LinearLayout first = row(c);
        first.setGravity(Gravity.BOTTOM);
        TextView label = text(c, l.label, BODY, FG, false);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        first.addView(label, grow());
        int level = l.pct == null || l.pct < 80 ? Chip.OK : l.pct < 95 ? Chip.WARN : Chip.CRITICAL;
        first.addView(text(c, l.value, BODY, l.meter ? heat(level) : FG, l.meter), wrap(c, 12));
        group.addView(first, fill());
        if (l.meter) {
            Meter meter = Meter.bar(c);
            meter.show(new Double[] {l.pct}, animate, 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(c, 8));
            p.topMargin = dp(c, 8);
            group.addView(meter, p);
        }
        if (!l.note.isEmpty()) group.addView(prose(c, l.note, SMALL, MUTED), fill(c, l.meter ? 7 : 4));
        return group;
    }

    /**
     * Draws edge to edge: the header clears the status bar and cutouts, and the
     * scrolling content runs under the navigation bar, ending `restDp` above it.
     */
    static void insets(Activity a, View root, View scroller, float restDp) {
        a.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        int rest = dp(a, restDp);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            int left, top, right, bottom;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets s = i.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                left = s.left;
                top = s.top;
                right = s.right;
                bottom = s.bottom;
            } else {
                left = i.getSystemWindowInsetLeft();
                top = i.getSystemWindowInsetTop();
                right = i.getSystemWindowInsetRight();
                bottom = i.getSystemWindowInsetBottom();
            }
            v.setPadding(left, top, right, 0);
            scroller.setPadding(scroller.getPaddingLeft(), scroller.getPaddingTop(), scroller.getPaddingRight(), bottom + rest);
            return i;
        });
    }
}
