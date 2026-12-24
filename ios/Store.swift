import SwiftUI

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
struct Bag: Codable {
    var id = UUID().uuidString
    var shop = "", name = "", phone = "", address = "", note = "", promo = ""
    var qty: [String:Int] = [:]
    var total = 0
    var pickup = false
}
struct Local: Codable {
    var token = UUID().uuidString
    var saved = Set<String>()
    var bag = Bag()
    var orders: [Order] = []
    var pending: Bag?
}
func rm(_ value: Int) -> String { String(format: "RM %.2f", Double(value)/100) }

@MainActor final class Store: ObservableObject {
    @Published var local: Local {
        didSet {
            if let data = try? JSONEncoder().encode(local) {
                UserDefaults.standard.set(data, forKey: "foodify.v1")
            }
        }
    }
    @Published var shops: [Shop]
    @Published var offline = false
    @Published var busy = false
    @Published var error: String?
    @Published var page = 0
    @Published var selected: String?
    private var revision = 0
    private let base = "http://127.0.0.1:8787/"
    init() {
        let defaults = UserDefaults.standard
        local = (try? JSONDecoder().decode(Local.self, from: defaults.data(forKey:"foodify.v1") ?? Data())) ?? Local()
        let seed = Bundle.main.url(forResource:"menu", withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        shops = (try? JSONDecoder().decode([Shop].self, from: defaults.data(forKey:"catalog") ?? seed ?? Data())) ?? []
    }
    var bag: Bag { local.bag }
    var shop: Shop? { shops.first { $0.id == bag.shop } }
    var lines: [Dish] { shop?.items.filter { bag.qty[$0.id] != nil } ?? [] }
    var subtotal: Int { lines.reduce(0) { $0 + $1.price * (bag.qty[$1.id] ?? 0) } }
    var fee: Int { bag.pickup ? 0 : shop?.fee ?? 0 }
    var discount: Int { bag.promo == "FEAST5" && subtotal >= 2500 ? 500 : 0 }
    var total: Int { subtotal + fee - discount }
    func change(_ s: Shop, _ key: String, _ delta: Int) {
        guard local.pending == nil else { page = 2; selected = nil; return }
        guard bag.qty.isEmpty || bag.shop == s.id else {
            error = "Your bag is from another restaurant. Clear it first or finish checkout."
            return
        }
        var b = bag
        b.shop = s.id
        let n = min(20, (b.qty[key] ?? 0) + delta)
        b.qty[key] = n > 0 ? n : nil
        local.bag = b
    }
    func replace(_ order: Order? = nil) {
        guard local.pending == nil else { page = 2; return }
        var b = bag
        b.qty = order?.qty ?? [:]
        b.shop = order?.shop ?? ""
        b.note = ""; b.promo = ""; b.id = UUID().uuidString
        local.bag = b
        page = 2
    }
    struct Rejected: Error, Decodable { let error: String }
    private func request<T: Decodable>(_ path: String, _ body: Data? = nil) async throws -> T {
        var r = URLRequest(url: URL(string:base + path)!, timeoutInterval:8)
        r.setValue("Bearer " + local.token, forHTTPHeaderField:"Authorization")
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
    func refresh() async {
        revision += 1
        let start = revision
        do {
            let menu: [Shop] = try await request("menu")
            guard revision == start else { return }
            shops = menu
            UserDefaults.standard.set(try JSONEncoder().encode(menu), forKey:"catalog")
            let history: [Order] = try await request("orders")
            guard revision == start else { return }
            local.orders = history
            offline = false
            if !busy, let pending = local.pending, history.contains(where: { $0.id == pending.id }) {
                finish()
            }
        } catch { if revision == start { offline = true } }
    }
    func finish() {
        local.pending = nil
        replace()
        selected = nil
        page = 3
    }
    func send(_ update: [String:Any]? = nil) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let result: Order
            if let update {
                result = try await request("update", JSONSerialization.data(withJSONObject:update))
            } else {
                var b = bag
                b.total = total
                if local.pending == nil { local.pending = b }
                result = try await request("orders", JSONEncoder().encode(local.pending))
                finish()
            }
            revision += 1
            local.orders.removeAll { $0.id == result.id }
            local.orders.insert(result, at:0)
            offline = false
        } catch let e as Rejected {
            if update == nil { local.pending = nil }
            error = e.error
            await refresh()
        } catch {
            offline = true
            self.error = "Couldn’t confirm with Foodify. Reconnect and retry."
        }
    }
}
