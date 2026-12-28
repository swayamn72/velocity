import Foundation
import Security

/// Keeps the refresh token, which keeps the rider logged in.
protocol TokenStore {
    func load() -> String?
    func save(_ token: String)
    func delete()
}

/// The Keychain is the iPhone's encrypted storage for secrets.
struct KeychainTokenStore: TokenStore {
    private let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "velocity",
        kSecAttrAccount as String: "refresh-token",
    ]

    func load() -> String? {
        var search = query
        search[kSecReturnData as String] = true
        var result: CFTypeRef?
        guard SecItemCopyMatching(search as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data
        else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func save(_ token: String) {
        delete()
        var item = query
        item[kSecValueData as String] = Data(token.utf8)
        // Readable while the phone is locked, because rides go on with the screen off.
        // It never leaves this phone, not even in a backup.
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }

    func delete() {
        SecItemDelete(query as CFDictionary)
    }
}
