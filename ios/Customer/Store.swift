import SwiftUI
import CoreLocation

struct Bag: Codable {
    var id = UUID().uuidString
    var shop = "", name = "", phone = "", address = "", note = "", promo = ""
    /// How many of each line. A line is a dish, or a customised one described in picks.
    var qty: [String:Int] = [:]
    // Optional, so a bag saved before there were choices still opens.
    var picks: [String:Pick]? = nil
    var total = 0
    var pickup = false
    /// Where the address is, which sets the distance. Nil when the phone can't tell.
    var to: [Double]? = nil
}
struct Line: Identifiable {
    let id: String, pick: Pick, dish: Dish, n: Int, unit: Int
}
/// The dish open on the sheet, and the bag line being changed, if any.
struct Choosing: Identifiable, Equatable {
    let shop, dish: String
    var line: String? = nil
    var id: String { shop+dish+(line ?? "") }
}
struct Local: Codable {
    var token = UUID().uuidString
    var saved = Set<String>()
    var bag = Bag()
    var orders: [Order] = []
    var pending: Bag?
}

enum Place: Hashable { case saved, bag, shop(String) }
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
    /// Explore, orders and profile, and what is open on top of the first two.
    @Published var tab = 0
    @Published var explore: [Place] = []
    @Published var orders: [String] = []
    @Published var choosing: Choosing?
    private var revision = 0
    private var seen = ""
    var api: API { API(token:local.token) }
    init() {
        let defaults = UserDefaults.standard
        local = (try? JSONDecoder().decode(Local.self, from: defaults.data(forKey:"foodify.v1") ?? Data())) ?? Local()
        let seed = Bundle.main.url(forResource:"menu", withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        shops = (try? JSONDecoder().decode([Shop].self, from: defaults.data(forKey:"catalog") ?? seed ?? Data())) ?? []
    }
    var bag: Bag { local.bag }
    var shop: Shop? { shops.first { $0.id == bag.shop } }
    var lines: [Line] {
        let picked = bag.qty.keys.sorted().map { ($0,bag.picks?[$0] ?? Pick(dish:$0)) }
        return (shop?.items ?? []).flatMap { d in
            picked.filter { $0.1.dish == d.id }.compactMap { key,p in d.unit(p).map { Line(id:key,pick:p,dish:d,n:bag.qty[key] ?? 0,unit:$0) } }
        }
    }
    var subtotal: Int { lines.reduce(0) { $0 + $1.unit * $1.n } }
    var fee: Int { bag.pickup ? 0 : shop?.fee ?? 0 }
    var discount: Int { bag.promo == "FEAST5" && subtotal >= 2500 ? 500 : 0 }
    var total: Int { subtotal + fee - discount }
    func change(_ s: Shop, _ p: Pick, _ delta: Int) {
        guard local.pending == nil else { openBag(); return }
        guard bag.qty.isEmpty || bag.shop == s.id else {
            error = "Your bag is from another restaurant. Clear it first or finish checkout."
            return
        }
        var b = bag
        b.shop = s.id
        let n = min(20, (b.qty[p.key] ?? 0) + delta)
        b.qty[p.key] = n > 0 ? n : nil
        var picks = b.picks ?? [:]
        picks[p.key] = n > 0 && p.key != p.dish ? p : nil
        b.picks = picks
        local.bag = b
    }
    /// Changes a line's choices. It joins a line that already has the same ones.
    func edit(_ s: Shop, _ line: String, _ p: Pick, _ n: Int) {
        guard local.pending == nil else { openBag(); return }
        local.bag.qty[line] = nil
        local.bag.picks?[line] = nil
        change(s,p,n)
    }
    func replace(_ order: Order? = nil) {
        guard local.pending == nil else { openBag(); return }
        var b = bag
        b.qty = order?.qty ?? [:]; b.picks = order?.picks
        b.shop = order?.shop ?? ""
        b.note = ""; b.promo = order == nil ? "" : bag.promo; b.id = UUID().uuidString
        local.bag = b
        prune()
        openBag()
    }
    func openBag() {
        tab = 0
        if explore.last != .bag { explore.append(.bag) }
    }
    /// Takes out dishes and choices the shop no longer sells, which the bag could not show or remove.
    private func prune() {
        guard local.pending == nil, lines.count < bag.qty.count else { return }
        let left = Set(lines.map(\.id))
        local.bag.picks = bag.picks?.filter { left.contains($0.key) }
        local.bag.qty = bag.qty.filter { left.contains($0.key) }
        error = "The menu changed, so something is no longer in your bag."
    }
    /// Keeps orders live while the app is on screen.
    func watch() async {
        while !Task.isCancelled {
            await refresh(seen)
            try? await Task.sleep(for:offline ? .seconds(5) : .milliseconds(300))
        }
    }
    func refresh(_ known: String = "") async {
        revision += 1
        let start = revision
        do {
            let menu: [Shop] = try await api.request("menu")
            guard revision == start else { return }
            shops = menu
            prune()
            UserDefaults.standard.set(try JSONEncoder().encode(menu), forKey:"catalog")
            offline = false
            let reply = try await api.send("orders", seen:known)
            let history = try JSONDecoder().decode([Order].self, from:reply.data)
            guard revision == start else { return }
            seen = reply.tag
            local.orders = history
            offline = false
            if !busy, let pending = local.pending, history.contains(where: { $0.id == pending.id }) {
                finish()
            }
        } catch { if revision == start && !Task.isCancelled { offline = true } }
    }
    func finish() {
        let placed = local.pending?.id
        local.pending = nil
        replace()
        explore = []
        tab = 1
        orders = placed.map { [$0] } ?? []
    }
    /// Finds the address with the phone's own lookup.
    // shortcut: trusts the first match, let the customer move a pin before real orders
    private func locate(_ address: String) async -> [Double]? {
        guard let at = try? await CLGeocoder().geocodeAddressString(address+", Malaysia").first?.location?.coordinate else { return nil }
        return [at.latitude,at.longitude]
    }
    func send(_ update: [String:Any]? = nil) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            let result: Order
            if let update {
                result = try await api.request("update", JSONSerialization.data(withJSONObject:update))
            } else {
                var b = bag
                b.total = total
                if local.pending == nil {
                    // Looked up once, because a retry must send the same order.
                    b.to = b.pickup ? nil : await locate(b.address)
                    local.pending = b
                }
                result = try await api.request("orders", JSONEncoder().encode(local.pending))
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
