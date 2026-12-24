import Foundation
import Security
import CryptoKit

/// اتصال خفيف بـ Supabase عبر REST (نفس Cloud.kt في أندرويد، بلا مكتبات إضافية):
/// جلسة المستخدم من رمز هوية Apple أو Google، واستدعاء الدوال، وقراءة app_config.
/// لا يحمل التطبيق أي مفتاح سري: الرابط والمفتاح العام (anon) فقط. الجلسة محفوظة في سلسلة المفاتيح.
enum Cloud {
    struct HTTPError: Error { let code: Int; let body: [String: Any]? }

    /// نفس مشروع أندرويد. يمكن تغييرهما من Info.plist (SupabaseURL / SupabaseAnonKey).
    private static let defaultURL = "https://nuwbcgpsyrdqaqzablis.supabase.co"
    private static let defaultAnon = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im51d2JjZ3BzeXJkcWFxemFibGlzIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTMzNjQ2ODgsImV4cCI6MjEwODk0MDY4OH0.7umRZmCBShbped48zBM_r_5RX6qBsWg165VHcnKWeO4"

    private static func info(_ k: String) -> String {
        let v = (Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "").trimmingCharacters(in: .whitespaces)
        return v.hasPrefix("$(") ? "" : v
    }
    static var baseURL: String { let v = info("SupabaseURL"); return (v.isEmpty ? defaultURL : v).trimmingCharacters(in: CharacterSet(charactersIn: "/")) }
    static var anonKey: String { let v = info("SupabaseAnonKey"); return v.isEmpty ? defaultAnon : v }
    static var configured: Bool { baseURL.hasPrefix("https://") && !anonKey.isEmpty }

    /// الدخول بـ Apple يحتاج صلاحية لا يمنحها حساب Apple المجاني، فلا يُعرض زره في نسخة التجربة (Sideloadly).
    static var appleOn: Bool {
        #if TEST_PREMIUM
        return false
        #else
        return true
        #endif
    }
    /// هل يُعرض تسجيل الدخول؟ إن لم تتوفر أي طريقة يفتح التطبيق على المكتبة مباشرة.
    static var loginOn: Bool { appleOn || GoogleAuth.shared.configured }
    /// وصف زر الدخول حسب الطرق المتاحة في هذه النسخة.
    static var linkText: String {
        if !appleOn { return L("اربط حسابك في Google", "Link your Google account") }
        return GoogleAuth.shared.configured ? L("اربط حسابك في Google أو Apple", "Link your Google or Apple account") : L("اربط حسابك في Apple", "Link your Apple account")
    }

    /// يُستدعى عندما يرفض الخادم تجديد الجلسة (أُبطلت أو حُذف الحساب).
    static var onSessionExpired: (() -> Void)?

    /// معرّف المستخدم في Supabase، أو nil إن لم تُربط الجلسة.
    static var userId: String? { Keychain.get("uid") }

    // MARK: - الدخول

    /// رمز عشوائي لطلب Apple: يُرسل مُجزّأً (SHA-256) إلى Apple، وخامًا إلى Supabase.
    static func makeNonce() -> (raw: String, hashed: String) {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let raw = bytes.map { String(format: "%02x", $0) }.joined()
        let hashed = SHA256.hash(data: Data(raw.utf8)).map { String(format: "%02x", $0) }.joined()
        return (raw, hashed)
    }

    /// يبدّل رمز الهوية (provider: "apple" أو "google") بجلسة Supabase، ويعيد معرّف المستخدم.
    static func signIn(provider: String, idToken: String, nonce: String? = nil) async throws -> String {
        guard configured else { throw HTTPError(code: 0, body: nil) }
        var body: [String: Any] = ["provider": provider, "id_token": idToken]
        if let n = nonce { body["nonce"] = n }
        let r = try await post("/auth/v1/token?grant_type=id_token", body, bearer: nil)
        try save(r)
        return userId ?? ""
    }

    static func signOut() {
        for k in ["access", "refresh", "access_until", "uid"] { Keychain.delete(k) }
    }

    private static func save(_ r: [String: Any]) throws {
        guard let access = r["access_token"] as? String, let refresh = r["refresh_token"] as? String,
              let user = r["user"] as? [String: Any], let uid = user["id"] as? String else { throw HTTPError(code: 0, body: r) }
        let expiresIn = (r["expires_in"] as? NSNumber)?.doubleValue ?? 3600
        Keychain.set("access", access)
        Keychain.set("refresh", refresh)
        Keychain.set("access_until", String(Date().timeIntervalSince1970 + expiresIn - 60))
        Keychain.set("uid", uid)
    }

    /// رمز دخول صالح، يُجدَّد تلقائيًا من رمز التحديث.
    static func accessToken() async -> String? {
        if let a = Keychain.get("access"), let u = Double(Keychain.get("access_until") ?? ""), Date().timeIntervalSince1970 < u { return a }
        guard let refresh = Keychain.get("refresh") else { return nil }
        do {
            let r = try await post("/auth/v1/token?grant_type=refresh_token", ["refresh_token": refresh], bearer: nil)
            try save(r)
            return Keychain.get("access")
        } catch let e as HTTPError where (400..<500).contains(e.code) {
            signOut()
            await MainActor.run { onSessionExpired?() }
            return nil
        } catch {
            return nil
        }
    }

    // MARK: - الدوال والجداول

    /// يستدعي دالة Edge باسمها، برمز دخول المستخدم.
    static func function(_ name: String, _ body: [String: Any]) async throws -> [String: Any] {
        guard let token = await accessToken() else { throw HTTPError(code: 401, body: nil) }
        return try await post("/functions/v1/" + name, body, bearer: token)
    }

    /// قراءة عامة (REST) بالمفتاح العام فقط، مثل app_config.
    static func select(_ pathAndQuery: String) async throws -> [[String: Any]] {
        guard let url = URL(string: baseURL + "/rest/v1/" + pathAndQuery) else { throw HTTPError(code: 0, body: nil) }
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.setValue(anonKey, forHTTPHeaderField: "apikey")
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else { throw HTTPError(code: code, body: nil) }
        return (try? JSONSerialization.jsonObject(with: data) as? [[String: Any]]) ?? []
    }

    private static func post(_ path: String, _ body: [String: Any], bearer: String?) async throws -> [String: Any] {
        guard let url = URL(string: baseURL + path) else { throw HTTPError(code: 0, body: nil) }
        var req = URLRequest(url: url, timeoutInterval: 30)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        // apikey يكفي لطلبات الدخول؛ Authorization لرمز المستخدم فقط
        req.setValue(anonKey, forHTTPHeaderField: "apikey")
        if let b = bearer { req.setValue("Bearer " + b, forHTTPHeaderField: "Authorization") }
        req.httpBody = try JSONSerialization.data(withJSONObject: body)
        let (data, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? nil
        guard (200..<300).contains(code) else { throw HTTPError(code: code, body: json) }
        return json ?? [:]
    }
}

/// تخزين صغير في سلسلة المفاتيح (لا يُنسخ إلى أجهزة أخرى، ومتاح بعد أول فتح للجهاز).
enum Keychain {
    private static let service = "cloud.session"

    private static func query(_ k: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: k]
    }

    static func get(_ k: String) -> String? {
        var q = query(k)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    static func set(_ k: String, _ v: String) {
        let d = Data(v.utf8)
        let q = query(k)
        if SecItemUpdate(q as CFDictionary, [kSecValueData as String: d] as CFDictionary) == errSecItemNotFound {
            var add = q
            add[kSecValueData as String] = d
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    static func delete(_ k: String) { SecItemDelete(query(k) as CFDictionary) }
}
