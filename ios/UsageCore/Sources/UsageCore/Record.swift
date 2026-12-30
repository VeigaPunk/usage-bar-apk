import Foundation

/// A limit, or an amount of money, as one provider reports it.
public struct Window: Codable, Equatable, Sendable {
    public var kind: String
    public var label: String
    public var pct: Double?
    public var resetsAt: String?
    public var remainingUSD: Double?
    public var spentUSD: Double?
    public var budgetUSD: Double?
    /// How many accounts this is the average of.
    public var accounts = 1

    public init(kind: String, label: String, pct: Double? = nil, resetsAt: String? = nil, remainingUSD: Double? = nil,
                spentUSD: Double? = nil, budgetUSD: Double? = nil, accounts: Int = 1) {
        self.kind = kind
        self.label = label
        self.pct = pct.map(Fmt.clamp)
        self.resetsAt = resetsAt?.isEmpty == true ? nil : resetsAt
        self.remainingUSD = remainingUSD
        self.spentUSD = spentUSD
        self.budgetUSD = budgetUSD
        self.accounts = accounts
    }
}

/// What one account or key reported.
public struct Row: Codable, Equatable, Sendable {
    public var slot = 1
    public var account = ""
    public var plan = ""
    public var fetchedAt: Date?
    public var error: String?
    public var remainingUSD: Double?
    public var windows: [Window] = []

    public init() {}

    public init(error: String) { self.error = error }

    /// The window closest to its cap.
    public var top: Window? {
        var best: Window?
        for w in windows where w.pct != nil && (best == nil || w.pct! > best!.pct!) { best = w }
        return best
    }

    public var pct: Double? { top?.pct }

    /// Keeps the higher reading when a provider lists the same window twice.
    mutating func put(_ kind: String, _ label: String, _ pct: Double?, _ resetsAt: String?) {
        guard let pct else { return }
        let next = Window(kind: kind, label: label, pct: pct, resetsAt: resetsAt)
        if let i = windows.firstIndex(where: { $0.kind == kind }) {
            if windows[i].pct! < pct { windows[i] = next }
        } else {
            windows.append(next)
        }
    }
}

/// Vercel's spend per model this month.
public struct Gateway: Codable, Equatable, Sendable {
    public struct Model: Codable, Equatable, Sendable {
        public var name: String
        public var usd, requests, tokens: Double

        public init(name: String, usd: Double, requests: Double, tokens: Double) {
            self.name = name
            self.usd = usd
            self.requests = requests
            self.tokens = tokens
        }
    }

    public var usedUSD: Double?
    public var models: [Model] = []
    public var error: String?

    public init(usedUSD: Double? = nil, models: [Model] = [], error: String? = nil) {
        self.usedUSD = usedUSD
        self.models = models
        self.error = error
    }
}

/// Everything one provider reported at one time.
public struct Record: Codable, Equatable, Sendable {
    public var provider: Provider
    public var ok: Bool
    public var reason: String?
    /// Why the refresh after this reading failed.
    public var lastError: String?
    public var plan = ""
    public var windows: [Window] = []
    public var rows: [Row] = []
    public var gateway: Gateway?

    public init(_ provider: Provider, ok: Bool = true, reason: String? = nil, plan: String = "", windows: [Window] = [],
                rows: [Row] = [], gateway: Gateway? = nil) {
        self.provider = provider
        self.ok = ok
        self.reason = reason
        self.plan = plan
        self.windows = windows
        self.rows = rows
        self.gateway = gateway
    }

    public static func failed(_ provider: Provider, _ reason: String) -> Record {
        Record(provider, ok: false, reason: reason)
    }

    /// Accounts that answered.
    public var reports: Int { rows.filter { $0.error == nil }.count }

    public func window(_ kind: String) -> Window? { windows.first { $0.kind == kind } }

    /// One record from the accounts' rows: an average per window kind, then the
    /// hottest account. A missing account withholds "hottest", never guesses it.
    static func fold(_ provider: Provider, _ rows: [Row]) -> Record {
        var rec = Record(provider, rows: rows)
        let good = rows.filter { $0.error == nil }, whole = good.count == rows.count
        for (kind, label) in kinds(provider, rows) {
            let found = rows.compactMap { $0.windows.first { $0.kind == kind } }
            guard !found.isEmpty else { continue }
            rec.windows.append(Window(kind: kind, label: label, pct: found.reduce(0) { $0 + $1.pct! } / Double(found.count),
                                      resetsAt: found.compactMap(\.resetsAt).min(), accounts: found.count))
        }
        var hottest: Window?
        for w in good.compactMap(\.top) where hottest == nil || w.pct! > hottest!.pct! { hottest = w }
        if let hottest {
            let label = hottest.label.isEmpty ? "Hottest account" : hottest.label + " (hottest account)"
            rec.windows.append(Window(kind: "special", label: label, pct: whole ? hottest.pct : nil,
                                      resetsAt: whole ? hottest.resetsAt : nil))
        }
        let wallets = good.compactMap(\.remainingUSD)
        if whole && !good.isEmpty && wallets.count == good.count {
            rec.windows.append(Window(kind: "credits", label: "Wallet", remainingUSD: wallets.reduce(0, +)))
        }
        var plans: [String] = []
        for r in good where !r.plan.isEmpty && !plans.contains(r.plan) { plans.append(r.plan) }
        rec.plan = plans.joined(separator: " · ")
        rec.ok = !rec.windows.isEmpty
        if !rec.ok {
            rec.reason = rows.compactMap(\.error).first ?? "no_used_pct"
        } else if !whole {
            rec.reason = "partial_usage"
        }
        return rec
    }

    /// Window kinds and their names, in display order; a provider may add windows of other lengths.
    private static func kinds(_ provider: Provider, _ rows: [Row]) -> [(String, String)] {
        let week = provider == .minimax ? "7 Day" : provider == .codex ? "7 days" : "Weekly"
        var out = [("weekly", week), ("session", "5 Hour"), ("monthly", "Monthly")]
        for w in rows.flatMap(\.windows) where !out.contains(where: { $0.0 == w.kind }) { out.append((w.kind, w.label)) }
        return out
    }
}
