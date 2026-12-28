package io.github.veigapunk.usagebar;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;

/**
 * Signing in on this phone: the provider shows a page, the user approves there,
 * and the app collects the result. No password ever passes through the app.
 */
final class SignIn {
    static final String CODEX = "codex", OPEN_DESIGN = "amr";

    private static final String DEVICE = "https://auth.openai.com/api/accounts/deviceauth/";
    private static final String AMR = "https://amr-api.open-design.ai/api/v1/cli/device-authorizations";

    /** What the user has to approve, and what the app needs to pick up the answer. */
    static final class Pending {
        final String id, url, code, device, secret;
        final long intervalMs, expiresAt;

        private Pending(String id, String url, String code, String device, String secret, long intervalMs, long expiresAt) {
            this.id = id;
            this.url = url;
            this.code = code;
            this.device = device;
            this.secret = secret;
            this.intervalMs = Math.max(2000, intervalMs);
            this.expiresAt = expiresAt;
        }

        /** OpenAI's page asks for the code; OpenDesign's link already carries it. */
        boolean typeCode() {
            return id.equals(CODEX);
        }

        String toJson() {
            try {
                return new JSONObject().put("id", id).put("url", url).put("code", code).put("device", device)
                    .put("secret", secret).put("interval", intervalMs).put("expires", expiresAt).toString();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        static Pending fromJson(String json) {
            try {
                JSONObject o = new JSONObject(json);
                return new Pending(o.getString("id"), o.getString("url"), o.getString("code"), o.getString("device"),
                    o.getString("secret"), o.getLong("interval"), o.getLong("expires"));
            } catch (JSONException e) {
                return null;
            }
        }
    }

    private SignIn() {}

    static boolean offers(String id) {
        return id.equals(CODEX) || id.equals(OPEN_DESIGN);
    }

    static Pending start(String id, Http.Post http, long now) throws Http.Fail {
        try {
            if (id.equals(CODEX)) {
                JSONObject r = http.post(DEVICE + "usercode", new JSONObject().put("client_id", Codex.CLIENT));
                String device = need(r, "device_auth_id"), code = need(r, "user_code");
                return new Pending(id, "https://auth.openai.com/codex/device", code, device, "",
                    seconds(r, "interval") * 1000, expiry(r, "expires_at", now));
            }
            JSONObject r = http.post(AMR, new JSONObject().put("host", "Usage Bar (Android)").put("profile", "prod")
                .put("cliVersion", "usage-bar-0.2.0"));
            String url = need(r, "activationUrl");
            if (!openDesign(url)) throw new Http.Fail("bad_payload");
            return new Pending(id, url, need(r, "userCode"), need(r, "deviceId"), need(r, "deviceSecret"),
                seconds(r, "pollIntervalSeconds") * 1000, expiry(r, "expiresAt", now));
        } catch (JSONException e) {
            throw new Http.Fail("bad_payload");
        }
    }

    /**
     * Asks once whether the user has approved. Null means not yet. The answer is
     * a Codex account as JSON, or an OpenDesign control key.
     */
    static String poll(Pending p, Http.Post http, long now) throws Http.Fail {
        if (now >= p.expiresAt) throw new Http.Fail("sign_in_timeout");
        try {
            if (p.id.equals(CODEX)) {
                JSONObject r;
                try {
                    r = http.post(DEVICE + "token", new JSONObject().put("device_auth_id", p.device).put("user_code", p.code));
                } catch (Http.Fail e) {
                    if (e.code.equals("forbidden") || e.code.equals("http_404")) return null;
                    throw e;
                }
                return Codex.exchange(need(r, "authorization_code"), need(r, "code_verifier"), http, now).toString();
            }
            JSONObject r = http.post(AMR + "/" + p.device + "/token", new JSONObject().put("deviceSecret", p.secret));
            String key = Rec.str(r, "controlKey");
            if (!key.isEmpty()) return key;
            if ("pending".equals(Rec.str(r, "status"))) return null;
            throw new Http.Fail("sign_in_refused");
        } catch (JSONException e) {
            throw new Http.Fail("bad_payload");
        }
    }

    /** A dropped connection while waiting is not the end of a sign-in. */
    static boolean retry(String code) {
        return code.equals("network") || code.equals("timeout") || code.equals("http_429") || code.startsWith("http_5");
    }

    private static boolean openDesign(String url) {
        try {
            URI u = new URI(url);
            return "https".equals(u.getScheme()) && "open-design.ai".equals(u.getHost());
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    static String need(JSONObject o, String key) throws Http.Fail {
        String v = Rec.str(o, key);
        if (v.isEmpty()) throw new Http.Fail("bad_payload");
        return v;
    }

    private static long seconds(JSONObject o, String key) {
        Double v = Rec.num(o, key);
        return v == null ? 5 : (long) Math.min(30, v);
    }

    private static long expiry(JSONObject o, String key, long now) {
        Long at = Fmt.millis(Rec.str(o, key));
        return at == null ? now + 15 * 60_000L : at;
    }
}
