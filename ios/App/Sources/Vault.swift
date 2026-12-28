import Foundation
import Security

/// Where keys and sign-ins are kept.
protocol Vault {
    func read(_ name: String) -> Data?
    /// Nil removes the item. False when it could not be kept.
    func write(_ name: String, _ data: Data?) -> Bool
}

extension Vault {
    func load<T: Decodable>(_ type: T.Type, _ name: String) -> T? {
        read(name).flatMap { try? JSONDecoder().decode(type, from: $0) }
    }

    func save<T: Encodable>(_ value: T?, _ name: String) -> Bool {
        guard let value else { return write(name, nil) }
        guard let data = try? JSONEncoder().encode(value) else { return false }
        return write(name, data)
    }
}

/// The iOS Keychain: encrypted, readable only on this phone, and left out of backups that go to another one.
struct Keychain: Vault {
    let service: String

    private func query(_ name: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: name]
    }

    func read(_ name: String) -> Data? {
        var found: CFTypeRef?
        let q = query(name).merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 }
        return SecItemCopyMatching(q as CFDictionary, &found) == errSecSuccess ? found as? Data : nil
    }

    func write(_ name: String, _ data: Data?) -> Bool {
        guard let data else {
            let status = SecItemDelete(query(name) as CFDictionary)
            return status == errSecSuccess || status == errSecItemNotFound
        }
        let status = SecItemUpdate(query(name) as CFDictionary, [kSecValueData: data] as CFDictionary)
        guard status == errSecItemNotFound else { return status == errSecSuccess }
        let item = query(name).merging([kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 }
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    /// iOS keeps an app's Keychain items when the app is deleted; a fresh install must not find them.
    func forgetEarlierInstall(_ defaults: UserDefaults) {
        guard !defaults.bool(forKey: "installed") else { return }
        SecItemDelete([kSecClass: kSecClassGenericPassword, kSecAttrService: service] as CFDictionary)
        defaults.set(true, forKey: "installed")
    }
}
