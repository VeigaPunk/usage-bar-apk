package io.github.veigapunk.usagebar;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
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
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every provider on one screen. On top, a meter bridge: one group of level
 * meters per provider, one bar per limit. Under it, each provider's hottest
 * reading in figures, and when that limit resets. A tap opens the provider.
 */
public final class MainActivity extends Activity {
    private static final long MIN_GAP_MS = 60_000, TICK_MS = 30_000;
    /** Up to this many providers, each row has room for its own labeled meters, and the bridge would only repeat them. */
    private static final int ROOMY = 3;
    private static long lastSync = -MIN_GAP_MS;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this, TICK_MS);
        }
    };
    private final Map<String, Row> rows = new HashMap<>();
    private final Map<String, Meter> levels = new HashMap<>();
    private final List<String> order = new ArrayList<>();
    private Store store;
    private LinearLayout bridge, providers, pages;
    private TextView status, notice;
    private View empty;
    private ImageButton refresh;
    private ObjectAnimator spin;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        LinearLayout root = Ui.column(this);

        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, Ui.SIDE), Ui.dp(this, 10), Ui.dp(this, Ui.SIDE - 4), Ui.dp(this, 10));
        LinearLayout titles = Ui.column(this);
        TextView title = Ui.text(this, getString(R.string.app_name), Ui.TITLE, Ui.FG, true);
        Ui.heading(title);
        titles.addView(title, Ui.fill());
        status = Ui.text(this, "", Ui.SMALL, Ui.MUTED, false);
        status.setMaxLines(1);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        titles.addView(status, Ui.fill(this, 5));
        head.addView(titles, Ui.grow());
        refresh = Ui.icon(this, R.drawable.ic_refresh, "Refresh", () -> sync(true));
        head.addView(refresh);
        head.addView(Ui.chip(this, getString(R.string.sources), this::openSources), Ui.wrap(this, 2));
        root.addView(head, Ui.fill());

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = Ui.column(this);
        notice = Ui.prose(this, "", 13, Ui.FG);
        notice.setBackground(Ui.panel(this));
        notice.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams around = Ui.fill();
        around.setMargins(Ui.dp(this, Ui.SIDE), Ui.dp(this, 4), Ui.dp(this, Ui.SIDE), Ui.dp(this, 12));
        list.addView(notice, around);
        bridge = Ui.row(this);
        bridge.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        list.addView(bridge, Ui.fill());
        providers = Ui.column(this);
        list.addView(providers, Ui.fill());
        pages = Ui.column(this);
        list.addView(pages, Ui.fill());
        empty = empty();
        list.addView(empty, Ui.fill());
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Ui.insets(this, root, scroll, 24);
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

    private void open(String id) {
        store.select(id);
        BarWidget.updateAll(this);
        startActivity(new Intent(this, ProviderActivity.class).putExtra(ProviderActivity.ID, id));
    }

    private void sync(boolean asked) {
        if (syncing || !store.hasSource()) return;
        if (!asked && SystemClock.elapsedRealtime() - lastSync < MIN_GAP_MS) return;
        syncing = true;
        spin(true);
        render();
        new Thread(() -> {
            Sync.run(getApplicationContext());
            main.post(() -> {
                syncing = false;
                lastSync = SystemClock.elapsedRealtime();
                spin(false);
                if (!isDestroyed()) render();
            });
        }, "sync").start();
    }

    /** The refresh arrow turns for as long as a refresh is out. */
    private void spin(boolean on) {
        refresh.setEnabled(!on);
        if (spin != null) spin.cancel();
        spin = null;
        refresh.setRotation(0);
        if (!on || !ValueAnimator.areAnimatorsEnabled()) return;
        spin = ObjectAnimator.ofFloat(refresh, View.ROTATION, 0, 360);
        spin.setDuration(900);
        spin.setInterpolator(new LinearInterpolator());
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.start();
    }

    private void render() {
        boolean connected = store.hasSource();
        refresh.setVisibility(connected ? View.VISIBLE : View.GONE);
        empty.setVisibility(connected ? View.GONE : View.VISIBLE);
        providers.setVisibility(connected ? View.VISIBLE : View.GONE);
        pages.setVisibility(connected ? View.VISIBLE : View.GONE);
        if (!connected) {
            status.setVisibility(View.GONE);
            notice.setVisibility(View.GONE);
            bridge.setVisibility(View.GONE);
            return;
        }
        List<Merge.Entry> entries = Sync.entries(store);
        long now = System.currentTimeMillis();
        String pcError = Rec.str(store.read("pc.json"), "error");
        String word = !pcError.isEmpty() ? pcNotice(pcError)
            : !entries.isEmpty() ? "" : syncing ? "Reading your providers…" : "No provider has reported yet. Try Refresh.";
        notice.setText(word);
        notice.setVisibility(word.isEmpty() ? View.GONE : View.VISIBLE);
        status.setText(status(entries, now));
        status.setVisibility(status.getText().length() == 0 ? View.GONE : View.VISIBLE);

        List<String> ids = new ArrayList<>();
        for (Merge.Entry e : entries) ids.add(e.id);
        boolean roomy = ids.size() <= ROOMY, fresh = !ids.equals(order);
        if (fresh) {
            order.clear();
            order.addAll(ids);
            providers.removeAllViews();
            bridge.removeAllViews();
            levels.clear();
            if (!ids.isEmpty()) providers.addView(Ui.rule(this, Ui.SIDE));
            for (String id : ids) {
                Row row = rows.get(id);
                if (row == null) rows.put(id, row = new Row(id));
                providers.addView(row.view, Ui.fill());
                if (!roomy) bridge.addView(column(id), new LinearLayout.LayoutParams(0, -2, 1));
            }
        }
        bridge.setVisibility(roomy ? View.GONE : View.VISIBLE);
        for (int i = 0; i < entries.size(); i++) {
            Merge.Entry e = entries.get(i);
            Summary s = Summary.of(e.id, e.rec);
            boolean stale = e.stale(now);
            rows.get(e.id).bind(e, s, now, roomy, stale);
            Meter meter = levels.get(e.id);
            if (meter == null) continue;
            meter.show(s.levels(4), true, fresh ? 120 + i * 45L : 0);
            ((View) meter.getParent()).setAlpha(stale ? 0.5f : 1);
        }
        pages.removeAllViews();
        for (String id : new String[] {"anthropic", "google"}) {
            if (Merge.find(entries, id) != null) continue;
            if (ids.isEmpty() && pages.getChildCount() == 0) pages.addView(Ui.rule(this, Ui.SIDE));
            pages.addView(page(id), Ui.fill());
            pages.addView(Ui.rule(this, Ui.SIDE));
        }
    }

    /** A provider no other app may read: one tap to its own usage page. */
    private View page(String id) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(this, 64));
        row.setPadding(Ui.dp(this, Ui.SIDE), Ui.dp(this, 13), Ui.dp(this, Ui.SIDE), Ui.dp(this, 13));
        row.setBackground(Ui.press());
        row.addView(Ui.text(this, Rec.logo(id), Ui.NAME, Ui.MUTED, false), new LinearLayout.LayoutParams(Ui.dp(this, Ui.LOGO), -2));
        LinearLayout words = Ui.column(this);
        words.addView(Ui.text(this, Rec.name(id), Ui.NAME, Ui.FG, true), Ui.fill());
        words.addView(Ui.prose(this, "Opens its own usage page", Ui.SMALL, Ui.MUTED), Ui.fill(this, 6));
        row.addView(words, Ui.grow());
        android.widget.ImageView out = new android.widget.ImageView(this);
        out.setImageResource(R.drawable.ic_open);
        out.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.MUTED));
        row.addView(out, Ui.wrap(this, 12));
        row.setContentDescription(Rec.name(id) + ", opens its usage page");
        row.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Direct.usagePage(id))));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No browser here to open it", Toast.LENGTH_LONG).show();
            }
        });
        return row;
    }

    /** One provider's place on the bridge: its meters, and its logo under them. */
    private View column(String id) {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        box.setBackground(Ui.press());
        // The row below says the same in words.
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Meter meter = Meter.levels(this);
        levels.put(id, meter);
        box.addView(meter, new LinearLayout.LayoutParams(-1, Ui.dp(this, 92)));
        TextView logo = Ui.text(this, Rec.logo(id), 13, Ui.MUTED, false);
        logo.setGravity(Gravity.CENTER);
        box.addView(logo, Ui.fill(this, 10));
        box.setOnClickListener(v -> open(id));
        return box;
    }

    private String status(List<Merge.Entry> entries, long now) {
        if (syncing) return "Refreshing…";
        long newest = 0;
        boolean pc = false, phone = false;
        for (Merge.Entry e : entries) {
            newest = Math.max(newest, e.at);
            if (e.fromPc) pc = true;
            else phone = true;
        }
        if (newest <= 0) return "";
        String from = pc && !phone ? " from your PC" : "";
        return "Updated " + Fmt.age(Math.max(0, now - newest) / 1000) + from;
    }

    static String pcNotice(String code) {
        switch (code) {
            case "no_auth": return "Your PC no longer accepts this phone. Pair it again in Sources.";
            case "network": case "timeout": return "Can't reach your PC. It may be asleep, on another network, or behind its firewall.";
            default: return "Your PC sent an unexpected answer. Update omarchy-usage-tray there.";
        }
    }

    /** The bridge with nothing lit, and the way to connect something to it. */
    private View empty() {
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, Ui.SIDE), Ui.dp(this, 20), Ui.dp(this, Ui.SIDE), 0);
        LinearLayout dark = Ui.row(this);
        for (int i = 0; i < 6; i++) {
            Meter meter = Meter.levels(this);
            meter.show(new Double[i % 3 == 1 ? 3 : 2], false, 0);
            dark.addView(meter, new LinearLayout.LayoutParams(0, Ui.dp(this, 92), 1));
        }
        dark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        box.addView(dark, Ui.fill());
        TextView title = Ui.text(this, "Nothing connected yet", Ui.HEAD, Ui.FG, true);
        Ui.heading(title);
        box.addView(title, Ui.fill(this, 32));
        box.addView(Ui.prose(this, "Sign in to a provider or add its key, and each of its limits shows up here as a meter. "
            + "Everything stays on this phone.", Ui.BODY, Ui.MUTED), Ui.fill(this, 10));
        box.addView(Ui.button(this, "Connect a provider", true, this::openSources), Ui.fill(this, 24));
        return box;
    }

    /** One provider: logo, name, which limit is closest and when it resets, and that reading in figures. */
    private final class Row {
        final LinearLayout view, head, limits;
        final TextView logo, name, caption, alert, figure, amount;
        private boolean filled;

        Row(String id) {
            Activity a = MainActivity.this;
            view = Ui.column(a);
            LinearLayout body = Ui.column(a);
            body.setBackground(Ui.press());
            body.setOnClickListener(v -> open(id));
            head = Ui.row(a);
            head.setGravity(Gravity.TOP);
            head.setMinimumHeight(Ui.dp(a, 64));
            head.setPadding(Ui.dp(a, Ui.SIDE), Ui.dp(a, 13), Ui.dp(a, Ui.SIDE), Ui.dp(a, 13));
            logo = Ui.text(a, "", Ui.NAME, Ui.MUTED, false);
            head.addView(logo, new LinearLayout.LayoutParams(Ui.dp(a, Ui.LOGO), -2));
            LinearLayout words = Ui.column(a);
            name = Ui.text(a, "", Ui.NAME, Ui.FG, true);
            name.setMaxLines(1);
            words.addView(name, Ui.fill());
            caption = Ui.prose(a, "", Ui.SMALL, Ui.MUTED);
            words.addView(caption, Ui.fill(a, 6));
            alert = Ui.prose(a, "", Ui.SMALL, Ui.FG);
            alert.setMaxLines(2);
            alert.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(alert, Ui.fill(a, 4));
            head.addView(words, Ui.grow());
            LinearLayout numbers = Ui.column(a);
            numbers.setGravity(Gravity.END);
            figure = Ui.text(a, "", Ui.FIGURE, Ui.FG, true);
            numbers.addView(figure);
            amount = Ui.text(a, "", Ui.SMALL, Ui.MUTED, false);
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
            under.topMargin = Ui.dp(a, 4);
            numbers.addView(amount, under);
            head.addView(numbers, Ui.wrap(a, 12));
            body.addView(head, Ui.fill());
            limits = Ui.column(a);
            limits.setPadding(Ui.dp(a, Ui.SIDE + Ui.LOGO), 0, Ui.dp(a, Ui.SIDE), Ui.dp(a, 18));
            body.addView(limits, Ui.fill());
            view.addView(body, Ui.fill());
            view.addView(Ui.rule(a, Ui.SIDE));
            body.setFocusable(true);
        }

        void bind(Merge.Entry e, Summary s, long now, boolean roomy, boolean stale) {
            Activity a = MainActivity.this;
            logo.setText(s.logo);
            name.setText(s.name);
            String about = s.caption(now), wrong = Detail.alert(e.rec);
            caption.setText(about);
            caption.setVisibility(about.isEmpty() ? View.GONE : View.VISIBLE);
            alert.setText(wrong);
            alert.setVisibility(wrong.isEmpty() ? View.GONE : View.VISIBLE);
            figure.setText(s.figure());
            figure.setTextSize(s.top != null ? Ui.FIGURE : Ui.HEAD);
            figure.setTextColor(s.top != null ? Ui.heat(s.level) : s.amount.isEmpty() ? Ui.FAINT : Ui.FG);
            amount.setText(s.top != null ? s.amount : "");
            amount.setVisibility(amount.getText().length() == 0 ? View.GONE : View.VISIBLE);
            view.setAlpha(stale ? 0.55f : 1);
            ((View) head.getParent()).setContentDescription(s.spoken + (about.isEmpty() ? "" : ". " + about)
                + (wrong.isEmpty() ? "" : ". " + wrong) + (stale ? ". Out of date" : ""));
            limits.setVisibility(roomy ? View.VISIBLE : View.GONE);
            limits.removeAllViews();
            if (!roomy) {
                filled = false;
                return;
            }
            List<Detail.Section> sections = Detail.of(e.id, e.rec, now);
            if (!sections.isEmpty() && sections.get(0).title.isEmpty()) {
                for (Detail.Line l : sections.get(0).lines) {
                    limits.addView(Ui.line(a, l, !filled), Ui.fill(a, limits.getChildCount() == 0 ? 2 : 14));
                }
            }
            filled = true;
        }
    }
}
