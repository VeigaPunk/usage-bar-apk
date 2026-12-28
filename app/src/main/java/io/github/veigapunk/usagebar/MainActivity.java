package io.github.veigapunk.usagebar;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.List;

/** Every provider as a bar row; the selected one opens into what the tooltip shows. */
public final class MainActivity extends Activity {
    private static final long MIN_GAP_MS = 60_000, TICK_MS = 30_000;
    private static long lastSync = -MIN_GAP_MS;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this, TICK_MS);
        }
    };
    private Store store;
    private LinearLayout list;
    private Button refresh;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        LinearLayout root = Ui.column(this);
        Ui.insets(this, root);

        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        TextView title = Ui.text(this, getString(R.string.app_name), 18, Ui.FG, true);
        Ui.heading(title);
        head.addView(title, Ui.grow());
        refresh = Ui.button(this, "Refresh", false, () -> sync(true));
        head.addView(refresh);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.setMarginStart(Ui.dp(this, 8));
        head.addView(Ui.button(this, getString(R.string.sources), false, this::openSources), gap);
        root.addView(head, Ui.fill());

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        list = Ui.column(this);
        list.setPadding(0, 0, 0, Ui.dp(this, 24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        tick.run();
        SyncJob.schedule(this);
        sync(false);
    }

    @Override
    protected void onStop() {
        main.removeCallbacks(tick);
        super.onStop();
    }

    static void forgetLastSync() {
        lastSync = -MIN_GAP_MS;
    }

    private void openSources() {
        startActivity(new Intent(this, SourcesActivity.class));
    }

    private void sync(boolean asked) {
        if (syncing || !store.hasSource()) return;
        if (!asked && SystemClock.elapsedRealtime() - lastSync < MIN_GAP_MS) return;
        syncing = true;
        refresh.setText("Refreshing");
        refresh.setEnabled(false);
        new Thread(() -> {
            Sync.run(getApplicationContext());
            main.post(() -> {
                syncing = false;
                lastSync = SystemClock.elapsedRealtime();
                refresh.setText("Refresh");
                refresh.setEnabled(true);
                if (!isDestroyed()) render();
            });
        }, "sync").start();
    }

    private void render() {
        list.removeAllViews();
        refresh.setVisibility(store.hasSource() ? View.VISIBLE : View.GONE);
        if (!store.hasSource()) {
            empty();
            return;
        }
        String pcError = Rec.str(store.read("pc.json"), "error");
        if (!pcError.isEmpty()) notice(pcNotice(pcError));
        List<Merge.Entry> entries = Sync.entries(store);
        if (entries.isEmpty()) {
            if (pcError.isEmpty()) notice(syncing ? "Reading your providers…" : "No provider has reported yet. Try Refresh.");
            return;
        }
        long now = System.currentTimeMillis();
        String selected = store.selected();
        for (Merge.Entry e : entries) {
            list.addView(Ui.line(this));
            row(e, e.id.equals(selected), now);
        }
        list.addView(Ui.line(this));
        for (String id : new String[] {"anthropic", "google"}) if (Merge.find(entries, id) == null) page(id);
    }

    /** A provider no other app may read: one tap to its own usage page. */
    private void page(String id) {
        LinearLayout row = Ui.row(this);
        int side = Ui.dp(this, 16);
        row.setMinimumHeight(Ui.dp(this, 56));
        row.setPadding(side, 0, side, 0);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.addView(Ui.text(this, Rec.logo(id), 16, Ui.FG, false), new LinearLayout.LayoutParams(Ui.dp(this, 28), -2));
        row.addView(Ui.text(this, Rec.name(id), 15, Ui.FG, false), Ui.grow());
        row.addView(Ui.text(this, "Usage page ↗", 13, Ui.MUTED, false));
        row.setContentDescription(Rec.name(id) + ", opens its usage page");
        row.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Direct.usagePage(id))));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No browser here to open it", Toast.LENGTH_LONG).show();
            }
        });
        list.addView(row, Ui.fill());
        list.addView(Ui.line(this));
    }

    static String pcNotice(String code) {
        switch (code) {
            case "no_auth": return "Your PC no longer accepts this phone. Pair it again in Sources.";
            case "network": case "timeout": return "Can't reach your PC. It may be asleep, on another network, or behind its firewall.";
            default: return "Your PC sent an unexpected answer. Update omarchy-usage-tray there.";
        }
    }

    private void notice(String text) {
        TextView t = Ui.text(this, text, 13, Ui.MUTED, false);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 16));
        list.addView(t, Ui.fill());
    }

    private void empty() {
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 40), Ui.dp(this, 16), 0);
        TextView title = Ui.text(this, "Nothing connected yet", 18, Ui.FG, true);
        box.addView(title, Ui.fill());
        TextView body = Ui.text(this, "Sign in to a provider or add its key. Everything stays on this phone.", 14, Ui.MUTED, false);
        body.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 20));
        box.addView(body, Ui.fill());
        box.addView(Ui.button(this, "Connect a provider", true, this::openSources), Ui.fill());
        list.addView(box, Ui.fill());
    }

    private void row(Merge.Entry e, boolean open, long now) {
        Chip chip = Chip.of(e.id, e.rec);
        int side = Ui.dp(this, 16);
        LinearLayout head = Ui.row(this);
        head.setMinimumHeight(Ui.dp(this, 56));
        head.setPadding(side, 0, side, 0);
        head.setBackgroundResource(android.R.drawable.list_selector_background);
        if (e.stale(now)) head.setAlpha(0.55f);
        TextView logo = Ui.text(this, chip.logo, 16, Ui.FG, open);
        head.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 28), -2));
        TextView name = Ui.text(this, Rec.name(e.id), 15, Ui.FG, open);
        name.setMaxLines(1);
        head.addView(name, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(0, Ui.dp(this, 28), 1);
        bar.setMarginStart(Ui.dp(this, 12));
        head.addView(ChipView.chip(this, chip), bar);
        TextView top = Ui.text(this, chip.hottest() == null ? "" : Fmt.pct(chip.hottest()), 13, Ui.MUTED, false);
        top.setGravity(Gravity.END);
        head.addView(top, new LinearLayout.LayoutParams(Ui.dp(this, 44), -2));
        for (View v : new View[] {logo, name, top}) v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        head.setContentDescription(chip.describe(Rec.name(e.id)) + (open ? ". Expanded" : ". Collapsed"));
        head.setOnClickListener(v -> {
            store.select(open ? "" : e.id);
            render();
            BarWidget.updateAll(this);
        });
        list.addView(head, Ui.fill());
        if (open) detail(e, now);
    }

    private void detail(Merge.Entry e, long now) {
        LinearLayout box = Ui.column(this);
        int side = Ui.dp(this, 16);
        box.setPadding(side, 0, side, Ui.dp(this, 20));
        JSONObject snap = e.rec.optJSONObject("snapshot");
        int reports = snap == null ? 0 : snap.optInt("reports", 0);
        String about = Rec.str(e.rec, "plan");
        if (reports > 1) about += (about.isEmpty() ? "" : " · ") + reports + " accounts";
        if (!about.isEmpty()) box.addView(Ui.text(this, about, 13, Ui.MUTED, false), Ui.fill());
        String alert = Detail.alert(e.rec);
        if (!alert.isEmpty()) {
            TextView t = Ui.text(this, alert, 13, Ui.FG, false);
            t.setPadding(0, Ui.dp(this, 4), 0, 0);
            box.addView(t, Ui.fill());
        }
        for (Detail.Section s : Detail.of(e.id, e.rec, now)) {
            if (!s.title.isEmpty()) {
                TextView t = Ui.text(this, s.title, 13, Ui.FG, true);
                t.setPadding(0, Ui.dp(this, 20), 0, 0);
                Ui.heading(t);
                box.addView(t, Ui.fill());
            }
            for (Detail.Line l : s.lines) line(box, l);
            if (!s.footer.isEmpty()) small(box, s.footer, 8);
        }
        String from = e.fromPc ? "from your PC" : "from this phone";
        small(box, (e.at > 0 ? "Updated " + Fmt.age(Math.max(0, now - e.at) / 1000) + ", " : "Read ") + from, 20);
        list.addView(box, Ui.fill());
    }

    private void line(LinearLayout box, Detail.Line l) {
        LinearLayout group = Ui.column(this);
        group.setPadding(0, Ui.dp(this, 12), 0, 0);
        group.setFocusable(true);
        LinearLayout top = Ui.row(this);
        TextView label = Ui.text(this, l.label, 14, Ui.FG, false);
        top.addView(label, Ui.grow());
        TextView value = Ui.text(this, l.value, 14, Ui.FG, l.meter);
        value.setPadding(Ui.dp(this, 12), 0, 0, 0);
        top.addView(value);
        group.addView(top, Ui.fill());
        if (l.meter) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(this, 6));
            p.topMargin = Ui.dp(this, 6);
            group.addView(ChipView.meter(this, l.pct), p);
        }
        if (!l.note.isEmpty()) small(group, l.note, l.meter ? 5 : 1);
        box.addView(group, Ui.fill());
    }

    private void small(LinearLayout box, String text, int topDp) {
        TextView t = Ui.text(this, text, 12, Ui.MUTED, false);
        t.setPadding(0, Ui.dp(this, topDp), 0, 0);
        box.addView(t, Ui.fill());
    }
}
