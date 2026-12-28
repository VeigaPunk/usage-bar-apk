package io.github.veigapunk.usagebar;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One provider at a glance: every limit it reports, and the one closest to its cap. */
final class Summary {
    /** A limit with a reading. */
    static final class Gauge {
        final String label, resetsAt;
        final double pct;

        Gauge(String label, double pct, String resetsAt) {
            this.label = label;
            this.pct = pct;
            this.resetsAt = resetsAt;
        }
    }

    final String id, name, logo;
    /** Every window that has a reading, in the provider's own order. */
    final List<Gauge> gauges = new ArrayList<>();
    /** The reading closest to its cap, as the bar counts it, or null when nothing is metered. */
    final Double top;
    /** OK, WARN or CRITICAL, as in {@link Chip}. */
    final int level;
    /** A dollar figure the provider is known by, such as month-to-date spend, or empty. */
    final String amount;
    /** For TalkBack. */
    final String spoken;
    private final Gauge binding;

    private Summary(String id, JSONObject rec) {
        this.id = id;
        name = Rec.name(id);
        logo = Rec.logo(id);
        Chip chip = Chip.of(id, rec);
        top = chip.hottest();
        level = chip.level();
        spoken = chip.describe(name);
        String money = "";
        for (Chip.Part p : chip.parts) if (p.text != null && !p.text.equals(Fmt.NONE) && money.isEmpty()) money = p.text;
        amount = money;

        JSONObject snap = rec.optJSONObject("snapshot");
        int reports = snap == null ? 0 : snap.optInt("reports", 0);
        for (JSONObject w : Rec.windows(rec)) {
            Double pct = Rec.pct(w);
            if (pct == null) continue;
            // With one account, its "hottest account" only repeats a window already listed.
            if (reports <= 1 && "special".equals(Rec.str(w, "kind")) && "Hottest account".equals(Rec.str(w, "label"))) continue;
            gauges.add(new Gauge(Detail.label(w, reports), pct, Rec.str(w, "resets_at")));
        }
        List<Gauge> known = new ArrayList<>(gauges);
        List<JSONObject> rows = Rec.list(rec, "account_usage");
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.get(i);
            if (Rec.pct(row) == null) continue;
            String label = rows.size() > 1 ? "Account " + row.optInt("slot", i + 1) : Rec.str(row, "label").replaceAll("(?i)\\s+limit$", "");
            known.add(new Gauge(label, Rec.pct(row), Rec.str(row, "resets_at")));
        }
        // The caption describes the reading the headline number shows.
        Gauge best = null;
        for (Gauge g : known) {
            if (top != null && (best == null || Math.abs(g.pct - top) < Math.abs(best.pct - top))) best = g;
        }
        binding = best;
        if (gauges.isEmpty() && best != null) gauges.add(best);
    }

    static Summary of(String id, JSONObject rec) {
        return new Summary(id, rec);
    }

    /** The headline: a percent, else a dollar amount, else a dash. */
    String figure() {
        return top != null ? Fmt.pct(top) : amount.isEmpty() ? Fmt.NONE : amount;
    }

    /** Which limit the headline number is, and when it resets: `5 Hour, resets in 2h 13m`. */
    String caption(long now) {
        if (binding == null) return top == null && amount.isEmpty() ? "No reading" : "";
        String reset = Fmt.resetPhrase(binding.resetsAt, now);
        if (binding.label.isEmpty()) return reset;
        return reset.isEmpty() ? binding.label : binding.label + ", " + reset;
    }

    /** As {@link #caption}, with a clock time in place of a countdown, for places that are not redrawn every minute. */
    String captionAt(java.text.DateFormat clock, long now) {
        if (binding == null) return "";
        Long at = Fmt.millis(binding.resetsAt);
        if (at == null || at <= now) return binding.label;
        String when = at - now < 20 * 3600_000L ? clock.format(new java.util.Date(at))
            : new java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(new java.util.Date(at));
        return (binding.label.isEmpty() ? "Resets " : binding.label + ", resets ") + when;
    }

    /** Readings for the meters, at most `max` of them. */
    Double[] levels(int max) {
        int n = Math.min(max, gauges.size());
        Double[] out = new Double[Math.max(1, n)];
        for (int i = 0; i < n; i++) out[i] = gauges.get(i).pct;
        return out;
    }
}
