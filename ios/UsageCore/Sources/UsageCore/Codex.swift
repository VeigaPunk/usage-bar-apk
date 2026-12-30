import Foundation

/// A ChatGPT account signed in on this phone.
public struct Account: Codable, Equatable, Sendable, Identifiable {
    public var workspace: String
    public var email: String
    public var access: String
    public var refresh: String
    public var expires: Date

    public init(workspace: String, email: String, access: String, refresh: String, expires: Date) {
        self.workspace = workspace
        self.email = email
        self.access = access
        self.refresh = refresh
        self.expires = expires
    }

    /// One email can hold several workspaces, and one workspace several people.
    public var id: String { workspace + " " + email }
}

/// The Codex limits OpenAI reports for each signed-in account.
public enum Codex {
    /// The Codex CLI's public client id: the one OpenAI's device sign-in and usage page answer to.
    static let client = "app_EMoamEEZ73f0CkXaXp7hrann"
    private static let token = "https://auth.openai.com/oauth/token"
    private static let early: TimeInterval = 5 * 60

    static func exchange(code: String, verifier: String, http: Http, now: Date) async throws -> Account {
        let r = try await http.send(.post(token, .form([
            ("grant_type", "authorization_code"), ("client_id", client), ("code", code), ("code_verifier", verifier),
            ("redirect_uri", "https://auth.openai.com/deviceauth/callback")])))
        return try account(nil, r, now)
    }

    private static func account(_ old: Account?, _ r: JSON, _ now: Date) throws -> Account {
        let access = r["access_token"].str, claims = "https://api.openai.com/auth"
        let refresh = first(r["refresh_token"].str, old?.refresh)
        let mine = payload(access), id = payload(r["id_token"].str)
        let workspace = first(mine[claims]["chatgpt_account_id"].str, id[claims]["chatgpt_account_id"].str, old?.workspace)
        if access.isEmpty || refresh.isEmpty || workspace.isEmpty { throw Fail("bad_payload") }
        return Account(workspace: workspace,
                       email: first(id["email"].str, mine["https://api.openai.com/profile"]["email"].str, old?.email),
                       access: access, refresh: refresh, expires: now.addingTimeInterval(r["expires_in"].num ?? 3600))
    }

    private static func first(_ values: String?...) -> String { values.compactMap { $0 }.first { !$0.isEmpty } ?? "" }

    /// Read for display and routing only; OpenAI checks the signature on its side.
    private static func payload(_ jwt: String) -> JSON {
        let parts = jwt.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3 else { return .null }
        var body = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while body.count % 4 != 0 { body += "=" }
        return Data(base64Encoded: body).flatMap(JSON.init(object:)) ?? .null
    }

    /// - Parameter keep: stores a renewed account at once, because OpenAI accepts each refresh token only one time.
    public static func probe(_ accounts: [Account], http: Http, now: Date, keep: @Sendable (Account) async -> Void) async -> Record {
        var rows: [Row] = []
        for (i, account) in accounts.enumerated() {
            if Task.isCancelled { break }
            var row: Row
            do {
                row = try await read(account, http, now, keep)
                if row.pct == nil { row = Row(error: "no_used_pct") }
            } catch {
                row = Row(error: Fail.from(error).code)
            }
            row.fetchedAt = now
            row.slot = i + 1
            rows.append(row)
        }
        return .fold(.codex, rows)
    }

    private static func renew(_ old: Account, _ http: Http, _ now: Date, _ keep: @Sendable (Account) async -> Void) async throws -> Account {
        try Task.checkCancellation()
        do {
            let r = try await http.send(.post(token, .form([
                ("grant_type", "refresh_token"), ("client_id", client), ("refresh_token", old.refresh)])))
            let next = try account(old, r, now)
            await keep(next)
            return next
        } catch let e as Fail where e.code == "http_400" || e.code == "no_auth" {
            throw Fail("login_expired")
        }
    }

    private static func read(_ saved: Account, _ http: Http, _ now: Date, _ keep: @Sendable (Account) async -> Void) async throws -> Row {
        var account = saved
        let renewed = account.expires.timeIntervalSince(now) < early
        if renewed { account = try await renew(account, http, now, keep) }
        var body: JSON
        do {
            body = try await usage(account, http)
        } catch let e as Fail where e.code == "no_auth" {
            if renewed { throw Fail("login_expired") }
            account = try await renew(account, http, now, keep)
            body = try await usage(account, http)
        }
        var row = Row()
        row.account = account.email
        row.plan = Direct.capitalized(body["plan_type"].str)
        for w in [body["rate_limit"]["primary_window"], body["rate_limit"]["secondary_window"]] {
            guard let pct = w["used_percent"].num else { continue }
            let s = w["limit_window_seconds"].num ?? 604_800
            let days = Int((s / 86400).rounded()), hours = max(1, Int((s / 3600).rounded()))
            let kind = hours == 5 ? "session" : days == 7 ? "weekly" : (28...31).contains(days) ? "monthly" : "window-\(Int(s))"
            let label = s >= 86400 ? "\(days) \(days == 1 ? "day" : "days")" : "\(hours) Hour"
            row.put(kind, kind == "monthly" ? "Monthly" : label, pct, reset(w, now))
        }
        // Seats billed in credits have a spending cap in place of windows.
        let cap = body["spend_control"]["individual_limit"]
        var spent = cap["used_percent"].num
        if let used = cap["used"].num, let limit = cap["limit"].num, limit > 0 { spent = 100 * used / limit }
        row.put("monthly", "Spend cap", spent, reset(cap, now))
        return row
    }

    private static func usage(_ account: Account, _ http: Http) async throws -> JSON {
        try await http.send(.get("https://chatgpt.com/backend-api/wham/usage", key: account.access,
                                 ["ChatGPT-Account-Id": account.workspace]))
    }

    private static func reset(_ w: JSON, _ now: Date) -> String? {
        if let at = w["reset_at"].num, at > 0 { return Direct.epoch(at) }
        return w["reset_after_seconds"].num.map { Fmt.iso(now.addingTimeInterval($0)) }
    }
}
