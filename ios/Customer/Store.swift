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
    /// How it is paid, set when the order goes out, and whether to leave it at the door if that is online.
    var method: String? = nil, leave: Bool? = nil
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
/// An address to use again: Home, Work or one with a name of its own.
struct Spot: Codable, Identifiable, Hashable {
    var id = UUID().uuidString
    var label = "", address = ""
    var at: [Double]? = nil
}
/// A payment page that is open, and the order it is for.
struct Paying: Identifiable { let id: String, url: URL }
struct Local: Codable {
    /// Kept in the Vault, not with the rest.
    var token = UUID().uuidString
    var saved = Set<String>()
    var bag = Bag()
    var orders: [Order] = []
    var pending: Bag?
    // Optional, so what was saved before there were accounts still opens.
    /// The number this phone is signed in with.
    var phone: String? = nil
    var places: [Spot]? = nil
    /// The way they paid last.
    var method: String? = nil
    /// Whether we have offered to send notifications.
    var invited: Bool? = nil
    /// Running orders that already had their place on the Lock Screen.
    var followed: [String]? = nil
    private enum CodingKeys: String, CodingKey { case saved, bag, orders, pending, phone, places, method, invited, followed }
}
/// The token used to be saved with everything else.
private struct Old: Decodable { let token: String? }

enum Place: Hashable { case saved, bag, shop(String) }
@MainActor final class Store: ObservableObject {
    @Published var local: Local {
        didSet {
            if let data = try? JSONEncoder().encode(local) {
                UserDefaults.standard.set(data, forKey: "foodify.v1")
            }
            if local.token != oldValue.token { Vault.write(local.token) }
        }
    }
    @Published private var menu: [Shop]
    /// With each fee worked out for the customer's door, once they have set it.
    var shops: [Shop] { home.map { door in menu.map { $0.to(door) } } ?? menu }
    @Published var offline = false
    @Published var busy = false
    @Published var error: String?
    /// Explore, orders and profile, and what is open on top of each.
    @Published var tab = 0
    @Published var explore: [Place] = []
    @Published var orders: [String] = []
    @Published var me: [Me] = []
    @Published var choosing: Choosing?
    /// Whether the map for placing the pin is open, the list of addresses, and the offer to send notifications.
    @Published var placing = false
    @Published var finding = false
    @Published var inviting = false
    /// The first time the app opens on this phone.
    @Published var hello: Bool
    /// Whether the server has answered since the app opened or someone signed in.
    @Published private(set) var loaded = false
    /// Whether Foodify is on screen.
    var visible = false
    private var revision = 0
    private var seen = ""
    var api: API { API(token:local.token) }
    init() {
        let defaults = UserDefaults.standard
        let kept = defaults.data(forKey:"foodify.v1") ?? Data()
        hello = kept.isEmpty
        var mine = (try? JSONDecoder().decode(Local.self,from:kept)) ?? Local()
        let old = (try? JSONDecoder().decode(Old.self,from:kept))?.token, token = old ?? Vault.read()
        if !token.isEmpty { mine.token = token }
        if token.isEmpty || old != nil { Vault.write(mine.token) }
        // Saved again without the token, once that has moved.
        if old != nil, let data = try? JSONEncoder().encode(mine) { defaults.set(data,forKey:"foodify.v1") }
        local = mine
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
    /// The customer's door. A new address needs a new look at the pin.
    var home: [Double]? { bag.pinned == bag.address.tidy ? bag.to : nil }
    /// Orders go here from now on. Without a sure place, checkout asks for the pin.
    func deliver(_ address: String,_ at: [Double]?,sure: Bool = true) {
        local.bag.address = address; local.bag.to = at; local.bag.pinned = at != nil && sure ? address.tidy : nil
    }
    private lazy var here = Here()
    /// Puts the pin where the phone is. Gives back what to say when it can't.
    func locateMe() async -> String? {
        switch await here.find() {
        case .refused: return "Foodify can’t see your location. Type your address instead."
        case .lost: return "We couldn’t find you. Type your address instead."
        case .abroad: return "Foodify only delivers in Malaysia. Type an address there."
        case .found(let address,let at,let sure): deliver(address,at,sure:sure); return nil
        }
    }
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
            news(history)
            local.orders = history
            loaded = true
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
    func place() { if bag.address.tidy.count < 5 { error = "Enter your street, unit and city first." } else { placing = true } }
    func pin(_ at: [Double]) {
        local.bag.to = at; local.bag.pinned = bag.address.tidy
        placing = false
    }
    /// Finds an address, or a place by its name, with the phone's own lookup. Nil when it can't.
    func locate(_ address: String) async -> [Double]? {
        let ask = MKLocalSearch.Request()
        ask.naturalLanguageQuery = address+", Malaysia"
        // Without a place to start from, it can answer from the other side of the world.
        if let near = shop ?? menu.first, let lat = near.lat, let lng = near.lng {
            ask.region = .init(center:.init(latitude:lat,longitude:lng),latitudinalMeters:60000,longitudinalMeters:60000)
        }
        return try? await MKLocalSearch(request:ask).start().mapItems.first?.door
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
                    b.method = way.id
                    b.leave = way.id != "cash" && !b.pickup && b.leave == true
                    // Too little food for FEAST5 is no reason to refuse the order.
                    if b.promo == "FEAST5" && discount == 0 { b.promo = "" }
                    local.pending = b
                }
                result = try await api.request("orders", JSONEncoder().encode(local.pending))
                finish()
            }
            put(result)
            offline = false
            if result.status == "Unpaid", let method = result.method { problem = await pay(result.id,method) }
        } catch let e as Rejected {
            if update == nil { local.pending = nil }
            error = e.error
            await refresh()
        } catch {
            offline = true
            self.error = "Couldn’t confirm with Foodify. Reconnect and retry."
        }
    }
    private func put(_ o: Order) {
        revision += 1
        if let n = local.orders.firstIndex(where:{ $0.id == o.id }) { local.orders[n] = o } else { local.orders.insert(o,at:0) }
    }

    // MARK: Paying
    /// Ways to pay now, cash last. Nil until the server has said.
    @Published private(set) var methods: [Method]?
    var ways: [Method] { methods ?? [Method(id:"cash",name:"Cash",detail:"Pay when you get your food")] }
    /// The one for the next order: what they used last, or cash.
    var way: Method { ways.first { $0.id == local.method } ?? ways.last! }
    func price() async { if let now: [Method] = try? await api.request("methods"), !now.isEmpty { methods = now } }
    @Published private var opened: Paying?
    /// The payment page on screen. It goes by itself once the order no longer waits for it.
    var page: Paying? {
        get { opened.flatMap { p in local.orders.contains { $0.id == p.id && $0.status == "Unpaid" } ? p : nil } }
        set { opened = newValue }
    }
    /// Orders whose payment page was closed without a payment arriving, and what went wrong opening one.
    @Published private(set) var unpaid = Set<String>()
    /// The way last tried for an unpaid order. The server only learns it once it works.
    private var tried: [String:String] = [:]
    func trying(_ o: Order) -> String { tried[o.id] ?? o.method ?? "card" }
    @Published var problem: String?
    /// Opens the provider's page, or turns an unpaid order into a cash one. Gives back what went wrong, or nil.
    func pay(_ id: String,_ method: String) async -> String? {
        do {
            let reply = try await api.send("pay",JSONEncoder().encode(["id":id,"method":method])).data
            if method == "cash" { put(try JSONDecoder().decode(Order.self,from:reply)); return nil }
            let link = try JSONDecoder().decode([String:String].self,from:reply)["url"] ?? ""
            guard let url = URL(string:link.hasPrefix("/") ? API.base+link.dropFirst() : link), ["http","https"].contains(url.scheme) else {
                return "We couldn’t open the payment page. Choose another way to pay."
            }
            unpaid.remove(id)
            tried[id] = method
            opened = Paying(id:id,url:url)
            return nil
        } catch {
            if error is Rejected { await check() }
            return error.words
        }
    }
    /// Asks the server how payments went. The page and the link back to the app can't be believed.
    func check(closed: String? = nil) async {
        for o in local.orders where o.status == "Unpaid" {
            guard let now: Order = try? await api.request("paid",JSONEncoder().encode(["id":o.id])) else { continue }
            put(now)
            if now.status == "Unpaid" && closed == o.id { unpaid.insert(o.id) }
        }
    }

    // MARK: Account
    func signed(_ reply: Data) {
        guard let phone = try? JSONDecoder().decode([String:String].self,from:reply)["phone"] else { return }
        local.phone = phone
        if bag.phone.isEmpty { local.bag.phone = phone }
        seen = ""; loaded = false
        Task { await refresh() }
    }
    /// Another phone may have deleted the account.
    func who() async {
        guard local.phone != nil, let now: [String:String] = try? await api.request("me"), let phone = now["phone"] else { return }
        local.phone = phone.isEmpty ? nil : phone
    }
    /// Takes everything personal off this phone. With a new token the server sees someone new.
    private func forget() {
        revision += 1
        local = Local()
        seen = ""; asked = 20; given = 20; loaded = false; unpaid = []; explore = []; orders = []; me = []
        hush()
    }
    func signOut() {
        guard local.pending == nil else { openBag(); return }
        let old = api
        forget()
        // The old token is gone from the phone either way, so nobody has to wait for this.
        Task { _ = try? await old.send("logout",Data("{}".utf8)) }
    }
    func erase() async -> String? {
        do { _ = try await api.send("erase",Data("{}".utf8)); forget(); return nil } catch { return error.words }
    }
    func keep(_ spot: Spot) {
        local.places = (local.places ?? []).filter { $0.id != spot.id && $0.label != spot.label }+[spot]
    }
}
extension String { var tidy: String { trimmingCharacters(in:.whitespacesAndNewlines) } }
extension MKMapItem {
    /// Where it is. For an address it doesn't know, a search offers another country, or the middle of a whole city.
    var door: [Double]? {
        let p = placemark
        guard p.isoCountryCode == "MY", ![p.country,p.administrativeArea,p.locality].contains(name) else { return nil }
        return [p.coordinate.latitude,p.coordinate.longitude]
    }
}
