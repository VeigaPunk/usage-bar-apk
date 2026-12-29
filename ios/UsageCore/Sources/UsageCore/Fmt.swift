import Foundation

/// Number and time wording, the same as in the Android app and the Omarchy bar.
public enum Fmt {
    public static let none = "—"

    public static func clamp(_ v: Double) -> Double { max(0, min(100, v)) }

    /// Whole percent, never a false 0% or 100% at the edges.
    public static func pct(_ value: Double?) -> String {
        guard let value else { return none }
        let v = clamp(value)
        if v > 0 && v < 1 { return "<1%" }
        if v > 99 && v < 100 { return "99%" }
        return "\(Int(v + 0.5))%"
    }

    /// Countdown to a reset: `2d 14h`, `3d`, `2h 13m`, `45m`, `now`, or empty.
    public static func resetIn(_ iso: String?, now: Date) -> String {
        guard let at = date(iso) else { return "" }
        let left = at.timeIntervalSince(now)
        if left <= 0 { return "now" }
        let minutes = Int(left / 60), hours = minutes / 60, days = hours / 24
        if days > 0 { return hours % 24 > 0 ? "\(days)d \(hours % 24)h" : "\(days)d" }
        if hours > 0 { return minutes % 60 > 0 ? "\(hours)h \(minutes % 60)m" : "\(hours)h" }
        return "\(max(1, minutes))m"
    }

    public static func resetPhrase(_ iso: String?, now: Date) -> String {
        let left = resetIn(iso, now: now)
        if left.isEmpty { return "" }
        return left == "now" ? "resets now" : "resets in " + left
    }

    public static func age(_ interval: TimeInterval) -> String {
        let seconds = Int(max(0, interval))
        if seconds < 60 { return "just now" }
        if seconds < 3600 { return "\(seconds / 60)m ago" }
        if seconds < 86400 { return "\(seconds / 3600)h ago" }
        return "\(seconds / 86400)d ago"
    }

    private static func fixed(_ v: Double, _ digits: Int) -> String {
        String(format: "%.\(digits)f", locale: Locale(identifier: "en_US_POSIX"), v)
    }

    public static func usd(_ v: Double) -> String {
        let amount = fixed(abs(v), 2)
        return (v < 0 && amount != "0.00" ? "-$" : "$") + amount
    }

    /// Compact dollars: whole from $10 up.
    public static func usdShort(_ v: Double) -> String {
        abs(v) >= 10 ? (v < 0 ? "-$" : "$") + fixed(abs(v), 0) : usd(v)
    }

    public static func tokens(_ n: Double) -> String {
        if n >= 1e9 { return fixed(n / 1e9, 1) + "B" }
        if n >= 1e6 { return fixed(n / 1e6, 1) + "M" }
        if n >= 1e3 { return fixed(n / 1e3, 1) + "K" }
        return fixed(n.rounded(.down), 0)
    }

    /// Reads an ISO 8601 time with or without fractional seconds. One without an offset is taken as UTC.
    public static func date(_ iso: String?) -> Date? {
        guard let iso else { return nil }
        let pattern = #"^(\d{4}-\d\d-\d\d)[T ](\d\d:\d\d)(:\d\d)?(\.\d{1,9})?(Z|z|[+-]\d\d:\d\d)?$"#
        guard let match = try? NSRegularExpression(pattern: pattern)
            .firstMatch(in: iso, range: NSRange(iso.startIndex..., in: iso)) else { return nil }
        func part(_ i: Int) -> String? { Range(match.range(at: i), in: iso).map { String(iso[$0]) } }
        guard let day = part(1), let time = part(2) else { return nil }
        let whole = day + "T" + time + (part(3) ?? ":00") + (part(5)?.uppercased() ?? "Z")
        guard let base = ISO8601DateFormatter().date(from: whole) else { return nil }
        return base.addingTimeInterval(part(4).flatMap { Double("0" + $0) } ?? 0)
    }

    public static func iso(_ date: Date) -> String {
        ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: date.timeIntervalSince1970.rounded(.down)))
    }

    /// Why a reading is missing or partial, in plain words.
    public static func reason(_ code: String?) -> String {
        guard let code, !code.isEmpty else { return "" }
        switch code {
        case "partial_usage": return "Some accounts did not report"
        case "budget_exhausted": return "Budget exhausted"
        case "no_used_pct": return "The provider sent no usage numbers"
        case "no_auth": return "Key rejected"
        case "forbidden": return "This key has no access to usage"
        case "login_expired": return "Sign-in expired, sign in again"
        case "sign_in_timeout": return "The code ran out of time"
        case "sign_in_refused": return "The provider refused the sign-in"
        case "no_plan": return "This key has no active plan"
        case "network": return "No connection"
        case "timeout": return "The provider did not answer in time"
        case "bad_payload": return "The provider sent an unexpected answer"
        case "no_credits": return "No credits left"
        case "no_workspace": return "No active workspace"
        default:
            return code.hasPrefix("http_") ? "Provider error " + code.dropFirst(5) : code.replacingOccurrences(of: "_", with: " ")
        }
    }
}
