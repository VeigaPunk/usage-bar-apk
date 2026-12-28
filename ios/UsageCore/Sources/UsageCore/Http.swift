import Foundation

/// A request that failed, as a short code that never holds a secret. `Fmt.reason` puts it in words.
public struct Fail: Error, Equatable {
    public let code: String
    public init(_ code: String) { self.code = code }
}

public struct Request: Sendable {
    public enum Body: Sendable {
        case json([String: String])
        /// Fields of a form, in order.
        case form([(String, String)])
    }

    public var url: String
    public var headers: [String: String] = [:]
    public var body: Body?

    static func get(_ url: String, key: String, _ headers: [String: String] = [:]) -> Request {
        Request(url: url, headers: headers.merging(["Authorization": "Bearer " + key]) { _, new in new })
    }

    static func post(_ url: String, _ body: Body) -> Request { Request(url: url, body: body) }

    public static func encode(_ s: String) -> String {
        var allowed = CharacterSet(charactersIn: "a"..."z")
        allowed.formUnion(CharacterSet(charactersIn: "A"..."Z"))
        allowed.formUnion(CharacterSet(charactersIn: "0"..."9"))
        allowed.insert(charactersIn: "-._~")
        return s.addingPercentEncoding(withAllowedCharacters: allowed) ?? ""
    }

    /// The body as sent, and its content type.
    public var payload: (type: String, data: Data)? {
        switch body {
        case nil: return nil
        case .json(let fields): return ("application/json", (try? JSONEncoder().encode(fields)) ?? Data())
        case .form(let fields):
            let text = fields.map { Request.encode($0.0) + "=" + Request.encode($0.1) }.joined(separator: "&")
            return ("application/x-www-form-urlencoded", Data(text.utf8))
        }
    }
}

/// Asks for one JSON object, or throws `Fail`.
public protocol Http: Sendable {
    func send(_ request: Request) async throws -> JSON
}

extension Fail {
    /// The code for an HTTP status that is not a success.
    public static func status(_ code: Int) -> Fail? {
        switch code {
        case 200, 201: return nil
        case 401: return Fail("no_auth")
        case 402: return Fail("no_credits")
        case 403: return Fail("forbidden")
        default: return Fail("http_\(code)")
        }
    }

    static func from(_ error: Error) -> Fail { error as? Fail ?? Fail("bad_payload") }
}
