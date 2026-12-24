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
}
func rm(_ value: Int) -> String { String(format: "RM %.2f", Double(value)/100) }

struct Rejected: Error, Decodable { let error: String }

/// Calls the Foodify service as whoever holds the token: a customer, shop or rider.
struct API {
    let token: String
    private let base = "http://127.0.0.1:8787/"
    init(token: String) { self.token = token }
    func request<T: Decodable>(_ path: String, _ body: Data? = nil) async throws -> T {
        var r = URLRequest(url: URL(string:base + path)!, timeoutInterval:8)
        r.setValue("Bearer " + token, forHTTPHeaderField:"Authorization")
        if let body {
            r.httpMethod = "POST"; r.httpBody = body
            r.setValue("application/json", forHTTPHeaderField:"Content-Type")
        }
        let (data, res) = try await URLSession.shared.data(for:r)
        if (res as? HTTPURLResponse)?.statusCode == 400 {
            throw try JSONDecoder().decode(Rejected.self, from:data)
        }
        return try JSONDecoder().decode(T.self, from:data)
    }
}
