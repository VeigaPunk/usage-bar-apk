import Foundation

/// An answer from a provider, read leniently: a number may arrive as text, and anything absent reads as nil.
public enum JSON: Decodable, Equatable, Sendable {
    case null, bool(Bool), number(Double), string(String), array([JSON]), object([String: JSON])

    public init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if c.decodeNil() {
            self = .null
        } else if let v = try? c.decode(Bool.self) {
            self = .bool(v)
        } else if let v = try? c.decode(Double.self) {
            self = .number(v)
        } else if let v = try? c.decode(String.self) {
            self = .string(v)
        } else if let v = try? c.decode([JSON].self) {
            self = .array(v)
        } else {
            self = .object(try c.decode([String: JSON].self))
        }
    }

    /// Nil unless the data holds one JSON object.
    public init?(object data: Data) {
        guard let value = try? JSONDecoder().decode(JSON.self, from: data), case .object = value else { return nil }
        self = value
    }

    /// A field, or null when this is not an object or has no such field.
    public subscript(key: String) -> JSON {
        if case .object(let o) = self { return o[key] ?? .null }
        return .null
    }

    public func has(_ key: String) -> Bool {
        if case .object(let o) = self { return o[key] != nil }
        return false
    }

    public var isObject: Bool {
        if case .object = self { return true }
        return false
    }

    public var num: Double? {
        switch self {
        case .number(let v): return v.isFinite ? v : nil
        case .string(let s):
            guard let v = Double(s.trimmingCharacters(in: .whitespacesAndNewlines)), v.isFinite else { return nil }
            return v
        default: return nil
        }
    }

    /// Trimmed text, empty when this is not text.
    public var str: String {
        if case .string(let s) = self { return s.trimmingCharacters(in: .whitespacesAndNewlines) }
        return ""
    }

    /// The objects in this array; anything else in it is left out.
    public var objects: [JSON] {
        if case .array(let a) = self { return a.filter(\.isObject) }
        return []
    }
}
