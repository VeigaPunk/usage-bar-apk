import Foundation

/// A provider in full, as lines of text and meters.
public enum Detail {
    public struct Line: Equatable, Sendable {
        public let label, value, note: String
        /// Set when the line has a meter.
        public var pct: Double?
    }

    public struct Section: Equatable, Sendable {
        public let title: String
        public var lines: [Line] = []
        public var footer = ""
    }

    /// What is wrong, in words; empty when nothing is.
    public static func alert(_ rec: Record) -> String {
        let reason: String
        if rec.provider == .mistral && rec.reason == "budget_exhausted" {
            if let vibe = rec.window("vibe-monthly")?.pct, vibe < 100 {
                reason = "API budget is spent. Vibe still works, with \(Fmt.pct(vibe)) of its allowance used."
            } else {
                reason = "Budget is spent. Mistral is refusing requests."
            }
        } else {
            reason = Fmt.reason(rec.reason)
        }
        let last = Fmt.reason(rec.lastError)
        if last.isEmpty { return reason }
        if reason.isEmpty { return "Last refresh failed: " + last }
        return (reason.hasSuffix(".") ? reason + " " : reason + ". ") + "Last refresh failed: " + last
    }

    public static func sections(_ rec: Record, now: Date) -> [Section] {
        var out: [Section] = []
        let limits = shown(rec).map { line($0, rec.reports, now) }
        if !limits.isEmpty { out.append(Section(title: "", lines: limits)) }
        if rec.rows.count > 1 || rec.rows.contains(where: { $0.error != nil }) {
            out.append(Section(title: "Accounts", lines: rec.rows.map { account($0, now) }))
        }
        if let gateway = rec.gateway { out.append(section(gateway)) }
        return out
    }

    /// With a single account, "hottest account" only repeats a window already listed.
    static func shown(_ rec: Record) -> [Window] { rec.windows.filter { $0.kind != "special" || rec.rows.count > 1 } }

    /// The count of accounts repeats the header unless a window has fewer reports.
    static func label(_ w: Window, _ reports: Int) -> String {
        let label = Direct.capitalized(w.label.isEmpty ? w.kind : w.label)
        return w.accounts > 1 && w.accounts != reports ? "\(w.accounts)-account \(label)" : label
    }

    private static func line(_ w: Window, _ reports: Int, _ now: Date) -> Line {
        let label = label(w, reports), reset = Fmt.resetPhrase(w.resetsAt, now: now)
        guard let pct = w.pct else {
            return Line(label: label, value: (w.remainingUSD ?? w.spentUSD).map(Fmt.usd) ?? Fmt.none, note: reset)
        }
        var note: [String] = []
        if let left = w.remainingUSD { note.append(Fmt.usd(left) + " left") }
        if let spent = w.spentUSD {
            note.append(w.budgetUSD.map { Fmt.usd(spent) + " of " + Fmt.usd($0) } ?? Fmt.usd(spent) + " spent")
        } else if let budget = w.budgetUSD {
            note.append(Fmt.usd(budget) + " budget")
        }
        if !reset.isEmpty { note.append(reset) }
        return Line(label: label, value: Fmt.pct(pct), note: note.joined(separator: " · "), pct: pct)
    }

    private static func account(_ row: Row, _ now: Date) -> Line {
        if let error = row.error { return Line(label: "\(row.slot)", value: Fmt.none, note: Fmt.reason(error)) }
        // An email is how the person knows the account; an opaque id is only told apart by its start.
        let who = row.account.contains("@") ? row.account : String(row.account.prefix(8))
        var note: [String] = []
        if let label = row.top?.label { note.append(label) }
        if let wallet = row.remainingUSD, row.pct != nil { note.append(Fmt.usd(wallet) + " wallet") }
        let reset = Fmt.resetPhrase(row.top?.resetsAt, now: now)
        if !reset.isEmpty { note.append(reset) }
        return Line(label: ["\(row.slot)", row.plan, who].filter { !$0.isEmpty }.joined(separator: "  "),
                    value: row.pct == nil ? row.remainingUSD.map(Fmt.usd) ?? Fmt.none : Fmt.pct(row.pct),
                    note: note.joined(separator: " · "), pct: row.pct)
    }

    private static func section(_ g: Gateway) -> Section {
        var s = Section(title: "AI Gateway")
        if let used = g.usedUSD { s.lines.append(Line(label: "Used so far", value: Fmt.usd(used), note: "")) }
        for m in g.models.prefix(6) {
            s.lines.append(Line(label: m.name, value: Fmt.usd(m.usd),
                                note: count(Int(m.requests), "request", "requests") + " · " + tokens(m.tokens)))
        }
        if g.models.count > 6 {
            s.footer = count(g.models.count - 6, "more model", "more models")
        } else if g.models.isEmpty {
            s.footer = "Spend per model: " + (g.error == nil ? "none this month" : Fmt.reason(g.error))
        }
        return s
    }

    private static func count(_ n: Int, _ one: String, _ many: String) -> String {
        "\(n) \(n == 1 ? one : many)"
    }

    private static func tokens(_ n: Double) -> String {
        Fmt.tokens(n) + (n == 1 ? " token" : " tokens")
    }
}
