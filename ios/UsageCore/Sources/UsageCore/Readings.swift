import Foundation

/// A provider's saved reading and when it was taken.
public struct Entry: Codable, Equatable, Sendable, Identifiable {
    /// The bar's cut-off.
    static let stale: TimeInterval = 20 * 60

    public var record: Record
    public var at: Date

    public init(record: Record, at: Date) {
        self.record = record
        self.at = at
    }

    public var id: Provider { record.provider }

    public func isStale(_ now: Date) -> Bool { now.timeIntervalSince(at) > Entry.stale }

    /// A failed refresh keeps the last good reading, with its own age, and notes why.
    public static func next(after old: Entry?, _ record: Record, now: Date) -> Entry {
        if !record.ok, var kept = old, kept.record.ok {
            kept.record.lastError = record.reason
            return kept
        }
        return Entry(record: record, at: now)
    }
}
