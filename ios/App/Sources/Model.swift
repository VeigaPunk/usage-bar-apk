import SwiftUI
import UsageCore

/// Sources, last readings, and the sign-in being approved.
@MainActor
final class Model: ObservableObject {
    private static let gap: TimeInterval = 60
    private static let unsaved = "This phone couldn't store that safely, so it wasn't saved."

    @Published private(set) var entries: [Entry] = []
    @Published private(set) var keys: [Provider: [String]] = [:]
    @Published private(set) var accounts: [Account] = []
    @Published private(set) var pending: SignIn.Pending?
    @Published private(set) var starting: Provider?
    @Published private(set) var refreshing = false
    @Published private(set) var toast: String?

    /// Whether the app is in front. Coming back refreshes, and picks up a sign-in approved in the browser.
    var active = false {
        didSet {
            guard active, !oldValue else { return }
            Task { await refresh() }
            poll()
        }
    }

    private let http: Http
    private let vault: Vault
    private let file: URL
    private let installID: String
    private var lastRefresh = Date.distantPast
    private var again = false
    private var polling: Task<Void, Never>?
    private var toastTask: Task<Void, Never>?

    init(http: Http = Web(), vault: Vault? = nil, folder: URL = .applicationSupportDirectory, defaults: UserDefaults = .standard) {
        self.http = http
        if let vault {
            self.vault = vault
        } else {
            let keychain = Keychain(service: "io.github.veigapunk.usagebar")
            keychain.forgetEarlierInstall(defaults)
            self.vault = keychain
        }
        file = folder.appendingPathComponent("readings.json")
        installID = defaults.string(forKey: "install") ?? UUID().uuidString.lowercased()
        defaults.set(installID, forKey: "install")
        for p in Provider.keyed { keys[p] = self.vault.load([String].self, "keys." + p.rawValue) }
        accounts = self.vault.load([Account].self, "codex") ?? []
        pending = self.vault.load(SignIn.Pending.self, "pending")
        entries = (try? JSONDecoder().decode([Entry].self, from: Data(contentsOf: file))) ?? []
    }

    var connected: Bool { !accounts.isEmpty || keys.values.contains { !$0.isEmpty } }

    func entry(_ p: Provider) -> Entry? { entries.first { $0.id == p } }

    // MARK: Refreshing

    /// Asks every source, at most once a minute unless the person asked.
    func refresh(asked: Bool = false) async {
        guard connected else { return }
        if refreshing {
            again = again || asked
            return
        }
        guard asked || Date().timeIntervalSince(lastRefresh) >= Model.gap else { return }
        refreshing = true
        // Leaving the app must not cut off a renewed sign-in on its way here: it can be used only once.
        let hold = BackgroundHold()
        let work = Task { [weak self] in
            guard let self else { return }
            repeat {
                self.again = false
                await self.ask()
            } while self.again && !Task.isCancelled
        }
        let id = UIApplication.shared.beginBackgroundTask(withName: "refresh") {
            hold.end()
            work.cancel()
        }
        hold.set(id)
        await withTaskCancellationHandler(operation: {
            await work.value
        }, onCancel: {
            work.cancel()
        })
        let cancelled = work.isCancelled
        hold.end()
        again = false
        refreshing = false
        if !cancelled { lastRefresh = Date() }
    }

    private func ask() async {
        let http = http, installID = installID, asked = keys, signedIn = accounts
        await withTaskGroup(of: Record.self) { group in
            for (p, mine) in asked where !mine.isEmpty {
                group.addTask { await Direct.probe(p, keys: mine, http: http, installID: installID, now: Date()) }
            }
            if !signedIn.isEmpty {
                group.addTask {
                    await Codex.probe(signedIn, http: http, now: Date()) { [weak self] in await self?.renewed($0) }
                }
            }
            for await rec in group {
                // The keys or accounts may have changed while the request was out.
                let same = rec.provider == .codex ? accounts.map(\.id) == signedIn.map(\.id) : keys[rec.provider] == asked[rec.provider]
                if same, !Task.isCancelled { store(rec.provider, .next(after: entry(rec.provider), rec, now: Date())) }
            }
        }
    }

    /// Keeps renewed tokens, unless the account was removed while they were on their way.
    private func renewed(_ account: Account) {
        guard let i = accounts.firstIndex(where: { $0.id == account.id }) else { return }
        accounts[i] = account
        if !vault.save(accounts, "codex"), !vault.save(accounts, "codex") {
            say("This phone couldn't store a renewed Codex sign-in. If it restarts, you may need to sign in again.")
        }
    }

    private func store(_ p: Provider, _ entry: Entry?) {
        entries = Provider.allCases.compactMap { $0 == p ? entry : self.entry($0) }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? JSONEncoder().encode(entries).write(to: file, options: .atomic)
    }

    // MARK: Sources

    /// Nil when the key was saved, otherwise what to fix.
    func addKey(_ text: String, to p: Provider) -> String? {
        let key = String(text.filter { !$0.isWhitespace })
        guard key.count >= 8, key.unicodeScalars.allSatisfy({ (0x21...0x7e).contains($0.value) }) else { return "That doesn't look like a key." }
        let mine = keys[p] ?? []
        if mine.contains(key) { return "That key is already saved." }
        return setKeys(mine + [key], of: p) ? nil : Model.unsaved
    }

    func removeKey(_ key: String, from p: Provider) {
        if !setKeys((keys[p] ?? []).filter { $0 != key }, of: p) { say("This phone couldn't remove that key.") }
    }

    private func setKeys(_ mine: [String], of p: Provider) -> Bool {
        guard vault.save(mine.isEmpty ? nil : mine, "keys." + p.rawValue) else { return false }
        keys[p] = mine
        changed(p)
        return true
    }

    func signOut(_ account: Account) {
        if !setAccounts(accounts.filter { $0.id != account.id }) { say("This phone couldn't sign out.") }
    }

    private func setAccounts(_ next: [Account]) -> Bool {
        guard vault.save(next.isEmpty ? nil : next, "codex") else { return false }
        accounts = next
        changed(.codex)
        return true
    }

    /// Readings of the previous keys or accounts must not outlive them.
    private func changed(_ p: Provider) {
        store(p, nil)
        Task { await refresh(asked: true) }
    }

    // MARK: Signing in

    func signIn(_ p: Provider) {
        guard starting == nil else { return }
        starting = p
        UIAccessibility.post(notification: .announcement, argument: "Asking \(p.name) for a code")
        Task {
            defer { starting = nil }
            do {
                let next = try await SignIn.start(p, http: http, now: Date())
                guard vault.save(next, "pending") else { return say(Model.unsaved) }
                pending = next
                poll()
            } catch {
                say("Couldn't start: " + Fmt.reason((error as? Fail)?.code))
            }
        }
    }

    func cancelSignIn() {
        pending = nil
        _ = vault.write("pending", nil)
    }

    /// Asks while the app is in front, one request at a time: the answer can be collected only once.
    private func poll() {
        guard polling == nil, pending != nil else { return }
        polling = Task {
            defer { polling = nil }
            while active, let p = pending {
                do {
                    let answer = try await SignIn.poll(p, http: http, now: Date())
                    // Cancelled, or replaced by a newer sign-in, while the request was out.
                    guard pending == p else { continue }
                    if let answer {
                        cancelSignIn()
                        say(keep(answer, p.provider) ? p.provider.name + " is signed in" : Model.unsaved)
                        return
                    }
                } catch {
                    let code = (error as? Fail)?.code ?? "bad_payload"
                    if pending == p, !SignIn.retries(code) {
                        cancelSignIn()
                        say("Sign-in stopped: " + Fmt.reason(code))
                        return
                    }
                }
                try? await Task.sleep(nanoseconds: UInt64(p.interval * 1_000_000_000))
            }
        }
    }

    private func keep(_ answer: SignIn.Answer, _ p: Provider) -> Bool {
        switch answer {
        case .account(let account):
            var next = accounts
            if let i = next.firstIndex(where: { $0.id == account.id }) { next[i] = account } else { next.append(account) }
            return setAccounts(next)
        case .key(let key):
            let mine = keys[p] ?? []
            return mine.contains(key) || setKeys(mine + [key], of: p)
        }
    }

    func say(_ text: String) {
        toast = text
        UIAccessibility.post(notification: .announcement, argument: text)
        toastTask?.cancel()
        toastTask = Task {
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            if !Task.isCancelled { toast = nil }
        }
    }
}

/// Ends one background task identifier once, whether iOS's timer or the refresh finishes first.
private final class BackgroundHold: @unchecked Sendable {
    private let lock = NSLock()
    private var id: UIBackgroundTaskIdentifier?
    private var finished = false

    func set(_ id: UIBackgroundTaskIdentifier) {
        lock.lock()
        if finished {
            lock.unlock()
            UIApplication.shared.endBackgroundTask(id)
            return
        }
        self.id = id
        lock.unlock()
    }

    func end() {
        lock.lock()
        finished = true
        let value = id
        id = nil
        lock.unlock()
        if let value { UIApplication.shared.endBackgroundTask(value) }
    }
}
