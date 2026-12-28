package io.github.veigapunk.usagebar;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** ChatGPT accounts signed in on this phone, and the Codex limits OpenAI reports for them. */
final class Codex {
    /** The Codex CLI's public client id: the one OpenAI's device sign-in and usage page answer to. */
    static final String CLIENT = "app_EMoamEEZ73f0CkXaXp7hrann";
    private static final String TOKEN = "https://auth.openai.com/oauth/token";
    private static final String USAGE = "https://chatgpt.com/backend-api/wham/usage";
    private static final String CLAIMS = "https://api.openai.com/auth";
    private static final long EARLY_MS = 5 * 60_000L;

    /** Stores a renewed account at once: OpenAI accepts each refresh token only one time. */
    interface Keep {
        void renewed(JSONObject account);
    }

    private Codex() {}

    static JSONObject exchange(String code, String verifier, Http.Post http, long now) throws Http.Fail, JSONException {
        return account(new JSONObject(), http.post(TOKEN, new JSONObject().put("grant_type", "authorization_code")
            .put("client_id", CLIENT).put("code", code).put("code_verifier", verifier)
            .put("redirect_uri", "https://auth.openai.com/deviceauth/callback").put(Http.FORM, true)), now);
    }

    private static JSONObject refresh(JSONObject account, Http.Post http, Keep keep, long now)
            throws Http.Fail, JSONException {
        JSONObject r;
        try {
            r = http.post(TOKEN, new JSONObject().put("grant_type", "refresh_token").put("client_id", CLIENT)
                .put("refresh_token", Rec.str(account, "refresh")).put(Http.FORM, true));
        } catch (Http.Fail e) {
            throw e.code.equals("http_400") || e.code.equals("no_auth") ? new Http.Fail("login_expired") : e;
        }
        JSONObject next = account(account, r, now);
        keep.renewed(next);
        return next;
    }

    private static JSONObject account(JSONObject old, JSONObject r, long now) throws Http.Fail, JSONException {
        String access = SignIn.need(r, "access_token"), refresh = Rec.str(r, "refresh_token");
        if (refresh.isEmpty()) refresh = SignIn.need(old, "refresh");
        JSONObject mine = claims(access), id = claims(Rec.str(r, "id_token"));
        String who = Rec.str(mine.optJSONObject(CLAIMS), "chatgpt_account_id");
        if (who.isEmpty()) who = Rec.str(id.optJSONObject(CLAIMS), "chatgpt_account_id");
        if (who.isEmpty()) who = SignIn.need(old, "id");
        String email = Rec.str(id, "email");
        if (email.isEmpty()) email = Rec.str(mine.optJSONObject("https://api.openai.com/profile"), "email");
        if (email.isEmpty()) email = Rec.str(old, "email");
        Double lasts = Rec.num(r, "expires_in");
        return new JSONObject().put("id", who).put("email", email).put("access", access).put("refresh", refresh)
            .put("expires", now + (lasts == null ? 3600 : lasts.longValue()) * 1000);
    }

    /** Read for display and routing only; OpenAI checks the signature on its side. */
    private static JSONObject claims(String jwt) {
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) return new JSONObject();
        try {
            return new JSONObject(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        } catch (JSONException | IllegalArgumentException e) {
            return new JSONObject();
        }
    }

    static JSONObject probe(List<JSONObject> accounts, Http http, Http.Post post, Keep keep, long now) {
        List<JSONObject> rows = new ArrayList<>();
        try {
            for (int i = 0; i < accounts.size(); i++) {
                JSONObject row;
                try {
                    row = row(accounts.get(i), http, post, keep, now);
                    if (Rec.pct(row) == null) row = new JSONObject().put("error", "no_used_pct");
                } catch (Http.Fail e) {
                    row = new JSONObject().put("error", e.code);
                }
                rows.add(row.put("slot", i + 1));
            }
            return Rec.fold("codex", rows, Direct.kinds("codex", rows));
        } catch (JSONException | RuntimeException e) {
            return Direct.failed("codex", "bad_payload");
        }
    }

    private static JSONObject row(JSONObject account, Http http, Http.Post post, Keep keep, long now)
            throws Http.Fail, JSONException {
        boolean renewed = account.optLong("expires") - now < EARLY_MS;
        if (renewed) account = refresh(account, post, keep, now);
        JSONObject body;
        try {
            body = usage(account, http);
        } catch (Http.Fail e) {
            if (!e.code.equals("no_auth")) throw e;
            if (renewed) throw new Http.Fail("login_expired");
            account = refresh(account, post, keep, now);
            body = usage(account, http);
        }
        JSONObject row = new JSONObject().put("fetched_at", Fmt.iso(now)).put("account", Rec.str(account, "email"));
        String plan = Rec.str(body, "plan_type");
        if (!plan.isEmpty()) row.put("plan", plan.substring(0, 1).toUpperCase(Locale.ROOT) + plan.substring(1));
        JSONObject limit = body.optJSONObject("rate_limit");
        if (limit != null) {
            window(row, limit.optJSONObject("primary_window"), now);
            window(row, limit.optJSONObject("secondary_window"), now);
        }
        // Seats billed in credits have a spending cap in place of windows.
        JSONObject control = body.optJSONObject("spend_control");
        JSONObject cap = control == null ? null : control.optJSONObject("individual_limit");
        if (cap != null) {
            Double used = Rec.num(cap, "used"), max = Rec.num(cap, "limit");
            Double pct = used != null && max != null && max > 0 ? Double.valueOf(100 * used / max) : Rec.num(cap, "used_percent");
            Direct.put(row, "monthly", "cap", "Spend cap", pct, reset(cap, now));
        }
        Rec.bind(row);
        return row;
    }

    private static JSONObject usage(JSONObject account, Http http) throws Http.Fail {
        return http.get(USAGE, "Authorization", "Bearer " + Rec.str(account, "access"),
            "ChatGPT-Account-Id", Rec.str(account, "id"));
    }

    private static void window(JSONObject row, JSONObject w, long now) throws JSONException {
        Double pct = Rec.num(w, "used_percent"), seconds = Rec.num(w, "limit_window_seconds");
        if (pct == null) return;
        long s = seconds == null ? 604800 : seconds.longValue();
        long days = Math.round(s / 86400.0), hours = Math.max(1, Math.round(s / 3600.0));
        String kind = hours == 5 ? "session" : days == 7 ? "weekly" : days >= 28 && days <= 31 ? "monthly" : "window-" + s;
        String label = s >= 86400 ? days + (days == 1 ? " day" : " days") : hours + " Hour";
        Direct.put(row, kind, label, kind.equals("monthly") ? "Monthly" : label, pct, reset(w, now));
    }

    private static String reset(JSONObject w, long now) {
        Double at = Rec.num(w, "reset_at"), after = Rec.num(w, "reset_after_seconds");
        if (at != null && at > 0) return Direct.epoch(at);
        return after == null ? null : Fmt.iso(now + after.longValue() * 1000);
    }
}
