package io.github.veigapunk.usagebar;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The bar's tooltip as lines of text and meters, independent of any view. */
final class Detail {
    static final class Line {
        final String label, value, note;
        final Double pct;
        final boolean meter;

        Line(String label, String value, String note, Double pct, boolean meter) {
            this.label = label;
            this.value = value;
            this.note = note;
            this.pct = pct;
            this.meter = meter;
        }
    }

    static final class Section {
        final String title;
        final List<Line> lines = new ArrayList<>();
        String footer = "";

        Section(String title) {
            this.title = title;
        }
    }

    private Detail() {}

    /** What is wrong, in words; empty when nothing is. */
    static String alert(JSONObject rec) {
        String reason;
        if ("budget_exhausted".equals(Rec.str(rec, "reason")) && "mistral".equals(Rec.str(rec, "id"))) {
            Double vibe = Rec.pct(Rec.window(rec, "vibe-monthly"));
            reason = vibe != null && vibe < 100
                ? "API budget is spent. Vibe still works, with " + Fmt.pct(vibe) + " of its allowance used."
                : "Budget is spent. Mistral is refusing requests.";
        } else {
            reason = Fmt.reason(Rec.str(rec, "reason"));
        }
        String last = Fmt.reason(Rec.str(rec, "last_error"));
        if (last.isEmpty()) return reason;
        if (reason.isEmpty()) return "Last refresh failed: " + last;
        return (reason.endsWith(".") ? reason + " " : reason + ". ") + "Last refresh failed: " + last;
    }

    static List<Section> of(String id, JSONObject rec, long now) {
        List<Section> out = new ArrayList<>();
        JSONObject snap = rec.optJSONObject("snapshot");
        int reports = snap == null ? 0 : snap.optInt("reports", 0);
        Section limits = new Section("");
        List<JSONObject> rows = Rec.list(rec, "account_usage");
        for (JSONObject w : Rec.windows(rec)) if (!repeats(w, rows.size())) limits.lines.add(window(w, reports, now));
        if (!limits.lines.isEmpty()) out.add(limits);

        boolean failing = false;
        for (JSONObject row : rows) failing |= !Rec.str(row, "error").isEmpty();
        if (rows.size() > 1 || failing) {
            Section accounts = new Section("Accounts");
            int n = 0;
            for (JSONObject row : rows) accounts.lines.add(account(row, ++n, now));
            // Accounts the provider lists without numbers, when no row already says so.
            int without = snap == null ? 0 : snap.optInt("accounts_without_usage", 0);
            int disabled = snap == null ? 0 : snap.optInt("disabled_credentials", 0);
            List<String> gaps = new ArrayList<>();
            if (without > 0 && !failing) gaps.add(without + (without == 1 ? " account" : " accounts") + " without usage data");
            if (disabled > 0 && !failing) gaps.add(disabled + (disabled == 1 ? " credential" : " credentials") + " disabled");
            accounts.footer = String.join(" · ", gaps);
            out.add(accounts);
        }
        JSONObject spend = rec.optJSONObject("spend");
        if (spend != null && !Rec.str(spend, "month").isEmpty()) {
            Section s = new Section("Spend in " + Rec.str(spend, "month"));
            s.lines.add(new Line("Total", Fmt.usd(or0(spend, "usd")), tokens(or0(spend, "tokens")) + " · "
                + count((long) or0(spend, "replies"), "reply", "replies") + " · today " + Fmt.usd(or0(spend, "today_usd")), null, false));
            for (JSONObject m : Rec.list(spend, "by_model")) {
                s.lines.add(new Line(Rec.str(m, "model"), Fmt.usd(or0(m, "usd")), tokens(or0(m, "tokens")), null, false));
            }
            s.footer = "omp catalog prices, for replies omp recorded";
            out.add(s);
        }
        JSONObject gw = rec.optJSONObject("ai_gateway");
        if (gw != null && gw.length() > 0) out.add(gateway(gw));
        return out;
    }

    private static Section gateway(JSONObject gw) {
        Section s = new Section("AI Gateway");
        Double balance = Rec.num(gw, "balance_usd"), total = Rec.num(gw, "total_used_usd");
        if (balance != null) s.lines.add(new Line("Credit", Fmt.usd(balance), total == null ? "" : Fmt.usd(total) + " used", null, false));
        else if (total != null) s.lines.add(new Line("Used so far", Fmt.usd(total), "", null, false));
        List<JSONObject> models = Rec.list(gw, "models");
        for (JSONObject m : models.subList(0, Math.min(6, models.size()))) {
            s.lines.add(new Line(Rec.str(m, "model"), Fmt.usd(or0(m, "cost_usd")),
                count((long) or0(m, "requests"), "request", "requests") + " · "
                    + tokens(or0(m, "input_tokens") + or0(m, "output_tokens")), null, false));
        }
        if (models.size() > 6) s.footer = count(models.size() - 6, "more model", "more models");
        else if (models.isEmpty()) s.footer = "Spend per model: " + (Rec.str(gw, "error").isEmpty() ? "none this month" : Fmt.reason(Rec.str(gw, "error")));
        return s;
    }

    /** With a single account, its "hottest account" only repeats a window already listed. */
    static boolean repeats(JSONObject w, int accounts) {
        return accounts <= 1 && "special".equals(Rec.str(w, "kind"));
    }

    /** A window's name as shown to the person. */
    static String label(JSONObject w, int reports) {
        String label = Rec.str(w, "label");
        if (label.isEmpty()) label = Rec.str(w, "kind");
        // The count repeats the header unless a window has fewer reports.
        String count = reports + "-account ";
        if (label.startsWith(count)) label = label.substring(count.length());
        if (!label.isEmpty()) label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
        return label;
    }

    private static Line window(JSONObject w, int reports, long now) {
        String label = label(w, reports);
        Double pct = Rec.pct(w), left = Chip.extra(w, "remaining_usd"), spent = Chip.extra(w, "spent_usd"), budget = Chip.extra(w, "budget_usd");
        String reset = Fmt.resetPhrase(Rec.str(w, "resets_at"), now);
        if (pct == null && left != null) return new Line(label, Fmt.usd(left), reset, null, false);
        if (pct == null && spent != null) return new Line(label, Fmt.usd(spent), reset, null, false);
        List<String> note = new ArrayList<>();
        if (left != null) note.add(Fmt.usd(left) + " left");
        if (spent != null) note.add(budget != null ? Fmt.usd(spent) + " of " + Fmt.usd(budget) : Fmt.usd(spent) + " spent");
        else if (budget != null) note.add(Fmt.usd(budget) + " budget");
        if (!reset.isEmpty()) note.add(reset);
        return new Line(label, Fmt.pct(pct), String.join(" · ", note), pct, true);
    }

    private static Line account(JSONObject row, int index, long now) {
        List<String> name = new ArrayList<>(), note = new ArrayList<>();
        String error = Rec.str(row, "error"), who = Rec.str(row, "account"), plan = Rec.str(row, "plan");
        name.add(String.valueOf(row.optInt("slot", index)));
        Double pct = Rec.pct(row), wallet = Rec.num(row, "remaining_usd");
        if (!error.isEmpty()) {
            return new Line(name.get(0), Fmt.NONE, Fmt.reason(error), null, false);
        }
        if (!plan.isEmpty()) name.add(plan);
        // An email is how the person knows the account; an opaque id is only told apart by its start.
        if (!who.isEmpty()) name.add(who.contains("@") || who.length() <= 8 ? who : who.substring(0, 8));
        String label = Rec.str(row, "label").replaceAll("(?i)\\s+limit$", "");
        if (!label.isEmpty()) note.add(label);
        if (wallet != null && pct != null) note.add(Fmt.usd(wallet) + " wallet");
        String reset = Fmt.resetPhrase(Rec.str(row, "resets_at"), now);
        if (!reset.isEmpty()) note.add(reset);
        Long at = Fmt.millis(Rec.str(row, "fetched_at"));
        if (at != null && now - at > Merge.STALE_MS) note.add("read " + Fmt.age((now - at) / 1000));
        String value = pct == null && wallet != null ? Fmt.usd(wallet) : Fmt.pct(pct);
        return new Line(String.join("  ", name), value, String.join(" · ", note), pct, pct != null);
    }

    private static String count(long n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    private static String tokens(double n) {
        return Fmt.tokens(n) + (n == 1 ? " token" : " tokens");
    }

    private static double or0(JSONObject o, String key) {
        Double v = Rec.num(o, key);
        return v == null ? 0 : v;
    }
}
