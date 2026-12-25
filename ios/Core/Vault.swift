import Foundation
import Security

/// The key this phone is signed in with, in the Keychain. Readable after the first unlock, so a shift goes on behind a locked screen.
enum Vault {
    private static var box: UserDefaults { .standard }
    private static var item: [CFString:Any] {
        [kSecClass:kSecClassGenericPassword,kSecAttrService:Bundle.main.bundleIdentifier ?? "foodify",kSecAttrAccount:"key"]
    }
    /// Empty when signed out. A key in preferences, from an older version or a test, wins and moves over.
    static func read() -> String {
        if let old = box.string(forKey:"key"), !old.isEmpty { write(old); return old }
        // The Keychain outlives a deleted app. A fresh install starts signed out.
        guard box.bool(forKey:"kept") else { return "" }
        var found: CFTypeRef?
        guard SecItemCopyMatching(item.merging([kSecReturnData:true]) { $1 } as CFDictionary,&found) == errSecSuccess, let data = found as? Data else { return "" }
        return String(decoding:data,as:UTF8.self)
    }
    static func write(_ key: String) {
        guard !key.isEmpty else {
            SecItemDelete(item as CFDictionary)
            box.removeObject(forKey:"key"); box.removeObject(forKey:"kept")
            return
        }
        let new: [CFString:Any] = [kSecValueData:Data(key.utf8),kSecAttrAccessible:kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(item as CFDictionary,new as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(item.merging(new) { $1 } as CFDictionary,nil) }
        // The old copy only goes once the new one is safe, so nobody is signed out by the move.
        if status == errSecSuccess { box.set(true,forKey:"kept"); box.removeObject(forKey:"key") } else { box.set(key,forKey:"key") }
    }
}
