import Foundation

/// How close a reading is to its cap: amber from 80%, red from 95%.
public enum Level: Sendable {
    case ok, warn, critical

    public init(_ pct: Double?) {
        let v = pct ?? 0
        self = v < 80 ? .ok : v < 95 ? .warn : .critical
    }
}

/// One provider at a glance: every limit it reports, and the one closest to its cap.
public struct Summary: Sendable {
    public struct Gauge: Equatable, Sendable {
        public let label: String
        public let pct: Double
        public let resetsAt: String?
    }

    /// A meter, or a word such as a dollar amount, or neither when nothing was read.
    private enum Part {
        case meter(Double?), text(String)
    }

    public let provider: Provider
    /// Every window that has a reading, in the provider's own order.
    public private(set) var gauges: [Gauge]
    /// The reading closest to its cap, as the bar counts it, or nil when nothing is metered.
    public let top: Double?
    /// A dollar figure the provider is known by, or empty.
    public let amount: String
    /// For VoiceOver.
    public let spoken: String
    private let binding: Gauge?

    public var level: Level { Level(top) }

    public init(_ rec: Record) {
        provider = rec.provider
        let (parts, unlisted) = Summary.chip(rec)
        let top = (parts.compactMap { part -> Double? in
            if case .meter(let pct) = part { return pct }
            return nil
        } + unlisted).max()
        self.top = top
        amount = parts.lazy.compactMap { part -> String? in
            if case .text(let s) = part { return s }
            return nil
        }.first ?? ""
        spoken = ([rec.provider.name] + parts.map { part in
            switch part {
            case .meter(let pct): return pct == nil ? "no reading" : Fmt.pct(pct)
            case .text(let s): return s
            }
        }).joined(separator: ", ")

        var gauges = Detail.shown(rec).compactMap { w in
            w.pct.map { Gauge(label: Detail.label(w, rec.reports), pct: $0, resetsAt: w.resetsAt) }
        }
        let accounts = rec.rows.compactMap { row in
            row.top.map { Gauge(label: rec.rows.count > 1 ? "Account \(row.slot)" : $0.label, pct: $0.pct!, resetsAt: $0.resetsAt) }
        }
        // The caption describes the reading the headline number shows.
        binding = top.flatMap { top in (gauges + accounts).min { abs($0.pct - top) < abs($1.pct - top) } }
        if gauges.isEmpty, let binding { gauges = [binding] }
        self.gauges = gauges
    }

    /// What the bar shows for a provider, and readings that count towards the hottest without being shown.
    private static func chip(_ rec: Record) -> ([Part], [Double]) {
        var parts: [Part] = [], unlisted: [Double] = []
        switch rec.provider {
        case .mistral:
            if let month = rec.window("monthly")?.pct { parts.append(.meter(month)) }
            if let vibe = rec.window("vibe-monthly")?.pct { parts.append(.meter(vibe)) }
        case .openDesign:
            parts = rec.rows.map { $0.pct == nil && $0.remainingUSD != nil ? .text(Fmt.usdShort($0.remainingUSD!)) : .meter($0.pct) }
        case .vercel:
            if let five = rec.window("token-pass-5h") { parts.append(.meter(five.pct)) }
            if let month = rec.window("token-pass")?.pct { unlisted.append(month) }
            if let balance = rec.window("gateway-credit")?.remainingUSD { parts.append(.text(Fmt.usdShort(balance))) }
        default:
            parts.append(.meter((rec.window("weekly") ?? rec.window("monthly"))?.pct))
            let side = rec.window("special") ?? rec.window("credits") ?? rec.window("session")
            if side?.pct == nil, let usd = side?.remainingUSD {
                parts.append(.text(Fmt.usdShort(usd)))
            } else {
                parts.append(.meter(side?.pct))
            }
        }
        return (parts.isEmpty ? [.meter(nil)] : parts, unlisted)
    }

    /// The headline: a percent, else a dollar amount, else a dash.
    public var figure: String { top != nil ? Fmt.pct(top) : amount.isEmpty ? Fmt.none : amount }

    /// Which limit the headline number is, and when it resets: `5 Hour, resets in 2h 13m`.
    public func caption(_ now: Date) -> String {
        guard let binding else { return top == nil && amount.isEmpty ? "No reading" : "" }
        return [binding.label, Fmt.resetPhrase(binding.resetsAt, now: now)].filter { !$0.isEmpty }.joined(separator: ", ")
    }
}
