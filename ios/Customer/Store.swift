import SwiftUI
import MapKit

struct Bag: Codable {
    var id = UUID().uuidString
    var shop = "", name = "", phone = "", address = "", note = "", promo = ""
    /// How many of each line. A line is a dish, or a customised one described in picks.
    var qty: [String:Int] = [:]
    // Optional, so a bag saved before there were choices still opens.
    var picks: [String:Pick]? = nil
    var total = 0
    var pickup = false
    /// Where the customer put the pin, and the address it was for.
    var to: [Double]? = nil
    var pinned: String? = nil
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
    @Published private var menu: [Shop]
    /// With each fee worked out for the customer's door, once they have set it.
    var shops: [Shop] { home.map { door in menu.map { $0.to(door) } } ?? menu }
    @Published var offline = false
    @Published var busy = false
    @Published var error: String?
    /// Explore, orders and profile, and what is open on top of the first two.
    @Published var tab = 0
    @Published var explore: [Place] = []
    @Published var orders: [String] = []
    @Published var choosing: Choosing?
    /// Whether the map for placing the pin is open.
    @Published var placing = false
    private var revision = 0
    private var seen = ""
    var api: API { API(token:local.token) }
    init() {
        let defaults = UserDefaults.standard
        local = (try? JSONDecoder().decode(Local.self, from: defaults.data(forKey:"foodify.v1") ?? Data())) ?? Local()
        let seed = Bundle.main.url(forResource:"menu", withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        menu = (try? JSONDecoder().decode([Shop].self, from: defaults.data(forKey:"catalog") ?? seed ?? Data())) ?? []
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
    var fee: Int { bag.pickup || shop?.tooFar == true ? 0 : shop?.fee ?? 0 }
    /// Food FEAST5 needs, in sen. The server checks the same amount.
    let feast = 5000
    var discount: Int { bag.promo == "FEAST5" && subtotal >= feast ? 500 : 0 }
    var total: Int { subtotal + fee - discount }
    private var address: String { bag.address.trimmingCharacters(in:.whitespaces) }
    /// The customer's door. A new address needs a new look at the pin.
    var home: [Double]? { bag.pinned == address ? bag.to : nil }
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
    /// How many past orders to get, and how many the last answer had room for.
    @Published private var asked = 20
    @Published private var given = 20
    var older: Bool? { asked > given ? nil : local.orders.count { !$0.active } >= given }
    func more() { asked = given+20; seen = ""; Task { await refresh() } }
    func refresh(_ known: String = "") async {
        revision += 1
        let start = revision
        do {
            let fresh: [Shop] = try await api.request("menu")
            guard revision == start else { return }
            menu = fresh
            prune()
            UserDefaults.standard.set(try JSONEncoder().encode(fresh), forKey:"catalog")
            offline = false
            let room = asked
            let reply = try await api.send("orders/\(room)", seen:known)
            let history = try JSONDecoder().decode([Order].self, from:reply.data)
            guard revision == start else { return }
            seen = reply.tag
            given = room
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
    func place() { if address.count < 5 { error = "Enter your street, unit and city first." } else { placing = true } }
    func pin(_ at: [Double]) {
        local.bag.to = at; local.bag.pinned = address
        placing = false
    }
    /// Finds the address, or a place by its name, with the phone's own lookup. Nil when it can't.
    func locate() async -> [Double]? {
        let ask = MKLocalSearch.Request()
        ask.naturalLanguageQuery = address+", Malaysia"
        // Without a place to start from, it can answer from the other side of the world.
        if let near = shop ?? menu.first, let lat = near.lat, let lng = near.lng {
            ask.region = .init(center:.init(latitude:lat,longitude:lng),latitudinalMeters:60000,longitudinalMeters:60000)
        }
        guard let found = try? await MKLocalSearch(request:ask).start().mapItems.first else { return nil }
        // For an address it doesn't know, it offers another country, or the middle of a whole city.
        let p = found.placemark
        guard p.isoCountryCode == "MY", ![p.country,p.administrativeArea,p.locality].contains(found.name) else { return nil }
        return [p.coordinate.latitude,p.coordinate.longitude]
    }
    func send(_ update: [String:Any]? = nil) async {
        guard !busy else { return }
        if update == nil, local.pending == nil, !bag.pickup, home == nil { return place() }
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
                    b.to = b.pickup ? nil : home
                    // Too little food for FEAST5 is no reason to refuse the order.
                    if b.promo == "FEAST5" && discount == 0 { b.promo = "" }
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
