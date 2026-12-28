package io.github.veigapunk.usagebar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Providers whose own usage endpoint answers a plain key, asked straight from
 * the phone. Codex is in {@link Codex}. Google and Anthropic are absent on
 * purpose: both forbid other apps from using their subscription sign-in.
 */
final class Direct {
    static final String[] IDS = {"opencode-go", "minimax", "omp-pass", "mistral", "amr", "vercel"};

    private static final long HOUR = 3600_000L;
    private static final Pattern DIGITS = Pattern.compile("\\d{1,18}");

    private Direct() {}

    /** Where a phone browser can create or copy the key. */
    static String keyPage(String id) {
        switch (id) {
            case "opencode-go": return "https://opencode.ai/auth";
            case "minimax": return "https://platform.minimax.io/user-center/payment/token-plan";
            case "omp-pass": return "https://cloud.stencil.so";
            case "mistral": return "https://console.mistral.ai/api-keys";
            case "vercel": return "https://vercel.com/dashboard/ai-gateway/api-keys";
            default: return "";
        }
    }

    /** The provider's own usage page, for the two that no other app may read. */
    static String usagePage(String id) {
        switch (id) {
            case "anthropic": return "https://claude.ai/settings/usage";
            case "google": return "https://antigravity.google.com";
            default: return "";
        }
    }

    static JSONObject probe(String id, List<String> keys, Http http, String installId, long now) {
        try {
            if (id.equals("mistral")) return mistral(keys, http);
            if (id.equals("vercel")) return vercel(keys.get(0), http, now);
            List<JSONObject> rows = new ArrayList<>();
            for (int i = 0; i < keys.size(); i++) {
                JSONObject row;
                try {
                    row = row(id, keys.get(i), http, installId, now);
                    if (Rec.pct(row) == null && Rec.num(row, "remaining_usd") == null) {
                        row = new JSONObject().put("error", "no_used_pct");
                    }
                } catch (Http.Fail e) {
                    row = new JSONObject().put("error", e.code);
                }
                rows.add(row.put("slot", i + 1));
            }
            return Rec.fold(id, rows, kinds(id, rows));
        } catch (Http.Fail e) {
            return failed(id, e.code);
        } catch (JSONException | RuntimeException e) {
            return failed(id, "bad_payload");
        }
    }

    static JSONObject failed(String id, String code) {
        try {
            return Rec.failed(id, code);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static String[][] kinds(String id, List<JSONObject> rows) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[] {"weekly", id.equals("minimax") ? "7 Day" : id.equals("codex") ? "7 days" : "Weekly"});
        out.add(new String[] {"session", "5 Hour"});
        out.add(new String[] {"monthly", "Monthly"});
        // OpenDesign may add windows of other lengths.
        for (JSONObject row : rows) {
            JSONObject all = row.optJSONObject("windows");
            if (all == null) continue;
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                String kind = it.next();
                boolean known = false;
                for (String[] k : out) known |= k[0].equals(kind);
                if (!known) out.add(new String[] {kind, Rec.str(all.optJSONObject(kind), "label")});
            }
        }
        return out.toArray(new String[0][]);
    }

    private static JSONObject row(String id, String key, Http http, String installId, long now)
            throws Http.Fail, JSONException {
        JSONObject row = new JSONObject().put("fetched_at", Fmt.iso(now));
        switch (id) {
            case "opencode-go": opencode(row, key, http, installId); break;
            case "minimax": minimax(row, key, http); break;
            case "omp-pass": ompPass(row, key, http); break;
            default: amr(row, key, http);
        }
        Rec.bind(row);
        return row;
    }

    static void put(JSONObject row, String kind, String label, String longLabel, Double pct, String reset)
            throws JSONException {
        if (pct == null) return;
        JSONObject all = row.optJSONObject("windows");
        if (all == null) row.put("windows", all = new JSONObject());
        Double before = Rec.pct(all.optJSONObject(kind));
        if (before != null && before >= pct) return;
        JSONObject w = new JSONObject().put("label", label).put("kind_label", longLabel).put("used_pct", Fmt.clamp(pct));
        if (reset != null && !reset.isEmpty()) w.put("resets_at", reset);
        all.put(kind, w);
    }

    private static String bearer(String key) {
        return "Bearer " + key;
    }

    private static void opencode(JSONObject row, String key, Http http, String installId)
            throws Http.Fail, JSONException {
        JSONObject usage = http.get("https://opencode.ai/zen/go/v1/usage",
            "Authorization", bearer(key), "x-opencode-session", installId).optJSONObject("usage");
        if (usage == null) throw new Http.Fail("bad_payload");
        String[][] spec = {{"rolling", "session", "5h", "5 Hour"}, {"weekly", "weekly", "7d", "Weekly"},
            {"monthly", "monthly", "monthly", "Monthly"}};
        for (String[] s : spec) {
            JSONObject w = usage.optJSONObject(s[0]);
            put(row, s[1], s[2], s[3], Rec.num(w, "percent"), Rec.str(w, "resetsAt"));
        }
    }

    private static void minimax(JSONObject row, String key, Http http) throws Http.Fail, JSONException {
        JSONObject body = http.get("https://api.minimax.io/v1/token_plan/remains", "Authorization", bearer(key));
        // MiniMax answers HTTP 200 even for a rejected key.
        Double code = Rec.num(body.optJSONObject("base_resp"), "status_code");
        if (code == null) throw new Http.Fail("bad_payload");
        if (code != 0) throw new Http.Fail(code == 1004 || code == 2049 ? "no_auth" : "http_" + code.intValue());
        for (JSONObject b : Rec.list(body, "model_remains")) {
            if (!"general".equals(Rec.str(b, "model_name"))) continue;
            Double shortState = Rec.num(b, "current_interval_status"), weekState = Rec.num(b, "current_weekly_status");
            if (is(shortState, 3) && is(weekState, 3) && is(Rec.num(b, "current_interval_total_count"), 0)
                && is(Rec.num(b, "current_weekly_total_count"), 0)) throw new Http.Fail("no_plan");
            put(row, "weekly", "7d", "7 Day", used(b, "current_weekly_remaining_percent", weekState),
                epoch(Rec.num(b, "weekly_end_time")));
            Double from = Rec.num(b, "start_time"), to = Rec.num(b, "end_time");
            String label = "5 Hour";
            if (from != null && to != null) {
                long span = Math.round(ms(to) - ms(from));
                if (span > 0 && span % HOUR == 0) label = span / HOUR + " Hour";
            }
            put(row, "session", "5h", label, used(b, "current_interval_remaining_percent", shortState), epoch(to));
        }
    }

    private static boolean is(Double v, int n) {
        return v != null && v == n;
    }

    /** Status 2 means exhausted, whatever percentage came with it. */
    private static Double used(JSONObject b, String key, Double status) {
        if (is(status, 2)) return 100.0;
        Double left = Rec.num(b, key);
        return left == null ? null : 100 - left;
    }

    private static double ms(double t) {
        return t < 1e12 ? t * 1000 : t;
    }

    static String epoch(Double t) {
        return t == null || t <= 0 ? null : Fmt.iso((long) ms(t));
    }

    private static void ompPass(JSONObject row, String key, Http http) throws Http.Fail, JSONException {
        JSONObject body = http.get("https://cloud.stencil.so/v1/usage", "Authorization", bearer(key));
        JSONObject all = body.optJSONObject("windows"), plan = body.optJSONObject("plan");
        if (plan != null && !Rec.str(plan, "name").isEmpty() && !"none".equals(Rec.str(plan, "status"))) {
            row.put("plan", Rec.str(plan, "name"));
        }
        if (all == null) throw new Http.Fail("no_plan");
        String[][] spec = {{"weekly7d", "weekly", "7d", "Weekly"}, {"rolling5h", "session", "5h", "5 Hour"}};
        for (String[] s : spec) {
            JSONObject w = all.optJSONObject(s[0]);
            Double f = Rec.num(w, "usedFraction"), at = Rec.num(w, "resetsAt");
            put(row, s[1], s[2], s[3], f == null ? null : f * 100, at != null ? epoch(at) : Rec.str(w, "resetsAt"));
        }
    }

    private static void amr(JSONObject row, String key, Http http) throws Http.Fail, JSONException {
        String api = "https://amr-api.open-design.ai/api/v1/workspaces";
        JSONObject best = null;
        for (JSONObject w : Rec.list(http.get(api, "Authorization", bearer(key)), "items")) {
            if (!"active".equals(Rec.str(w, "memberStatus")) || !"active".equals(Rec.str(w, "lifecycleState"))) continue;
            boolean personal = "personal".equals(Rec.str(w, "workspaceType"));
            if (best == null || personal && !"personal".equals(Rec.str(best, "workspaceType"))) best = w;
        }
        String ws = Rec.str(best, "workspaceId");
        if (ws.isEmpty()) throw new Http.Fail("no_workspace");
        JSONObject body = http.get(api + "/" + encode(ws) + "/billing/preflight",
            "Authorization", bearer(key), "x-vela-workspace-id", ws);
        if (body.optJSONObject("preflight") != null) body = body.optJSONObject("preflight");
        JSONObject plan = body.optJSONObject("codingPlan");
        if (plan == null) throw new Http.Fail("bad_payload");
        String tier = Rec.str(plan, "tier");
        if (!tier.isEmpty() && !tier.equalsIgnoreCase("unknown")) {
            row.put("plan", Character.toUpperCase(tier.charAt(0)) + tier.substring(1).toLowerCase(java.util.Locale.ROOT));
        }
        for (JSONObject w : Rec.list(plan, "windows")) {
            String used = Rec.str(w, "usedCredits"), limit = Rec.str(w, "limitCredits");
            Double seconds = Rec.num(w, "durationSeconds");
            if (!DIGITS.matcher(used).matches() || !DIGITS.matcher(limit).matches() || seconds == null || seconds <= 0) continue;
            double cap = Double.parseDouble(limit);
            if (cap <= 0) continue;
            long s = seconds.longValue();
            String span = s % 86400 == 0 ? s / 86400 + "d" : s % 3600 == 0 ? s / 3600 + "h" : s / 60 + "m";
            String kind = s == 18000 ? "session" : s == 604800 ? "weekly" : "window-" + s;
            put(row, kind, span, s == 18000 ? "5 Hour" : s == 604800 ? "Weekly" : span,
                100 * Double.parseDouble(used) / cap, Rec.str(w, "resetsAt"));
        }
        Double balance = Rec.num(body, "balanceUsd");
        if (balance != null) row.put("remaining_usd", Math.max(0, balance));
    }

    /** Budgets belong to the organization, so the first key that may read them speaks for all. */
    private static JSONObject mistral(List<String> keys, Http http) throws Http.Fail, JSONException {
        Http.Fail last = new Http.Fail("no_auth");
        for (String key : keys) {
            try {
                String base = "https://api.mistral.ai/v1/billing/";
                JSONObject budget = http.get(base + "budget", "Authorization", bearer(key));
                String plan = "";
                try {
                    plan = Rec.str(http.get(base + "subscription", "Authorization", bearer(key)), "plan_name");
                } catch (Http.Fail optional) {
                    // The plan name is decoration.
                }
                JSONArray windows = new JSONArray();
                budget(windows, "monthly", "API budget", budget.optJSONObject("api_budget"));
                budget(windows, "vibe-monthly", "Vibe allowance", budget.optJSONObject("vibe_budget"));
                if (windows.length() == 0) throw new Http.Fail("no_used_pct");
                JSONObject rec = Rec.failed("mistral", "").put("status", "ok").put("windows", windows)
                    .put("measured_at", Fmt.iso(System.currentTimeMillis()));
                rec.remove("reason");
                if (!plan.isEmpty()) rec.put("plan", plan);
                Double api = Rec.pct(Rec.window(rec, "monthly"));
                if (api != null && api >= 100) rec.put("reason", "budget_exhausted");
                return rec;
            } catch (Http.Fail e) {
                last = e;
            }
        }
        throw last;
    }

    private static void budget(JSONArray out, String kind, String label, JSONObject b) throws JSONException {
        Double pct = Rec.num(b, "usage_percentage");
        if (pct == null) return;
        // `included` says whether the plan has the allowance; older answers only give its amount.
        Double amount = Rec.num(b, "initial_budget");
        boolean has = b.has("included") ? b.optBoolean("included") : amount == null || amount > 0;
        if (!has && pct == 0) return;
        JSONObject extra = new JSONObject();
        String currency = Rec.str(b, "currency");
        if (amount != null && amount > 0 && (currency.isEmpty() || currency.equals("USD"))) extra.put("budget_usd", amount);
        out.put(Rec.window(kind, label, pct, Rec.str(b, "reset_at"), extra));
    }

    private static JSONObject vercel(String key, Http http, long now) throws Http.Fail, JSONException {
        String base = "https://ai-gateway.vercel.sh/v1/";
        JSONObject credits = http.get(base + "credits", "Authorization", bearer(key));
        JSONArray windows = new JSONArray();
        JSONObject pass = credits.optJSONObject("token_pass");
        JSONObject five = pass == null ? null : pass.optJSONObject("window");
        capped(windows, "token-pass-5h", "Token Pass 5-hour", Rec.num(five, "used"), Rec.num(five, "limit"), Rec.str(five, "resets_at"));
        Double granted = Rec.num(pass, "granted"), left = Rec.num(pass, "remaining");
        if (granted != null && left != null) {
            capped(windows, "token-pass", "Token Pass month", Math.max(0, granted - left), granted, Rec.str(pass, "resets_at"));
        }
        JSONObject gateway = new JSONObject();
        Double balance = Rec.num(credits, "balance"), total = Rec.num(credits, "total_used");
        if (balance != null) {
            windows.put(Rec.window("gateway-credit", "AI Gateway credit", null, null, new JSONObject().put("remaining_usd", balance)));
        }
        if (total != null) gateway.put("total_used_usd", total);
        if (windows.length() == 0) throw new Http.Fail("no_used_pct");
        String today = Fmt.iso(now).substring(0, 10);
        try {
            List<JSONObject> rows = Rec.list(http.get(base + "report?start_date=" + today.substring(0, 8) + "01&end_date="
                + today + "&group_by=model", "Authorization", bearer(key)), "results");
            List<JSONObject> models = new ArrayList<>();
            for (JSONObject r : rows) {
                if (Rec.str(r, "model").isEmpty()) continue;
                models.add(new JSONObject().put("model", Rec.str(r, "model"))
                    .put("cost_usd", or0(Rec.num(r, "total_cost"))).put("requests", or0(Rec.num(r, "request_count")))
                    .put("input_tokens", or0(Rec.num(r, "input_tokens"))).put("output_tokens", or0(Rec.num(r, "output_tokens"))));
            }
            models.sort((a, b) -> Double.compare(b.optDouble("cost_usd"), a.optDouble("cost_usd")));
            gateway.put("models", new JSONArray(models)).put("source", "report");
        } catch (Http.Fail e) {
            gateway.put("error", e.code);
        }
        JSONObject rec = Rec.failed("vercel", "").put("status", "ok").put("windows", windows)
            .put("ai_gateway", gateway).put("measured_at", Fmt.iso(now));
        rec.remove("reason");
        return rec;
    }

    private static void capped(JSONArray out, String kind, String label, Double used, Double limit, String reset)
            throws JSONException {
        if (used == null || limit == null || limit <= 0) return;
        out.put(Rec.window(kind, label, 100 * used / limit, reset,
            new JSONObject().put("spent_usd", used).put("budget_usd", limit)));
    }

    private static double or0(Double v) {
        return v == null ? 0 : v;
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
