package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/** One provider in full: every limit with its reset, each account, and what was spent. */
public final class ProviderActivity extends Activity {
    static final String ID = "id";
    private static final long TICK_MS = 30_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this, TICK_MS);
        }
    };
    private Store store;
    private String id;
    private LinearLayout list;
    private boolean shown;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        id = getIntent().getStringExtra(ID);
        if (id == null) id = "";
        LinearLayout root = Ui.column(this);

        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, Ui.SIDE), Ui.dp(this, 6));
        head.addView(Ui.icon(this, R.drawable.ic_back, "Back", this::finish));
        TextView title = Ui.text(this, Rec.name(id), Ui.TITLE, Ui.FG, true);
        title.setMaxLines(1);
        Ui.heading(title);
        head.addView(title, Ui.grow());
        ((LinearLayout.LayoutParams) title.getLayoutParams()).setMarginStart(Ui.dp(this, 4));
        TextView logo = Ui.text(this, Rec.logo(id), Ui.TITLE, Ui.FAINT, false);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        head.addView(logo, Ui.wrap(this, 12));
        root.addView(head, Ui.fill());

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        list = Ui.column(this);
        int side = Ui.dp(this, Ui.SIDE);
        list.setPadding(side, Ui.dp(this, 12), side, 0);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Ui.insets(this, root, scroll, 32);
        setContentView(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        tick.run();
    }

    @Override
    protected void onStop() {
        main.removeCallbacks(tick);
        super.onStop();
    }

    private void render() {
        Merge.Entry e = Merge.find(Sync.entries(store), id);
        if (e == null) {
            finish();
            return;
        }
        long now = System.currentTimeMillis();
        Summary s = Summary.of(e.id, e.rec);
        boolean animate = !shown;
        shown = true;
        list.removeAllViews();

        TextView figure = Ui.text(this, s.figure(), s.top != null ? Ui.HERO : 32, s.top != null ? Ui.heat(s.level) : Ui.FG, true);
        figure.setContentDescription(s.spoken);
        list.addView(figure, Ui.fill());
        String about = s.caption(now);
        if (!about.isEmpty()) list.addView(Ui.prose(this, about, Ui.BODY, Ui.MUTED), Ui.fill(this, 8));

        JSONObject snap = e.rec.optJSONObject("snapshot");
        int reports = snap == null ? 0 : snap.optInt("reports", 0);
        String plan = Rec.str(e.rec, "plan");
        if (reports > 1) plan += (plan.isEmpty() ? "" : " · ") + reports + " accounts";
        if (!plan.isEmpty()) list.addView(Ui.prose(this, plan, Ui.SMALL, Ui.FAINT), Ui.fill(this, 6));

        String alert = Detail.alert(e.rec);
        if (!alert.isEmpty()) {
            TextView t = Ui.prose(this, alert, 13, Ui.FG);
            t.setBackground(Ui.panel(this));
            t.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            list.addView(t, Ui.fill(this, 20));
        }
        boolean first = true;
        for (Detail.Section section : Detail.of(e.id, e.rec, now)) {
            if (!section.title.isEmpty()) {
                View rule = Ui.rule(this, 0);
                ((LinearLayout.LayoutParams) rule.getLayoutParams()).topMargin = Ui.dp(this, 28);
                list.addView(rule);
                TextView t = Ui.text(this, section.title, Ui.HEAD, Ui.FG, true);
                Ui.heading(t);
                list.addView(t, Ui.fill(this, 24));
            }
            for (Detail.Line l : section.lines) {
                list.addView(Ui.line(this, l, animate), Ui.fill(this, first && section.title.isEmpty() ? 28 : 18));
                first = false;
            }
            if (!section.footer.isEmpty()) list.addView(Ui.prose(this, section.footer, Ui.SMALL, Ui.FAINT), Ui.fill(this, 14));
        }
        String from = e.fromPc ? "from your PC" : "by this phone";
        String when = e.at > 0 ? "Updated " + Fmt.age(Math.max(0, now - e.at) / 1000) + ", " : "Read ";
        list.addView(Ui.text(this, when + from, Ui.SMALL, Ui.FAINT, false), Ui.fill(this, 36));
        list.setAlpha(e.stale(now) ? 0.6f : 1);
    }
}
