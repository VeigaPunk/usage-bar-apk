package io.github.veigapunk.usagebar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Provider records, in the shape omarchy-usage-tray gives them. */
final class Rec {
    static final String[] IDS = {
        "codex", "opencode-go", "minimax", "google", "anthropic", "omp-pass", "mistral", "amr", "vercel"};
    private static final String[] NAMES = {
        "Codex", "OpenCode Go", "MiniMax", "Google", "Anthropic", "omp pass", "Mistral", "OpenDesign", "Vercel"};
    private static final String[] LOGOS = {"C", "O", "M", "g", "A", "P", "ⓜ", "◇", "▲"};

    private Rec() {}

    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return -1;
    }

    static String name(String id) {
        int i = index(id);
        return i < 0 ? id : NAMES[i];
    }

    static String logo(String id) {
        int i = index(id);
        return i < 0 ? "?" : LOGOS[i];
    }

    static Double num(JSONObject o, String key) {
        Object v = o == null ? null : o.opt(key);
        if (v instanceof String) {
            try {
                v = Double.valueOf(((String) v).trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (!(v instanceof Number)) return null;
        double d = ((Number) v).doubleValue();
        return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
    }

    static String str(JSONObject o, String key) {
        Object v = o == null ? null : o.opt(key);
        return v instanceof String ? ((String) v).trim() : "";
    }

    static List<JSONObject> list(JSONObject o, String key) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = o == null ? null : o.optJSONArray(key);
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject item = a.optJSONObject(i);
            if (item != null) out.add(item);
        }
        return out;
    }

    static List<JSONObject> windows(JSONObject rec) {
        return list(rec, "windows");
    }

    static JSONObject window(JSONObject rec, String kind) {
        for (JSONObject w : windows(rec)) if (kind.equals(str(w, "kind"))) return w;
        return null;
    }

    static Double pct(JSONObject o) {
        Double v = num(o, "used_pct");
        return v == null ? null : Fmt.clamp(v);
    }

    static JSONObject window(String kind, String label, Double pct, String resetsAt, JSONObject extra)
            throws JSONException {
        JSONObject w = new JSONObject().put("kind", kind).put("label", label);
        if (pct != null) w.put("used_pct", Fmt.clamp(pct));
        if (resetsAt != null && !resetsAt.isEmpty()) w.put("resets_at", resetsAt);
        if (extra != null && extra.length() > 0) w.put("extra", extra);
        return w;
    }

    /** Can this record show a real number? Anything else stays out of the list. */
    static boolean usable(JSONObject rec) {
        if (rec == null) return false;
        if ("ok".equals(str(rec, "status"))) return true;
        for (JSONObject w : windows(rec)) if (pct(w) != null) return true;
        return false;
    }

    static JSONObject failed(String id, String reason) throws JSONException {
        return new JSONObject().put("id", id).put("name", name(id)).put("logo", logo(id))
            .put("status", "unknown").put("reason", reason).put("windows", new JSONArray());
    }

    /**
     * One record from per-account rows: an average per window kind, then the
     * hottest account. A missing account withholds "hottest", never guesses it.
     *
     * @param kinds window kind and label pairs, in display order
     */
    static JSONObject fold(String id, List<JSONObject> rows, String[][] kinds) throws JSONException {
        JSONArray windows = new JSONArray(), accounts = new JSONArray();
        List<String> plans = new ArrayList<>();
        String oldest = null, firstError = null;
        int failed = 0;
        JSONObject hottest = null;
        double wallet = 0;
        int wallets = 0;
        for (JSONObject row : rows) {
            accounts.put(row);
            if (!str(row, "error").isEmpty()) {
                failed++;
                if (firstError == null) firstError = str(row, "error");
                continue;
            }
            String at = str(row, "fetched_at");
            if (!at.isEmpty() && (oldest == null || at.compareTo(oldest) < 0)) oldest = at;
            String plan = str(row, "plan");
            if (!plan.isEmpty() && !plans.contains(plan)) plans.add(plan);
            if (pct(row) != null && (hottest == null || pct(row) > pct(hottest))) hottest = row;
            Double usd = num(row, "remaining_usd");
            if (usd != null) {
                wallet += usd;
                wallets++;
            }
        }
        for (String[] kind : kinds) {
            double sum = 0;
            int n = 0;
            String reset = null;
            for (JSONObject row : rows) {
                JSONObject all = row.optJSONObject("windows");
                JSONObject w = all == null ? null : all.optJSONObject(kind[0]);
                if (pct(w) == null) continue;
                sum += pct(w);
                n++;
                String r = str(w, "resets_at");
                if (!r.isEmpty() && (reset == null || r.compareTo(reset) < 0)) reset = r;
            }
            if (n > 0) windows.put(window(kind[0], n > 1 ? n + "-account " + kind[1] : kind[1], sum / n, reset, null));
        }
        int good = rows.size() - failed;
        if (hottest != null) {
            boolean whole = failed == 0;
            String label = str(hottest, "label");
            windows.put(window("special", label.isEmpty() ? "Hottest account" : label + " (hottest account)",
                whole ? pct(hottest) : null, whole ? str(hottest, "resets_at") : null, null));
        }
        if (failed == 0 && good > 0 && wallets == good) {
            windows.put(window("credits", "Wallet", null, null, new JSONObject().put("remaining_usd", wallet)));
        }
        boolean ok = windows.length() > 0;
        JSONObject rec = new JSONObject().put("id", id).put("name", name(id)).put("logo", logo(id))
            .put("status", ok ? "ok" : "unknown").put("windows", windows).put("account_usage", accounts)
            .put("snapshot", new JSONObject().put("reports", good).put("accounts_without_usage", failed));
        if (!plans.isEmpty()) rec.put("plan", String.join(" · ", plans));
        if (oldest != null) rec.put("measured_at", oldest);
        if (!ok) rec.put("reason", firstError != null ? firstError : "no_used_pct");
        else if (failed > 0) rec.put("reason", "partial_usage");
        return rec;
    }

    /** Copies the window closest to its cap onto the row itself. */
    static void bind(JSONObject row) throws JSONException {
        JSONObject all = row.optJSONObject("windows");
        if (all == null) return;
        JSONObject top = null;
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
            JSONObject w = all.optJSONObject(it.next());
            if (pct(w) != null && (top == null || pct(w) > pct(top))) top = w;
        }
        if (top == null) return;
        row.put("used_pct", pct(top)).put("label", str(top, "kind_label"));
        if (!str(top, "resets_at").isEmpty()) row.put("resets_at", str(top, "resets_at"));
    }
}
