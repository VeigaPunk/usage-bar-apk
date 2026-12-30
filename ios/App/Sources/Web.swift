import Foundation
import UsageCore

/// Requests over HTTPS, with nothing cached and no cookies.
final class Web: NSObject, Http, URLSessionTaskDelegate {
    private static let limit = 4 << 20

    private let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 15
        c.timeoutIntervalForResource = 30
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        c.urlCache = nil
        c.httpAdditionalHeaders = ["Accept": "application/json", "User-Agent": "usage-bar-ios/0.3"]
        return URLSession(configuration: c)
    }()

    func send(_ request: Request) async throws -> JSON {
        try Task.checkCancellation()
        guard let url = URL(string: request.url), url.scheme == "https" else { throw Fail("bad_payload") }
        var r = URLRequest(url: url)
        for (name, value) in request.headers { r.setValue(value, forHTTPHeaderField: name) }
        if let body = request.payload {
            r.httpMethod = "POST"
            r.httpBody = body.data
            r.setValue(body.type, forHTTPHeaderField: "Content-Type")
        }
        let data: Data, response: URLResponse
        do {
            (data, response) = try await session.data(for: r, delegate: self)
        } catch let e as URLError where e.code == .timedOut {
            throw Fail("timeout")
        } catch {
            throw Fail("network")
        }
        if let fail = Fail.status((response as? HTTPURLResponse)?.statusCode ?? 0) { throw fail }
        guard data.count <= Web.limit, let answer = JSON(object: data) else { throw Fail("bad_payload") }
        return answer
    }

    /// A redirect would carry the key to another address.
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest) async -> URLRequest? { nil }
}
