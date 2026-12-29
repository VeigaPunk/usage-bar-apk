import Foundation

/// Signing in on this phone: the provider shows a page, the person approves there,
/// and the app collects the result. No password ever passes through the app.
public enum SignIn {
    private static let device = "https://auth.openai.com/api/accounts/deviceauth/"
    private static let openDesign = "https://amr-api.open-design.ai/api/v1/cli/device-authorizations"

    /// What the person has to approve, and what the app needs to pick up the answer.
    public struct Pending: Codable, Equatable, Sendable {
        public let provider: Provider
        public let url: URL
        public let code: String
        public let device: String
        let secret: String
        public let interval: TimeInterval
        public let expires: Date

        /// OpenAI's page asks for the code; OpenDesign's link already carries it.
        public var typeCode: Bool { provider == .codex }
    }

    public enum Answer: Equatable, Sendable {
        case account(Account)
        case key(String)
    }

    public static func start(_ provider: Provider, http: Http, now: Date) async throws -> Pending {
        let codex = provider == .codex
        let r = try await http.send(codex ? .post(device + "usercode", .json(["client_id": Codex.client]))
            : .post(openDesign, .json(["host": "Usage Bar (iOS)", "profile": "prod", "cliVersion": "usage-bar-0.3.0"])))
        let page = codex ? "https://auth.openai.com/codex/device" : try need(r, "activationUrl")
        guard let url = URL(string: page), url.scheme == "https",
              codex || url.host == "open-design.ai" else { throw Fail("bad_payload") }
        let wait = r[codex ? "interval" : "pollIntervalSeconds"].num ?? 5
        return Pending(provider: provider, url: url, code: try need(r, codex ? "user_code" : "userCode"),
                       device: try need(r, codex ? "device_auth_id" : "deviceId"), secret: codex ? "" : try need(r, "deviceSecret"),
                       interval: max(2, min(30, wait)),
                       expires: Fmt.date(r[codex ? "expires_at" : "expiresAt"].str) ?? now.addingTimeInterval(15 * 60))
    }

    /// Asks once whether the person has approved. Nil means not yet.
    public static func poll(_ p: Pending, http: Http, now: Date) async throws -> Answer? {
        if now >= p.expires { throw Fail("sign_in_timeout") }
        if p.provider == .codex {
            let r: JSON
            do {
                r = try await http.send(.post(device + "token", .json(["device_auth_id": p.device, "user_code": p.code])))
            } catch let e as Fail where e.code == "forbidden" || e.code == "http_404" {
                return nil
            }
            return .account(try await Codex.exchange(code: need(r, "authorization_code"), verifier: need(r, "code_verifier"),
                                                     http: http, now: now))
        }
        let r = try await http.send(.post("\(openDesign)/\(Request.encode(p.device))/token", .json(["deviceSecret": p.secret])))
        if !r["controlKey"].str.isEmpty { return .key(r["controlKey"].str) }
        if r["status"].str == "pending" { return nil }
        throw Fail("sign_in_refused")
    }

    /// A dropped connection while waiting is not the end of a sign-in.
    public static func retries(_ code: String) -> Bool {
        ["network", "timeout", "http_429"].contains(code) || code.hasPrefix("http_5")
    }

    private static func need(_ r: JSON, _ key: String) throws -> String {
        let v = r[key].str
        if v.isEmpty { throw Fail("bad_payload") }
        return v
    }
}
