import Foundation

struct Dish: Codable, Identifiable {
    let id, name, detail: String
    let price: Int
    let sold: Bool?
}
struct Shop: Codable, Identifiable {
    let id, name, category, rating, area: String
    let mins, fee: Int
    let items: [Dish]
    let closed: Bool?
}
struct Order: Codable, Identifiable {
    let id, shop, status, summary, created: String
    let qty: [String:Int]
    let total, rating: Int
    let pickup: Bool
    var riderName: String? = nil
    /// When the shop expects it to be ready, in seconds since 1970, or why the shop declined it.
    var due: Double? = nil, reason: String? = nil
    /// Where the rider is. Only sent while the order is on the way.
    var lat: Double? = nil, lng: Double? = nil

    var stages: [String] { ["Received","Preparing","Ready"] + (pickup ? [] : ["On the way"]) + ["Completed"] }
    var active: Bool { status != "Completed" && status != "Cancelled" }
}
func clock(_ due: Double) -> String { Date(timeIntervalSince1970:due).formatted(date:.omitted,time:.shortened) }
func rm(_ value: Int) -> String { String(format: "RM %.2f", Double(value)/100) }

struct Rejected: Error, Decodable { let error: String }

/// Calls the Foodify service as whoever holds the token: a customer, shop or rider.
struct API {
    let token: String
    static let base = "http://127.0.0.1:8787/"
    init(token: String) { self.token = token }
    func request<T: Decodable>(_ path: String, _ body: Data? = nil) async throws -> T {
        try JSONDecoder().decode(T.self, from:await send(path, body).data)
    }
    /// Pass the tag of the last reply as seen to wait up to 25 seconds for a different one.
    func send(_ path: String, _ body: Data? = nil, seen: String = "") async throws -> (data: Data, tag: String) {
        var r = URLRequest(url: URL(string:Self.base + path)!, timeoutInterval:seen.isEmpty ? 8 : 35)
        if !seen.isEmpty { r.setValue(seen, forHTTPHeaderField:"If-None-Match") }
        r.setValue("Bearer " + token, forHTTPHeaderField:"Authorization")
        if let body {
            r.httpMethod = "POST"; r.httpBody = body
            r.setValue("application/json", forHTTPHeaderField:"Content-Type")
        }
        let (data, res) = try await URLSession.shared.data(for:r)
        let http = res as? HTTPURLResponse
        if http?.statusCode == 400 {
            throw try JSONDecoder().decode(Rejected.self, from:data)
        }
        return (data, http?.value(forHTTPHeaderField:"ETag") ?? "")
    }
}
