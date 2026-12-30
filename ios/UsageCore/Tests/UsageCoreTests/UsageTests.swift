import XCTest
@testable import UsageCore

/// The Android app's UsageTest, for the same rules here.
final class UsageTests: XCTestCase {
    private let now = Fmt.date("2026-12-28T12:00:00Z")!

    /// Answers a GET by "url key", and POSTs in the order given. Text is an answer, `Fail` a failure.
    private actor Fake: Http {
        private var gets: [String: Result<String, Fail>] = [:]
        private var posts: [Result<String, Fail>]
        private(set) var sent: [Request] = []

        init(_ gets: [(String, String, Result<String, Fail>)] = [], posts: [Result<String, Fail>] = []) {
            for (url, key, answer) in gets { self.gets[url + " " + key] = answer }
            self.posts = posts
        }

        func send(_ request: Request) async throws -> JSON {
            sent.append(request)
            let answer: Result<String, Fail>?
            if request.body == nil {
                let key = request.headers["Authorization"]?.dropFirst("Bearer ".count) ?? ""
                answer = gets[request.url + " " + key]
            } else {
                answer = posts.isEmpty ? nil : posts.removeFirst()
            }
            guard let answer else {
                XCTFail("unexpected request \(request.url)")
                throw Fail("unexpected")
            }
            return JSON(object: Data(try answer.get().replacingOccurrences(of: "'", with: "\"").utf8))!
        }
    }

    private actor Kept {
        private(set) var accounts: [Account] = []
        func add(_ a: Account) { accounts.append(a) }
    }

    private func probe(_ p: Provider, _ http: Http, _ keys: String...) async -> Record {
        await Direct.probe(p, keys: keys, http: http, installID: "install", now: now)
    }

    private func pct(_ rec: Record, _ kind: String) -> Double? { rec.window(kind)?.pct }

    func testPercentNeverClaimsAFalseEdge() {
        XCTAssertEqual([nil, 0, 0.4, 24.83, 99.6, 100].map(Fmt.pct), ["—", "0%", "<1%", "25%", "99%", "100%"])
    }

    func testTimesAndMoneyReadLikeTheBar() {
        XCTAssertEqual(Fmt.resetIn("2026-12-31T02:00:00Z", now: now), "2d 14h")
        XCTAssertEqual(Fmt.resetIn("2026-12-31T12:30:00Z", now: now), "3d")
        XCTAssertEqual(Fmt.resetIn("2026-12-28T12:45:30.123+00:00", now: now), "45m")
        XCTAssertEqual(Fmt.resetIn("2026-12-28T15:00:00.123456+02:00", now: now), "1h")
        XCTAssertEqual(Fmt.resetIn("2026-12-28 12:45:30", now: now), "45m")
        XCTAssertEqual(Fmt.resetPhrase("2026-12-28T11:00:00Z", now: now), "resets now")
        XCTAssertEqual(Fmt.resetPhrase("soon", now: now), "")
        XCTAssertEqual(Fmt.usd(-1.5), "-$1.50")
        XCTAssertEqual(Fmt.usdShort(165.2), "$165")
        XCTAssertEqual(Fmt.tokens(1500), "1.5K")
        XCTAssertEqual(Fmt.age(7300), "2h ago")
    }

    func testOpenCodeAveragesKeysAndNamesTheHottest() async {
        let url = "https://opencode.ai/zen/go/v1/usage"
        func body(_ a: Int, _ b: Int, _ c: Int) -> Result<String, Fail> {
            .success("{'usage':{'rolling':{'percent':\(a),'resetsAt':'2026-12-28T14:00:00Z'},'weekly':{'percent':\(b),'resetsAt':'2026-12-30T00:00:00Z'},"
                + "'monthly':{'percent':\(c),'resetsAt':'2027-01-09T00:00:00Z'}}}")
        }
        let http = Fake([(url, "k1", body(10, 20, 96)), (url, "k2", body(30, 40, 50))])
        let rec = await probe(.opencode, http, "k1", "k2")
        XCTAssertTrue(rec.ok)
        XCTAssertEqual(pct(rec, "weekly"), 30)
        XCTAssertEqual(pct(rec, "session"), 20)
        XCTAssertEqual(pct(rec, "special"), 96)
        let s = Summary(rec)
        XCTAssertEqual(s.level, .critical)
        XCTAssertEqual(s.figure, "96%")
        XCTAssertEqual(s.caption(now), "Monthly (hottest account), resets in 11d 12h")
        XCTAssertEqual(s.spoken, "OpenCode Go, 30%, 96%")
        let d = Detail.sections(rec, now: now)
        XCTAssertEqual(d[0].lines[0].label, "Weekly")
        XCTAssertEqual(d[0].lines[0].note, "resets in 1d 12h")
        XCTAssertEqual(d[1].title, "Accounts")
        XCTAssertEqual(d[1].lines[0].note, "Monthly · resets in 11d 12h")
        let sent = await http.sent
        XCTAssertEqual(sent[0].headers["x-opencode-session"], "install")
    }

    func testAFailedKeyIsShownAndWithholdsHottest() async {
        let url = "https://opencode.ai/zen/go/v1/usage"
        let http = Fake([(url, "bad", .failure(Fail("no_auth"))), (url, "good", .success("{'usage':{'weekly':{'percent':40}}}"))])
        let rec = await probe(.opencode, http, "bad", "good")
        XCTAssertEqual(rec.reason, "partial_usage")
        XCTAssertEqual(pct(rec, "weekly"), 40)
        XCTAssertNil(pct(rec, "special"))
        XCTAssertEqual(Detail.sections(rec, now: now)[1].lines[0].note, "Key rejected")
        let none = await probe(.opencode, http, "bad")
        XCTAssertFalse(none.ok)
        XCTAssertEqual(none.reason, "no_auth")
    }

    func testMiniMaxReadsRemainingAndRejectsInside200() async {
        let url = "https://api.minimax.io/v1/token_plan/remains"
        let http = Fake([(url, "k", .success("{'base_resp':{'status_code':0},'model_remains':["
            + "{'model_name':'video','current_weekly_remaining_percent':1},"
            + "{'model_name':'general','start_time':1798455600000,'end_time':1798473600000,'current_interval_status':2,"
            + "'current_interval_remaining_percent':50,'weekly_end_time':1798848000000,'current_weekly_remaining_percent':90,'current_weekly_status':1}]}")),
            (url, "bad", .success("{'base_resp':{'status_code':1004}}"))])
        let rec = await probe(.minimax, http, "k")
        XCTAssertEqual(pct(rec, "weekly"), 10)
        XCTAssertEqual(pct(rec, "session"), 100)
        let bad = await probe(.minimax, http, "bad")
        XCTAssertEqual(bad.reason, "no_auth")
    }

    func testOmpPassReadsFractionsAndPlan() async {
        let http = Fake([("https://cloud.stencil.so/v1/usage", "k", .success("{'plan':{'name':'Pro','status':'active'},"
            + "'windows':{'rolling5h':{'usedFraction':0.5,'resetsAt':1798466400},'weekly7d':{'usedFraction':0.81}}}"))])
        let rec = await probe(.ompPass, http, "k")
        XCTAssertEqual(pct(rec, "weekly")!, 81, accuracy: 0.001)
        XCTAssertEqual(pct(rec, "session"), 50)
        XCTAssertEqual(rec.window("session")?.resetsAt, "2026-12-28T14:00:00Z")
        XCTAssertEqual(rec.plan, "Pro")
        XCTAssertEqual(Summary(rec).level, .warn)
    }

    func testOpenDesignPicksThePersonalWorkspace() async {
        let api = "https://amr-api.open-design.ai/api/v1/workspaces"
        let http = Fake([(api, "k", .success("{'items':[{'workspaceId':'team','memberStatus':'active','lifecycleState':'active','workspaceType':'team'},"
            + "{'workspaceId':'me 1','memberStatus':'active','lifecycleState':'active','workspaceType':'personal'}]}")),
            (api + "/me%201/billing/preflight", "k", .success("{'preflight':{'balanceUsd':'4.00','codingPlan':{'tier':'go','windows':["
                + "{'durationSeconds':604800,'usedCredits':'30','limitCredits':'100','resetsAt':'2026-12-30T00:00:00Z'},"
                + "{'durationSeconds':18000,'usedCredits':'70','limitCredits':'100'},{'durationSeconds':18000,'usedCredits':'x','limitCredits':'1'}]}}}"))])
        let rec = await probe(.openDesign, http, "k")
        XCTAssertEqual(rec.plan, "Go")
        XCTAssertEqual(pct(rec, "weekly"), 30)
        XCTAssertEqual(pct(rec, "special"), 70)
        XCTAssertEqual(rec.window("credits")?.remainingUSD, 4)
        XCTAssertEqual(Summary(rec).spoken, "OpenDesign, 70%")
    }

    func testMistralFallsToTheKeyThatMayReadBilling() async {
        let b = "https://api.mistral.ai/v1/billing/"
        let http = Fake([(b + "budget", "k1", .failure(Fail("forbidden"))),
            (b + "budget", "k2", .success("{'api_budget':{'usage_percentage':'42.5','initial_budget':'300','reset_at':'2027-01-01T00:00:00Z'},"
                + "'vibe_budget':{'usage_percentage':3,'initial_budget':10,'currency':'EUR'}}")),
            (b + "subscription", "k2", .failure(Fail("http_500")))])
        let rec = await probe(.mistral, http, "k1", "k2")
        XCTAssertEqual(pct(rec, "monthly"), 42.5)
        let lines = Detail.sections(rec, now: now)[0].lines
        XCTAssertEqual(lines.map(\.note), ["$300.00 budget · resets in 3d 12h", ""])
        XCTAssertEqual(Summary(rec).figure, "43%")
        let refused = await probe(.mistral, http, "k1")
        XCTAssertEqual(refused.reason, "forbidden")
    }

    func testMistralBudgetAndVibeHeadline() {
        let spent = Record(.mistral, reason: "budget_exhausted", windows: [
            Window(kind: "monthly", label: "API budget", pct: 100),
            Window(kind: "vibe-monthly", label: "Vibe allowance", pct: 20)])
        XCTAssertEqual(Detail.alert(spent), "API budget is spent. Vibe still works, with 20% of its allowance used.")
        XCTAssertEqual(Summary(spent).top, 100)
        let vibeOnly = Record(.mistral, windows: [Window(kind: "vibe-monthly", label: "Vibe allowance", pct: 97)])
        XCTAssertEqual(Summary(vibeOnly).figure, "97%")
        let bothGone = Record(.mistral, reason: "budget_exhausted", windows: [
            Window(kind: "monthly", label: "API budget", pct: 100),
            Window(kind: "vibe-monthly", label: "Vibe allowance", pct: 100)])
        XCTAssertEqual(Detail.alert(bothGone), "Budget is spent. Mistral is refusing requests.")
    }

    func testVercelShowsTokenPassAndANegativeBalance() async {
        let b = "https://ai-gateway.vercel.sh/v1/"
        let http = Fake([(b + "credits", "k", .success("{'balance':'-1.25','total_used':'9.5','token_pass':{'granted':'20','remaining':'5',"
            + "'window':{'limit':'4','used':'1','resets_at':'2026-12-28T15:00:00Z'}}}")),
            (b + "report?start_date=2026-12-01&end_date=2026-12-28&group_by=model", "k",
             .success("{'results':[{'model':'a','total_cost':1},{'model':'b','total_cost':'2.5','request_count':3,'input_tokens':1500}]}"))])
        let rec = await probe(.vercel, http, "k")
        XCTAssertEqual(pct(rec, "token-pass-5h"), 25)
        XCTAssertEqual(pct(rec, "token-pass"), 75)
        let s = Summary(rec)
        XCTAssertEqual(s.spoken, "Vercel, 25%, -$1.25")
        XCTAssertEqual(s.figure, "75%")
        XCTAssertEqual(s.amount, "-$1.25")
        let gateway = Detail.sections(rec, now: now)[1].lines
        XCTAssertEqual(gateway[1], Detail.Line(label: "b", value: "$2.50", note: "3 requests · 1.5K tokens"))
    }

    func testSingularCountsReadPlainly() {
        let models = (0..<7).map { Gateway.Model(name: "m\($0)", usd: 0, requests: $0 == 0 ? 1 : 3, tokens: $0 == 0 ? 1 : 1500) }
        let gateway = Detail.sections(Record(.vercel, gateway: Gateway(models: models)), now: now)[0]
        XCTAssertEqual(gateway.lines[0].note, "1 request · 1 token")
        XCTAssertEqual(gateway.lines[1].note, "3 requests · 1.5K tokens")
        XCTAssertEqual(gateway.footer, "1 more model")
    }

    func testAFailedRefreshKeepsTheLastReadingAndItsAge() throws {
        let good = Record(.minimax, windows: [Window(kind: "weekly", label: "7 Day", pct: 5)])
        let old = Entry(record: good, at: Date(timeIntervalSince1970: 1))
        let kept = Entry.next(after: old, .failed(.minimax, "timeout"), now: now)
        XCTAssertEqual(kept.at, old.at)
        XCTAssertTrue(kept.isStale(now))
        XCTAssertEqual(Detail.alert(kept.record), "Last refresh failed: The provider did not answer in time")
        XCTAssertEqual(try JSONDecoder().decode(Entry.self, from: JSONEncoder().encode(kept)), kept)
        XCTAssertEqual(Entry.next(after: kept, good, now: now), Entry(record: good, at: now))
        XCTAssertEqual(Entry.next(after: nil, .failed(.minimax, "timeout"), now: now).record.reason, "timeout")
    }

    func testNothingReadIsSaidPlainly() {
        let s = Summary(Record(.codex))
        XCTAssertEqual(s.spoken, "Codex, no reading, no reading")
        XCTAssertEqual(s.figure, "—")
        XCTAssertEqual(s.caption(now), "No reading")
        XCTAssertEqual(Detail.sections(Record(.codex), now: now), [])
    }

    private func jwt(_ claims: String) -> String {
        let body = Data(claims.replacingOccurrences(of: "'", with: "\"").utf8).base64EncodedString()
        return "h." + body.replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "") + ".s"
    }

    private func code(_ body: () async throws -> Void) async -> String {
        do {
            try await body()
            return ""
        } catch {
            return (error as? Fail)?.code ?? "\(error)"
        }
    }

    func testCodexSignsInWithACodeAndSurvivesARestart() async throws {
        let http = Fake(posts: [
            .success("{'device_auth_id':'d1','user_code':'ABCD-EFGH','interval':'5','expires_at':'2026-12-28T12:15:00.5+00:00'}"),
            .failure(Fail("forbidden")), .failure(Fail("http_404")), .success("{'authorization_code':'c1','code_verifier':'v1'}"),
            .success("{'access_token':'\(jwt("{'https://api.openai.com/auth':{'chatgpt_account_id':'acc'}}"))','refresh_token':'r1',"
                + "'expires_in':3600,'id_token':'\(jwt("{'email':'me@example.com'}"))'}")])
        let started = try await SignIn.start(.codex, http: http, now: now)
        let p = try JSONDecoder().decode(SignIn.Pending.self, from: JSONEncoder().encode(started))
        XCTAssertEqual(p.code, "ABCD-EFGH")
        XCTAssertEqual(p.interval, 5)
        for _ in 0..<2 {
            let waiting = try await SignIn.poll(p, http: http, now: now)
            XCTAssertNil(waiting)
        }
        let answer = try await SignIn.poll(p, http: http, now: now)
        XCTAssertEqual(answer, .account(Account(workspace: "acc", email: "me@example.com",
                                                access: jwt("{'https://api.openai.com/auth':{'chatgpt_account_id':'acc'}}"),
                                                refresh: "r1", expires: now.addingTimeInterval(3600))))
        let late = await code { _ = try await SignIn.poll(p, http: http, now: self.now.addingTimeInterval(16 * 60)) }
        XCTAssertEqual(late, "sign_in_timeout")
    }

    func testOpenDesignSignInYieldsAKeyAndOnlyOpensItsOwnPage() async throws {
        func start(_ page: String) -> Result<String, Fail> {
            .success("{'deviceId':'d','userCode':'ABC123','deviceSecret':'s','expiresAt':'2026-12-28T12:15:00Z','pollIntervalSeconds':2,'activationUrl':'\(page)'}")
        }
        let http = Fake(posts: [start("https://open-design.ai/cloud/cli/activate?deviceId=d"),
            .success("{'status':'pending','controlKey':null}"), .success("{'status':'approved','controlKey':'vela_ctrl_1'}"),
            .success("{'status':'denied','controlKey':null}"), start("https://open-design.ai.evil.example/")])
        let p = try await SignIn.start(.openDesign, http: http, now: now)
        let first = try await SignIn.poll(p, http: http, now: now), second = try await SignIn.poll(p, http: http, now: now)
        XCTAssertNil(first)
        XCTAssertEqual(second, .key("vela_ctrl_1"))
        let refused = await code { _ = try await SignIn.poll(p, http: http, now: self.now) }
        XCTAssertEqual(refused, "sign_in_refused")
        let elsewhere = await code { _ = try await SignIn.start(.openDesign, http: http, now: self.now) }
        XCTAssertEqual(elsewhere, "bad_payload")
    }

    private func account(_ id: String, _ access: String, _ lasts: TimeInterval) -> Account {
        Account(workspace: id, email: id + "@example.com", access: access, refresh: "r-" + id, expires: now.addingTimeInterval(lasts))
    }

    private let usage = "https://chatgpt.com/backend-api/wham/usage"

    func testCodexReadsBothWindowsAndRenewsOnlyWhenDue() async {
        func body(_ pct: Int) -> Result<String, Fail> {
            .success("{'plan_type':'plus','rate_limit':{'primary_window':{'used_percent':\(pct),'limit_window_seconds':18000,'reset_at':1798470000},"
                + "'secondary_window':{'used_percent':40,'limit_window_seconds':604800,'reset_after_seconds':3600}}}")
        }
        let http = Fake([(usage, "a1", body(10)), (usage, "new", body(70))],
                        posts: [.success("{'access_token':'new','refresh_token':'r9','expires_in':100}")])
        let kept = Kept()
        let rec = await Codex.probe([account("one", "a1", 3600), account("two", "old", 1)], http: http, now: now) { await kept.add($0) }
        XCTAssertTrue(rec.ok)
        XCTAssertEqual(rec.plan, "Plus")
        XCTAssertEqual(pct(rec, "weekly"), 40)
        XCTAssertEqual(pct(rec, "session"), 40)
        XCTAssertEqual(pct(rec, "special"), 70)
        XCTAssertEqual(rec.window("weekly")?.resetsAt, "2026-12-28T13:00:00Z")
        XCTAssertEqual(Detail.sections(rec, now: now)[1].lines[1].label, "2  Plus  two@example.com")
        let renewed = await kept.accounts
        XCTAssertEqual(renewed, [Account(workspace: "two", email: "two@example.com", access: "new", refresh: "r9",
                                         expires: now.addingTimeInterval(100))])
    }

    func testCodexTellsAnEndedSignInFromABadConnection() async {
        for (answer, reason) in [("http_400", "login_expired"), ("network", "network")] {
            let http = Fake([(usage, "a1", .failure(Fail("no_auth")))], posts: [.failure(Fail(answer))])
            let rec = await Codex.probe([account("one", "a1", 3600)], http: http, now: now) { _ in }
            XCTAssertEqual(rec.reason, reason)
        }
    }

    func testFormsAreEncoded() {
        let body = Request.post("https://example.com", .form([("a", "1"), ("refresh_token", "a+b&c é")])).payload!
        XCTAssertEqual(String(decoding: body.data, as: UTF8.self), "a=1&refresh_token=a%2Bb%26c%20%C3%A9")
        XCTAssertEqual(body.type, "application/x-www-form-urlencoded")
    }
}
