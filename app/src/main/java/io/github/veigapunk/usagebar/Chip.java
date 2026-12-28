package io.github.veigapunk.usagebar;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** What the bar shows for one provider: a logo, then meters and dollar amounts. */
final class Chip {
    static final int OK = 0, WARN = 1, CRITICAL = 2;

    /** A meter when `text` is null (empty when `pct` is null), a word otherwise. */
    static final class Part {
        final Double pct;
        final String text;

        Part(Double pct, String text) {
            this.pct = pct;
            this.text = text;
        }
    }

    final String logo;
    final List<Part> parts = new ArrayList<>();
    private final List<Double> read = new ArrayList<>();

    private Chip(String logo) {
        this.logo = logo;
    }

    private void meter(Double pct) {
        parts.add(pct == null ? new Part(null, Fmt.NONE) : new Part(pct, null));
        read.add(pct);
    }

    private void quiet(Double pct) {
        parts.add(pct == null ? new Part(null, Fmt.NONE) : new Part(pct, null));
    }

    private void text(String s) {
        parts.add(new Part(null, s));
    }

    /** The reading closest to its cap, or null when nothing is metered. */
    Double hottest() {
        Double top = null;
        for (Double p : read) if (p != null && (top == null || p > top)) top = p;
        return top;
    }

    int level() {
        Double top = hottest();
        return top == null || top < 80 ? OK : top < 95 ? WARN : CRITICAL;
    }

    /** Spoken form, for TalkBack and the widget. */
    String describe(String name) {
        StringBuilder out = new StringBuilder(name);
        for (Part p : parts) {
            out.append(", ").append(p.text == null ? Fmt.pct(p.pct) : p.text.equals(Fmt.NONE) ? "no reading" : p.text);
        }
        return out.toString();
    }

    static Chip of(String id, JSONObject rec) {
        Chip c = new Chip(Rec.logo(id));
        List<JSONObject> rows = Rec.list(rec, "account_usage");
        switch (id) {
            case "anthropic": {
                for (JSONObject row : rows) c.meter(Rec.pct(row));
                JSONObject snap = rec.optJSONObject("snapshot");
                int unmetered = snap == null ? 0 : snap.optInt("accounts_without_usage", 0);
                for (int i = 0; i < Math.min(unmetered, 16); i++) c.meter(null);
                break;
            }
            case "mistral": {
                JSONObject month = Rec.window(rec, "monthly"), vibe = Rec.window(rec, "vibe-monthly");
                Double spent = extra(month, "spent_usd");
                if (Rec.pct(month) != null || vibe != null) c.meter(Rec.pct(month));
                if (vibe != null) c.quiet(Rec.pct(vibe));
                if (spent != null) c.text(Fmt.usd(spent));
                break;
            }
            case "amr":
                for (JSONObject row : rows) {
                    Double usd = Rec.num(row, "remaining_usd");
                    if (Rec.pct(row) == null && usd != null) c.text(Fmt.usdShort(usd));
                    else c.meter(Rec.pct(row));
                }
                break;
            case "vercel": {
                for (String kind : new String[] {"credits", "budget", "token-pass-5h"}) {
                    JSONObject w = Rec.window(rec, kind);
                    if (w != null) c.meter(Rec.pct(w));
                }
                c.read.add(Rec.pct(Rec.window(rec, "token-pass")));
                Double spent = extra(Rec.window(rec, "spend"), "spent_usd");
                Double balance = extra(Rec.window(rec, "gateway-credit"), "remaining_usd");
                if (spent != null) c.text(Fmt.usd(spent));
                else if (balance != null) c.text(Fmt.usdShort(balance));
                break;
            }
            default: {
                JSONObject week = Rec.window(rec, "weekly");
                c.meter(Rec.pct(week != null ? week : Rec.window(rec, "monthly")));
                JSONObject side = Rec.window(rec, "special");
                if (side == null) side = Rec.window(rec, "credits");
                if (side == null) side = Rec.window(rec, "session");
                Double usd = extra(side, "remaining_usd");
                if (Rec.pct(side) == null && usd != null) c.text(Fmt.usdShort(usd));
                else c.meter(Rec.pct(side));
            }
        }
        if (c.parts.isEmpty()) c.meter(null);
        return c;
    }

    static Double extra(JSONObject window, String key) {
        return window == null ? null : Rec.num(window.optJSONObject("extra"), key);
    }
}
