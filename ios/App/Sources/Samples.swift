#if DEBUG
import Foundation
import UsageCore

/// Stand-ins for the providers, for the UI tests and for screenshots. Not part of a release build.
enum Samples {
    /// `-samples seven` shows seven providers; `-samples none` starts empty. Both answer without a network.
    /// `-samples keep` answers the same way, and keeps keys in the real Keychain.
    @MainActor static func model() -> Model? {
        guard let kind = UserDefaults.standard.string(forKey: "samples") else { return nil }
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("samples")
        if kind == "keep" { return Model(http: Answers(), vault: Keychain(service: "samples"), folder: folder) }
        try? FileManager.default.removeItem(at: folder)
        _ = Keychain(service: "samples").write("keys.opencode-go", nil)
        let vault = Memory()
        if kind == "seven" {
            for p in Provider.keyed { _ = vault.save(["sample-key-1"], "keys." + p.rawValue) }
            _ = vault.save(["sample-key-1", "sample-key-2"], "keys.opencode-go")
            _ = vault.save([account("sample@example.com", "plus"), account("second@example.com", "team")], "codex")
        }
        return Model(http: Answers(), vault: vault, folder: folder)
    }

    private static func account(_ email: String, _ access: String) -> Account {
        Account(workspace: access, email: email, access: access, refresh: "r", expires: .distantFuture)
    }

    private final class Memory: Vault {
        private var items: [String: Data] = [:]
        func read(_ name: String) -> Data? { items[name] }
        func write(_ name: String, _ data: Data?) -> Bool {
            items[name] = data
            return true
        }
    }

    private actor Answers: Http {
        private var polls = 0

        func send(_ request: Request) async throws -> JSON {
            try? await Task.sleep(nanoseconds: 300_000_000)
            let second = request.headers["Authorization"]?.hasSuffix("2") == true || request.headers["Authorization"]?.hasSuffix("team") == true
            guard let text = try answer(request.url, second), let json = JSON(object: Data(text.utf8)) else { throw Fail("http_404") }
            return json
        }

        private func at(_ hours: Double) -> String { Fmt.iso(Date().addingTimeInterval(hours * 3600 + 30)) }

        private func answer(_ url: String, _ second: Bool) throws -> String? {
            func has(_ part: String) -> Bool { url.contains(part) }
            if has("wham/usage") {
                return """
                {"plan_type": "\(second ? "team" : "plus")", "rate_limit": {
                  "primary_window": {"used_percent": \(second ? 12 : 62), "limit_window_seconds": 18000, "reset_after_seconds": 8000},
                  "secondary_window": {"used_percent": \(second ? 20 : 48), "limit_window_seconds": 604800, "reset_after_seconds": 300000}}}
                """
            }
            if has("opencode.ai") {
                return """
                {"usage": {"rolling": {"percent": \(second ? 5 : 35), "resetsAt": "\(at(3))"},
                  "weekly": {"percent": \(second ? 81 : 40), "resetsAt": "\(at(60))"}, "monthly": {"percent": 22, "resetsAt": "\(at(400))"}}}
                """
            }
            if has("minimax") {
                return """
                {"base_resp": {"status_code": 0}, "model_remains": [{"model_name": "general",
                  "current_interval_remaining_percent": 3, "end_time": \(Date().timeIntervalSince1970 + 4000),
                  "current_weekly_remaining_percent": 45, "weekly_end_time": \(Date().timeIntervalSince1970 + 200000)}]}
                """
            }
            if has("stencil.so") { throw Fail("no_auth") }
            if has("budget") { return #"{"api_budget": {"usage_percentage": 42.5, "initial_budget": 300}, "vibe_budget": {"usage_percentage": 9, "included": true}}"# }
            if has("subscription") { return #"{"plan_name": "Pro"}"# }
            if has("preflight") {
                return #"{"balanceUsd": "4.00", "codingPlan": {"tier": "go", "windows": [{"durationSeconds": 604800, "usedCredits": "30", "limitCredits": "100"}, {"durationSeconds": 18000, "usedCredits": "70", "limitCredits": "100"}]}}"#
            }
            if has("workspaces") { return #"{"items": [{"workspaceId": "w", "memberStatus": "active", "lifecycleState": "active", "workspaceType": "personal"}]}"# }
            if has("credits") { return #"{"balance": 18.4, "total_used": 31.6, "token_pass": {"granted": 20, "remaining": 13, "window": {"limit": 4, "used": 1}}}"# }
            if has("report?") { return #"{"results": [{"model": "openai/gpt-5.5", "total_cost": 21.2, "request_count": 312, "input_tokens": 4100000}, {"model": "zai/glm-5.1", "total_cost": 10.4, "request_count": 97, "input_tokens": 920000}]}"# }
            if has("usercode") { return #"{"device_auth_id": "d", "user_code": "ABCD-EFGH", "interval": 2}"# }
            if has("deviceauth/token") {
                polls += 1
                if polls < 3 { throw Fail("forbidden") }
                return #"{"authorization_code": "c", "code_verifier": "v"}"#
            }
            if has("oauth/token") {
                // {"email":"sample@example.com","https://api.openai.com/auth":{"chatgpt_account_id":"w"}}
                let claims = "eyJlbWFpbCI6InNhbXBsZUBleGFtcGxlLmNvbSIsImh0dHBzOi8vYXBpLm9wZW5haS5jb20vYXV0aCI6eyJjaGF0Z3B0X2FjY291bnRfaWQiOiJ3In19"
                return #"{"access_token": "plus", "refresh_token": "r", "expires_in": 3600, "id_token": "h.\#(claims).s"}"#
            }
            return nil
        }
    }
}
#endif
