import Foundation

/// Providers whose own usage endpoint answers a plain key, asked straight from the phone.
public enum Direct {
    /// - Parameter installID: a random id, sent only to the provider that asks for a stable client id.
    public static func probe(_ provider: Provider, keys: [String], http: Http, installID: String, now: Date) async -> Record {
        do {
            switch provider {
            case .mistral: return try await mistral(keys, http)
            case .vercel: return try await vercel(keys.first ?? "", http, now)
            default: break
            }
        } catch {
            return .failed(provider, Fail.from(error).code)
        }
        var rows: [Row] = []
        for (i, key) in keys.enumerated() {
            if Task.isCancelled { break }
            var row = Row()
            do {
                switch provider {
                case .opencode: row = try await opencode(key, http, installID)
                case .minimax: row = try await minimax(key, http)
                case .ompPass: row = try await ompPass(key, http)
                default: row = try await openDesign(key, http)
                }
                if row.pct == nil && row.remainingUSD == nil { row = Row(error: "no_used_pct") }
            } catch {
                row = Row(error: Fail.from(error).code)
            }
            row.fetchedAt = now
            row.slot = i + 1
            rows.append(row)
        }
        return .fold(provider, rows)
    }

    private static func opencode(_ key: String, _ http: Http, _ installID: String) async throws -> Row {
        let usage = try await http.send(.get("https://opencode.ai/zen/go/v1/usage", key: key, ["x-opencode-session": installID]))["usage"]
        guard usage.isObject else { throw Fail("bad_payload") }
        var row = Row()
        for (from, kind, label) in [("rolling", "session", "5 Hour"), ("weekly", "weekly", "Weekly"), ("monthly", "monthly", "Monthly")] {
            row.put(kind, label, usage[from]["percent"].num, usage[from]["resetsAt"].str)
        }
        return row
    }

    private static func minimax(_ key: String, _ http: Http) async throws -> Row {
        let body = try await http.send(.get("https://api.minimax.io/v1/token_plan/remains", key: key))
        // MiniMax answers HTTP 200 even for a rejected key.
        guard let code = body["base_resp"]["status_code"].num else { throw Fail("bad_payload") }
        if code != 0 { throw Fail(code == 1004 || code == 2049 ? "no_auth" : "http_\(Int(code))") }
        var row = Row()
        for b in body["model_remains"].objects where b["model_name"].str == "general" {
            let short = b["current_interval_status"].num, week = b["current_weekly_status"].num
            if short == 3 && week == 3 && b["current_interval_total_count"].num == 0 && b["current_weekly_total_count"].num == 0 {
                throw Fail("no_plan")
            }
            // Status 2 means exhausted, whatever percentage came with it.
            func used(_ field: String, _ status: Double?) -> Double? { status == 2 ? 100 : b[field].num.map { 100 - $0 } }
            row.put("weekly", "7 Day", used("current_weekly_remaining_percent", week), epoch(b["weekly_end_time"].num))
            var label = "5 Hour"
            if let from = b["start_time"].num, let to = b["end_time"].num {
                let hours = (seconds(to) - seconds(from)) / 3600
                if hours >= 1 && hours == hours.rounded() { label = "\(Int(hours)) Hour" }
            }
            row.put("session", label, used("current_interval_remaining_percent", short), epoch(b["end_time"].num))
        }
        return row
    }

    private static func ompPass(_ key: String, _ http: Http) async throws -> Row {
        let body = try await http.send(.get("https://cloud.stencil.so/v1/usage", key: key))
        var row = Row()
        if body["plan"]["status"].str != "none" { row.plan = body["plan"]["name"].str }
        guard body["windows"].isObject else { throw Fail("no_plan") }
        for (from, kind, label) in [("weekly7d", "weekly", "Weekly"), ("rolling5h", "session", "5 Hour")] {
            let w = body["windows"][from], at = w["resetsAt"]
            row.put(kind, label, w["usedFraction"].num.map { $0 * 100 }, at.num != nil ? epoch(at.num) : at.str)
        }
        return row
    }

    private static func openDesign(_ key: String, _ http: Http) async throws -> Row {
        let api = "https://amr-api.open-design.ai/api/v1/workspaces"
        let mine = try await http.send(.get(api, key: key))["items"].objects
            .filter { $0["memberStatus"].str == "active" && $0["lifecycleState"].str == "active" }
        let best = mine.first { $0["workspaceType"].str == "personal" } ?? mine.first
        guard let ws = best?["workspaceId"].str, !ws.isEmpty else { throw Fail("no_workspace") }
        var body = try await http.send(.get("\(api)/\(Request.encode(ws))/billing/preflight", key: key, ["x-vela-workspace-id": ws]))
        if body["preflight"].isObject { body = body["preflight"] }
        let plan = body["codingPlan"]
        guard plan.isObject else { throw Fail("bad_payload") }
        var row = Row()
        let tier = plan["tier"].str.lowercased()
        if tier != "unknown" { row.plan = capitalized(tier) }
        for w in plan["windows"].objects {
            guard let used = digits(w["usedCredits"].str), let cap = digits(w["limitCredits"].str), cap > 0,
                  let length = w["durationSeconds"].num, length >= 1, length < 1e12 else { continue }
            let s = Int(length)
            let span = s % 86400 == 0 ? "\(s / 86400)d" : s % 3600 == 0 ? "\(s / 3600)h" : "\(max(1, s / 60))m"
            let kind = s == 18000 ? "session" : s == 604800 ? "weekly" : "window-\(s)"
            row.put(kind, s == 18000 ? "5 Hour" : s == 604800 ? "Weekly" : span, 100 * used / cap, w["resetsAt"].str)
        }
        row.remainingUSD = body["balanceUsd"].num.map { max(0, $0) }
        return row
    }

    /// Budgets belong to the organization, so the first key that may read them speaks for all.
    private static func mistral(_ keys: [String], _ http: Http) async throws -> Record {
        let base = "https://api.mistral.ai/v1/billing/"
        var last = Fail("no_auth")
        for key in keys {
            try Task.checkCancellation()
            do {
                let budget = try await http.send(.get(base + "budget", key: key))
                // The plan name is decoration: without it the budgets still count.
                let plan = try? await http.send(.get(base + "subscription", key: key))["plan_name"].str
                let windows = [mistralWindow("monthly", "API budget", budget["api_budget"]),
                               mistralWindow("vibe-monthly", "Vibe allowance", budget["vibe_budget"])].compactMap { $0 }
                if windows.isEmpty { throw Fail("no_used_pct") }
                var rec = Record(.mistral, plan: plan ?? "", windows: windows)
                if let api = rec.window("monthly")?.pct, api >= 100 { rec.reason = "budget_exhausted" }
                return rec
            } catch {
                last = Fail.from(error)
            }
        }
        throw last
    }

    private static func mistralWindow(_ kind: String, _ label: String, _ b: JSON) -> Window? {
        guard let pct = b["usage_percentage"].num else { return nil }
        // `included` says whether the plan has the allowance; older answers only give its amount.
        let amount = b["initial_budget"].num
        let has = b.has("included") ? b["included"] == .bool(true) : amount == nil || amount! > 0
        if !has && pct == 0 { return nil }
        let dollars = ["", "USD"].contains(b["currency"].str)
        return Window(kind: kind, label: label, pct: pct, resetsAt: b["reset_at"].str,
                      budgetUSD: dollars && (amount ?? 0) > 0 ? amount : nil)
    }

    private static func vercel(_ key: String, _ http: Http, _ now: Date) async throws -> Record {
        let base = "https://ai-gateway.vercel.sh/v1/"
        let credits = try await http.send(.get(base + "credits", key: key)), pass = credits["token_pass"], five = pass["window"]
        var windows: [Window] = []
        func capped(_ kind: String, _ label: String, _ used: Double?, _ limit: Double?, _ reset: String) {
            guard let used, let limit, limit > 0 else { return }
            windows.append(Window(kind: kind, label: label, pct: 100 * used / limit, resetsAt: reset, spentUSD: used, budgetUSD: limit))
        }
        capped("token-pass-5h", "Token Pass 5-hour", five["used"].num, five["limit"].num, five["resets_at"].str)
        if let granted = pass["granted"].num, let left = pass["remaining"].num {
            capped("token-pass", "Token Pass month", max(0, granted - left), granted, pass["resets_at"].str)
        }
        if let balance = credits["balance"].num {
            windows.append(Window(kind: "gateway-credit", label: "AI Gateway credit", remainingUSD: balance))
        }
        if windows.isEmpty { throw Fail("no_used_pct") }
        var gateway = Gateway(usedUSD: credits["total_used"].num)
        let today = String(Fmt.iso(now).prefix(10))
        do {
            let report = try await http.send(.get("\(base)report?start_date=\(today.prefix(8))01&end_date=\(today)&group_by=model", key: key))
            gateway.models = report["results"].objects.filter { !$0["model"].str.isEmpty }.map {
                Gateway.Model(name: $0["model"].str, usd: $0["total_cost"].num ?? 0, requests: $0["request_count"].num ?? 0,
                              tokens: ($0["input_tokens"].num ?? 0) + ($0["output_tokens"].num ?? 0))
            }.sorted { $0.usd > $1.usd }
        } catch {
            gateway.error = Fail.from(error).code
        }
        return Record(.vercel, windows: windows, gateway: gateway)
    }

    private static func digits(_ s: String) -> Double? {
        (1...18).contains(s.count) && s.allSatisfy { "0"..."9" ~= $0 } ? Double(s) : nil
    }

    static func capitalized(_ s: String) -> String { s.prefix(1).uppercased() + s.dropFirst() }

    /// Providers give Unix times in seconds or in milliseconds.
    private static func seconds(_ t: Double) -> Double { t < 1e12 ? t : t / 1000 }

    static func epoch(_ t: Double?) -> String? {
        guard let t, t > 0, seconds(t) < 1e11 else { return nil }
        return Fmt.iso(Date(timeIntervalSince1970: seconds(t)))
    }
}
