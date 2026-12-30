package io.github.veigapunk.usagebar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class UsageTest {
    private static final long NOW = Fmt.millis("2026-12-28T12:00:00Z");

    /** Answers by "url key"; an int answer is an HTTP failure. */
    private static final class Fake implements Http {
        final Map<String, Object> answers = new HashMap<>();
        Fake on(String url, String key, String json) { answers.put(url + " " + key, json.replace('\'', '"')); return this; }
        Fake fail(String url, String key, String code) { answers.put(url + " " + key, new Fail(code)); return this; }
        @Override public JSONObject get(String url, String... h) throws Fail {
            assertEquals("Authorization", h[0]);
            Object a = answers.get(url + " " + h[1].substring("Bearer ".length()));
            if (a instanceof Fail) throw (Fail) a;
            assertNotNull("unexpected request " + url, a);
            try {
                return new JSONObject((String) a);
            } catch (org.json.JSONException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static JSONObject probe(String id, Http http, String... keys) {
        return Direct.probe(id, Arrays.asList(keys), http, "install", NOW);
    }

    private static Double pct(JSONObject rec, String kind) {
        return Rec.pct(Rec.window(rec, kind));
    }

    @Test public void percentNeverClaimsAFalseEdge() throws Exception {
        assertEquals("—", Fmt.pct(null));
        assertEquals("0%", Fmt.pct(0.0));
        assertEquals("<1%", Fmt.pct(0.4));
        assertEquals("25%", Fmt.pct(24.83));
        assertEquals("99%", Fmt.pct(99.6));
        assertEquals("100%", Fmt.pct(100.0));
    }

    @Test public void resetsReadLikeTheBar() throws Exception {
        assertEquals("2d 14h", Fmt.resetIn("2026-12-31T02:00:00Z", NOW));
        assertEquals("3d", Fmt.resetIn("2026-12-31T12:30:00Z", NOW));
        assertEquals("45m", Fmt.resetIn("2026-12-28T12:45:30.123+00:00", NOW));
        assertEquals("resets now", Fmt.resetPhrase("2026-12-28T11:00:00Z", NOW));
        assertEquals("", Fmt.resetPhrase("soon", NOW));
        assertEquals("-$1.50", Fmt.usd(-1.5));
        assertEquals("$165", Fmt.usdShort(165.2));
    }

    @Test public void openCodeAveragesKeysAndNamesTheHottest() throws Exception {
        String url = "https://opencode.ai/zen/go/v1/usage";
        String body = "{'usage':{'rolling':{'status':'ok','percent':%d,'resetsAt':'2026-12-28T14:00:00Z'},"
            + "'weekly':{'status':'ok','percent':%d,'resetsAt':'2026-12-30T00:00:00Z'},"
            + "'monthly':{'status':'ok','percent':%d,'resetsAt':'2027-01-09T00:00:00Z'}}}";
        Fake http = new Fake().on(url, "k1", String.format(body, 10, 20, 96)).on(url, "k2", String.format(body, 30, 40, 50));
        JSONObject rec = probe("opencode-go", http, "k1", "k2");
        assertEquals("ok", Rec.str(rec, "status"));
        assertEquals(30, pct(rec, "weekly"), 0);
        assertEquals(20, pct(rec, "session"), 0);
        assertEquals(96, pct(rec, "special"), 0);
        Chip chip = Chip.of("opencode-go", rec);
        assertEquals(2, chip.parts.size());
        assertEquals(Chip.CRITICAL, chip.level());
        List<Detail.Section> s = Detail.of("opencode-go", rec, NOW);
        assertEquals("Weekly", s.get(0).lines.get(0).label);
        assertEquals("resets in 1d 12h", s.get(0).lines.get(0).note);
        assertEquals("Accounts", s.get(1).title);
        assertEquals("Monthly · resets in 11d 12h", s.get(1).lines.get(0).note);
    }

    @Test public void aFailedKeyIsShownAndWithholdsHottest() throws Exception {
        String url = "https://opencode.ai/zen/go/v1/usage";
        Fake http = new Fake().fail(url, "bad", "no_auth")
            .on(url, "good", "{'usage':{'weekly':{'percent':40,'resetsAt':'2026-12-30T00:00:00Z'}}}");
        JSONObject rec = probe("opencode-go", http, "bad", "good");
        assertEquals("partial_usage", Rec.str(rec, "reason"));
        assertEquals(40, pct(rec, "weekly"), 0);
        assertNull(pct(rec, "special"));
        assertEquals("Key rejected", Detail.of("opencode-go", rec, NOW).get(1).lines.get(0).note);
        JSONObject none = probe("opencode-go", http, "bad");
        assertFalse(Rec.usable(none));
        assertEquals("no_auth", Rec.str(none, "reason"));
    }

    @Test public void miniMaxReadsRemainingAndRejectsInside200() throws Exception {
        String url = "https://api.minimax.io/v1/token_plan/remains";
        Fake http = new Fake().on(url, "k", "{'base_resp':{'status_code':0},'model_remains':["
            + "{'model_name':'video','current_weekly_remaining_percent':1},"
            + "{'model_name':'general','start_time':1798455600000,'end_time':1798473600000,'current_interval_status':2,"
            + "'current_interval_remaining_percent':50,'weekly_end_time':1798848000000,'current_weekly_remaining_percent':90,'current_weekly_status':1}]}")
            .on(url, "bad", "{'base_resp':{'status_code':1004}}");
        JSONObject rec = probe("minimax", http, "k");
        assertEquals(10, pct(rec, "weekly"), 0);
        assertEquals(100, pct(rec, "session"), 0);
        assertEquals("no_auth", Rec.str(probe("minimax", http, "bad"), "reason"));
    }

    @Test public void ompPassReadsFractionsAndPlan() throws Exception {
        Fake http = new Fake().on("https://cloud.stencil.so/v1/usage", "k",
            "{'plan':{'name':'Pro','status':'active'},'windows':{'rolling5h':{'usedFraction':0.5,'resetsAt':1798466400},'weekly7d':{'usedFraction':0.81}}}");
        JSONObject rec = probe("omp-pass", http, "k");
        assertEquals(81, pct(rec, "weekly"), 0.001);
        assertEquals(50, pct(rec, "session"), 0);
        assertEquals("Pro", Rec.str(rec, "plan"));
        assertEquals(Chip.WARN, Chip.of("omp-pass", rec).level());
    }

    @Test public void openDesignPicksThePersonalWorkspace() throws Exception {
        String api = "https://amr-api.open-design.ai/api/v1/workspaces";
        Fake http = new Fake().on(api, "k", "{'items':[{'workspaceId':'team','memberStatus':'active','lifecycleState':'active','workspaceType':'team'},"
            + "{'workspaceId':'me 1','memberStatus':'active','lifecycleState':'active','workspaceType':'personal'}]}")
            .on(api + "/me%201/billing/preflight", "k", "{'preflight':{'balanceUsd':'4.00','codingPlan':{'tier':'go','windows':["
                + "{'durationSeconds':604800,'usedCredits':'30','limitCredits':'100','resetsAt':'2026-12-30T00:00:00Z'},"
                + "{'durationSeconds':18000,'usedCredits':'70','limitCredits':'100'},{'durationSeconds':18000,'usedCredits':'x','limitCredits':'1'}]}}}");
        JSONObject rec = probe("amr", http, "k");
        assertEquals("Go", Rec.str(rec, "plan"));
        assertEquals(30, pct(rec, "weekly"), 0);
        assertEquals(70, pct(rec, "special"), 0);
        assertEquals(4.0, Chip.extra(Rec.window(rec, "credits"), "remaining_usd"), 0);
        assertEquals(70, Chip.of("amr", rec).parts.get(0).pct, 0);
    }

    @Test public void mistralFallsToTheKeyThatMayReadBilling() throws Exception {
        String b = "https://api.mistral.ai/v1/billing/";
        Fake http = new Fake().fail(b + "budget", "k1", "forbidden")
            .on(b + "budget", "k2", "{'api_budget':{'usage_percentage':'42.5','initial_budget':'300','reset_at':'2027-01-01T00:00:00Z'},"
                + "'vibe_budget':{'usage_percentage':3,'initial_budget':10,'currency':'EUR'}}")
            .fail(b + "subscription", "k2", "http_500");
        JSONObject rec = probe("mistral", http, "k1", "k2");
        assertEquals(42.5, pct(rec, "monthly"), 0);
        assertEquals("$300.00 budget · resets in 3d 12h", Detail.of("mistral", rec, NOW).get(0).lines.get(0).note);
        assertEquals("", Detail.of("mistral", rec, NOW).get(0).lines.get(1).note);
        assertEquals("forbidden", Rec.str(probe("mistral", http, "k1"), "reason"));
    }

    @Test public void mistralVibeCountsForHeadlineAndAlert() throws Exception {
        org.json.JSONArray windows = new org.json.JSONArray()
            .put(Rec.window("monthly", "API budget", 100.0, null, null))
            .put(Rec.window("vibe-monthly", "Vibe allowance", 20.0, null, null));
        JSONObject rec = Rec.failed("mistral", "").put("status", "ok").put("reason", "budget_exhausted").put("windows", windows);
        assertEquals("API budget is spent. Vibe still works, with 20% of its allowance used.", Detail.alert(rec));
        rec.put("last_error", "timeout");
        assertEquals("API budget is spent. Vibe still works, with 20% of its allowance used. "
            + "Last refresh failed: The provider did not answer in time", Detail.alert(rec));
        rec.remove("last_error");
        windows.getJSONObject(1).put("used_pct", 100);
        assertEquals("Budget is spent. Mistral is refusing requests.", Detail.alert(rec));

        Summary vibeHot = Summary.of("mistral", new JSONObject().put("windows", new org.json.JSONArray()
            .put(Rec.window("monthly", "API budget", 5.0, null, null))
            .put(Rec.window("vibe-monthly", "Vibe allowance", 97.0, null, null))));
        assertEquals(97.0, vibeHot.top, 0);
        assertEquals("Vibe allowance", vibeHot.caption(NOW));
        assertEquals(Chip.CRITICAL, vibeHot.level);

        Summary vibeOnly = Summary.of("mistral", new JSONObject().put("windows", new org.json.JSONArray()
            .put(Rec.window("vibe-monthly", "Vibe allowance", 80.0, null, null))));
        assertEquals(80.0, vibeOnly.top, 0);
        assertEquals("80%", vibeOnly.figure());
        assertEquals("Vibe allowance", vibeOnly.caption(NOW));
    }

    @Test public void hottestWindowNamesItsLimit() throws Exception {
        String url = "https://opencode.ai/zen/go/v1/usage";
        Fake http = new Fake()
            .on(url, "k1", "{'usage':{'rolling':{'percent':85,'resetsAt':'2026-12-28T14:00:00Z'},'weekly':{'percent':20}}}")
            .on(url, "k2", "{'usage':{'rolling':{'percent':10},'weekly':{'percent':60,'resetsAt':'2026-12-30T00:00:00Z'}}}");
        JSONObject rec = probe("opencode-go", http, "k1", "k2");
        JSONObject special = Rec.window(rec, "special");
        assertEquals("5 Hour (hottest account)", Rec.str(special, "label"));
        assertFalse(Detail.repeats(special, 2));
        assertTrue(Detail.repeats(special, 1));
        Summary s = Summary.of("opencode-go", rec);
        assertEquals("5 Hour (hottest account), resets in 2h", s.caption(NOW));
    }

    @Test public void vercelShowsTokenPassAndANegativeBalance() throws Exception {
        String b = "https://ai-gateway.vercel.sh/v1/";
        Fake http = new Fake().on(b + "credits", "k", "{'balance':'-1.25','total_used':'9.5','token_pass':{'granted':'20','remaining':'5',"
            + "'window':{'limit':'4','used':'1','resets_at':'2026-12-28T15:00:00Z'}}}")
            .on(b + "report?start_date=2026-12-01&end_date=2026-12-28&group_by=model", "k",
                "{'results':[{'model':'a','total_cost':1},{'model':'b','total_cost':'2.5','request_count':3,'input_tokens':1500}]}");
        JSONObject rec = probe("vercel", http, "k");
        assertEquals(25, pct(rec, "token-pass-5h"), 0);
        assertEquals(75, pct(rec, "token-pass"), 0);
        Chip chip = Chip.of("vercel", rec);
        assertEquals("-$1.25", chip.parts.get(1).text);
        assertEquals("Vercel, 25%, -$1.25", chip.describe("Vercel"));
        List<Detail.Line> gw = Detail.of("vercel", rec, NOW).get(1).lines;
        assertEquals("b", gw.get(1).label);
        assertEquals("3 requests · 1.5K tokens", gw.get(1).note);
    }

    @Test public void singularCountsReadPlainly() throws Exception {
        org.json.JSONArray models = new org.json.JSONArray();
        for (int i = 0; i < 7; i++) {
            models.put(new JSONObject().put("model", "m" + i).put("requests", i == 0 ? 1 : 3)
                .put("input_tokens", i == 0 ? 1 : 1500).put("output_tokens", 0));
        }
        JSONObject rec = new JSONObject()
            .put("spend", new JSONObject().put("month", "2026-12").put("tokens", 1).put("replies", 1)
                .put("by_model", new org.json.JSONArray().put(new JSONObject().put("model", "a").put("tokens", 1))))
            .put("ai_gateway", new JSONObject().put("models", models));
        List<Detail.Section> s = Detail.of("vercel", rec, NOW);
        Detail.Section spend = s.get(0), gw = s.get(1);
        assertEquals("1 token · 1 reply · today $0.00", spend.lines.get(0).note);
        assertEquals("1 token", spend.lines.get(1).note);
        assertEquals("1 request · 1 token", gw.lines.get(0).note);
        assertEquals("3 requests · 1.5K tokens", gw.lines.get(1).note);
        assertEquals("1 more model", gw.footer);
    }

    private static JSONObject rec(int pct) throws Exception {
        return new JSONObject("{\"status\":\"ok\",\"windows\":[{\"kind\":\"weekly\",\"used_pct\":" + pct + "}]}");
    }

    @Test public void readingsKeepTheBarsOrderAndTheirAge() throws Exception {
        JSONObject direct = new JSONObject()
            .put("mistral", new JSONObject().put("rec", Rec.failed("mistral", "no_auth")).put("at", NOW))
            .put("unknown", new JSONObject().put("rec", rec(1)).put("at", NOW))
            .put("codex", new JSONObject().put("rec", rec(9)).put("at", NOW - Merge.STALE_MS - 1));
        List<Merge.Entry> all = Merge.entries(direct);
        assertEquals(2, all.size());
        assertEquals("codex", all.get(0).id);
        assertTrue(all.get(0).stale(NOW));
        assertFalse(all.get(1).stale(NOW));
        assertEquals("mistral", Merge.next(all, "codex"));
        assertEquals("codex", Merge.next(all, "mistral"));
        assertNull(Merge.find(all, "google"));
        assertTrue(Merge.entries(new JSONObject()).isEmpty());
    }

    @Test public void aFailedRefreshKeepsTheLastReadingAndItsAge() throws Exception {
        JSONObject old = new JSONObject().put("rec", rec(5)).put("at", 1L);
        JSONObject kept = Merge.keepLastGood(old, Rec.failed("minimax", "timeout"), NOW);
        assertEquals(1L, kept.getLong("at"));
        assertEquals("Last refresh failed: The provider did not answer in time", Detail.alert(kept.getJSONObject("rec")));
        assertEquals(NOW, Merge.keepLastGood(kept, rec(6), NOW).getLong("at"));
    }

    @Test public void chipsMatchTheBar() throws Exception {
        JSONObject claude = new JSONObject("{\"status\":\"ok\",\"account_usage\":[{\"used_pct\":100},{\"used_pct\":0}],\"snapshot\":{\"accounts_without_usage\":1}}");
        assertEquals("Anthropic, 100%, 0%, no reading", Chip.of("anthropic", claude).describe("Anthropic"));
        JSONObject mistral = new JSONObject("{\"windows\":[{\"kind\":\"monthly\",\"extra\":{\"spent_usd\":1.5}}]}");
        assertEquals("Mistral, $1.50", Chip.of("mistral", mistral).describe("Mistral"));
        assertEquals(Collections.emptyList(), Detail.of("codex", new JSONObject(), NOW));
        assertEquals("Codex, no reading, no reading", Chip.of("codex", new JSONObject()).describe("Codex"));
    }

    private static String jwt(String claims) {
        return "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(claims.replace('\'', '"').getBytes()) + ".s";
    }

    /** Replays answers in order and records what was asked. */
    private static final class Posts implements Http.Post {
        final java.util.ArrayDeque<Object> answers = new java.util.ArrayDeque<>();
        final java.util.ArrayList<String> asked = new java.util.ArrayList<>();
        Posts then(String json) { answers.add(json.replace('\'', '"')); return this; }
        Posts fail(String code) { answers.add(new Http.Fail(code)); return this; }
        @Override public JSONObject post(String url, JSONObject body) throws Http.Fail {
            asked.add(url + " " + body);
            Object a = answers.remove();
            if (a instanceof Http.Fail) throw (Http.Fail) a;
            try {
                return new JSONObject((String) a);
            } catch (org.json.JSONException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static final String USAGE = "https://chatgpt.com/backend-api/wham/usage";

    @Test public void codexSignsInWithACodeAndSurvivesARestart() throws Exception {
        Posts http = new Posts().then("{'device_auth_id':'d1','user_code':'ABCD-EFGH','interval':'5','expires_at':'2026-12-28T12:15:00.5+00:00'}")
            .fail("forbidden").fail("http_404").then("{'authorization_code':'c1','code_verifier':'v1'}")
            .then("{'access_token':'" + jwt("{'https://api.openai.com/auth':{'chatgpt_account_id':'acc'}}") + "','refresh_token':'r1','expires_in':3600,"
                + "'id_token':'" + jwt("{'email':'me@example.com'}") + "'}");
        SignIn.Pending p = SignIn.Pending.fromJson(SignIn.start("codex", http, NOW).toJson());
        assertEquals("ABCD-EFGH", p.code);
        assertEquals(5000, p.intervalMs);
        assertNull(SignIn.poll(p, http, NOW));
        assertNull(SignIn.poll(p, http, NOW));
        JSONObject account = new JSONObject(SignIn.poll(p, http, NOW));
        assertEquals("acc", account.getString("id"));
        assertEquals("me@example.com", account.getString("email"));
        assertEquals("r1", account.getString("refresh"));
        assertEquals(NOW + 3600_000, account.getLong("expires"));
        try {
            SignIn.poll(p, http, NOW + 16 * 60_000);
            throw new AssertionError("an expired code must stop");
        } catch (Http.Fail e) {
            assertEquals("sign_in_timeout", e.code);
        }
    }

    @Test public void openDesignSignInYieldsAKeyAndOnlyOpensItsOwnPage() throws Exception {
        String start = "{'deviceId':'d','userCode':'ABC123','deviceSecret':'s','expiresAt':'2026-12-28T12:15:00Z','pollIntervalSeconds':2,'activationUrl':'%s'}";
        Posts http = new Posts().then(String.format(start, "https://open-design.ai/cloud/cli/activate?deviceId=d"))
            .then("{'status':'pending','controlKey':null}").then("{'status':'approved','controlKey':'vela_ctrl_1'}").then("{'status':'denied','controlKey':null}")
            .then(String.format(start, "https://open-design.ai.evil.example/"));
        SignIn.Pending p = SignIn.start("amr", http, NOW);
        assertNull(SignIn.poll(p, http, NOW));
        assertEquals("vela_ctrl_1", SignIn.poll(p, http, NOW));
        for (int i = 0; i < 2; i++) {
            try {
                if (i == 0) SignIn.poll(p, http, NOW);
                else SignIn.start("amr", http, NOW);
                throw new AssertionError("must be refused");
            } catch (Http.Fail e) {
                assertEquals(i == 0 ? "sign_in_refused" : "bad_payload", e.code);
            }
        }
    }

    private static JSONObject account(String id, String access, long expires) throws Exception {
        return new JSONObject().put("id", id).put("email", id + "@example.com").put("access", access).put("refresh", "r-" + id).put("expires", expires);
    }

    @Test public void codexReadsBothWindowsAndRenewsOnlyWhenDue() throws Exception {
        String usage = "{'plan_type':'plus','rate_limit':{'primary_window':{'used_percent':%d,'limit_window_seconds':18000,'reset_at':1798470000},"
            + "'secondary_window':{'used_percent':40,'limit_window_seconds':604800,'reset_after_seconds':3600}}}";
        Fake http = new Fake().on(USAGE, "a1", String.format(usage, 10)).on(USAGE, "new", String.format(usage, 70));
        Posts post = new Posts().then("{'access_token':'new','refresh_token':'r9','expires_in':100}");
        java.util.ArrayList<JSONObject> kept = new java.util.ArrayList<>();
        JSONObject rec = Codex.probe(Arrays.asList(account("one", "a1", NOW + 3600_000), account("two", "old", NOW + 1000)), http, post, kept::add, NOW);
        assertEquals("ok", rec.getString("status"));
        assertEquals("Plus", rec.getString("plan"));
        assertEquals(40, pct(rec, "weekly"), 0);
        assertEquals(40, pct(rec, "session"), 0);
        assertEquals(70, pct(rec, "special"), 0);
        assertEquals("2026-12-28T13:00:00Z", Rec.str(Rec.window(rec, "weekly"), "resets_at"));
        assertEquals(1, post.asked.size());
        assertTrue(post.asked.get(0).contains("r-two"));
        assertEquals("r9", kept.get(0).getString("refresh"));
        assertEquals("two", kept.get(0).getString("id"));
        assertEquals("two@example.com", kept.get(0).getString("email"));
    }

    @Test public void codexTellsAnEndedSignInFromABadConnection() throws Exception {
        Fake http = new Fake().fail(USAGE, "a1", "no_auth");
        for (String[] c : new String[][] {{"http_400", "login_expired"}, {"network", "network"}}) {
            JSONObject rec = Codex.probe(Collections.singletonList(account("one", "a1", NOW + 3600_000)), http, new Posts().fail(c[0]), a -> { }, NOW);
            assertEquals(c[1], rec.getString("reason"));
        }
    }

    @Test public void formsAreEncodedAndCarryNoMarker() throws Exception {
        assertEquals("refresh_token=a%2Bb%26c", Http.form(new JSONObject().put("refresh_token", "a+b&c").put(Http.FORM, true)));
    }
}
