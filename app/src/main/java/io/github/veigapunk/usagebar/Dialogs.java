package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.app.Dialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Questions and text entry, in the app's own type and colors. */
final class Dialogs {
    interface Check {
        /** Null when accepted, otherwise what to fix. */
        String accept(String text);
    }

    private Dialogs() {}

    static void confirm(Activity a, String title, String body, String yes, Runnable action) {
        Dialog d = new Dialog(a, R.style.Dialog);
        LinearLayout box = frame(a, title, body);
        box.addView(buttons(a, d, yes, () -> {
            d.dismiss();
            action.run();
        }), Ui.fill(a, 20));
        d.setContentView(box);
        d.show();
    }

    /**
     * Asks for one line of text that may be a secret, and keeps asking until `check` accepts it.
     *
     * @param aside a second way out, such as where to get a key, or null
     */
    static void input(Activity a, String title, String body, String placeholder, String yes, String aside, Runnable onAside,
            Check check) {
        Dialog d = new Dialog(a, R.style.Dialog);
        LinearLayout box = frame(a, title, body);
        EditText field = new EditText(a);
        field.setHint(placeholder);
        field.setHintTextColor(Ui.FAINT);
        field.setTextColor(Ui.FG);
        field.setTypeface(Ui.mono(a, false));
        field.setTextSize(Ui.BODY);
        field.setSingleLine(true);
        field.setBackground(Ui.field(a));
        field.setPadding(Ui.dp(a, 12), Ui.dp(a, 13), Ui.dp(a, 12), Ui.dp(a, 13));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.addView(field, Ui.fill(a, 16));
        TextView problem = Ui.prose(a, "", Ui.SMALL, Ui.HOT);
        problem.setVisibility(View.GONE);
        problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(problem, Ui.fill(a, 8));
        Runnable submit = () -> {
            String wrong = check.accept(field.getText().toString());
            if (wrong == null) {
                d.dismiss();
                return;
            }
            problem.setText(wrong);
            problem.setVisibility(View.VISIBLE);
        };
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submit.run();
            return true;
        });
        if (aside != null) {
            LinearLayout left = Ui.row(a);
            left.addView(Ui.chip(a, aside, () -> {
                d.dismiss();
                onAside.run();
            }));
            box.addView(left, Ui.fill(a, 6));
        }
        box.addView(buttons(a, d, yes, submit), Ui.fill(a, aside == null ? 20 : 8));
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.addView(box, new ScrollView.LayoutParams(-1, -2));
        d.setContentView(scroll);
        if (d.getWindow() != null) {
            // Keys pass through here; keep them out of screenshots and recents.
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        field.requestFocus();
        d.show();
    }

    private static LinearLayout frame(Activity a, String title, String body) {
        LinearLayout box = Ui.column(a);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, pad, pad, Ui.dp(a, 14));
        TextView t = Ui.text(a, title, Ui.HEAD, Ui.FG, true);
        Ui.heading(t);
        box.addView(t, Ui.fill());
        if (!body.isEmpty()) box.addView(Ui.prose(a, body, Ui.BODY, Ui.MUTED), Ui.fill(a, 10));
        return box;
    }

    private static LinearLayout buttons(Activity a, Dialog d, String yes, Runnable action) {
        LinearLayout row = Ui.row(a);
        row.setGravity(Gravity.END);
        row.addView(Ui.button(a, "Cancel", false, d::dismiss));
        row.addView(Ui.button(a, yes, true, action), Ui.wrap(a, 8));
        return row;
    }
}
