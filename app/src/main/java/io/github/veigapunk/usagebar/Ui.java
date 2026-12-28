package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The bar's look: JetBrains Mono, near-black, white-on-gray meters. */
final class Ui {
    static final int BG = 0xFF111214, FG = 0xFFF2F2F2, MUTED = 0xFFA3A6AD, TRACK = 0xFF3A3A3A, CRITICAL = 0xFFA55555;
    static final int WARN = 0x99F2F2F2, LINE = 0xFF26282C;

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
        return t;
    }

    static void heading(View v) {
        if (android.os.Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
    }

    static Button button(Context c, String s, boolean filled, Runnable action) {
        Button b = new Button(c, null, 0);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setGravity(android.view.Gravity.CENTER);
        b.setTypeface(mono(c, filled));
        b.setTextColor(filled ? BG : FG);
        b.setMinHeight(dp(c, 48));
        b.setMinWidth(dp(c, 48));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(c, 4));
        shape.setColor(filled ? FG : BG);
        if (!filled) shape.setStroke(dp(c, 1), TRACK);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080), shape, null));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    static View line(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    /** Keeps the content clear of the system bars, cutouts and the keyboard. */
    static void insets(Activity a, View root) {
        a.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets s = i.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(s.left, s.top, s.right, s.bottom);
            } else {
                v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            }
            return i;
        });
    }
}
