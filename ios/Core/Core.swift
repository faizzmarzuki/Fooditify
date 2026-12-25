import Foundation

struct Dish: Codable, Identifiable {
    let id, name, detail: String
    let price: Int
    let sold: Bool?
    var veg: Bool? = nil
    var photo: String? = nil
    /// Its photo. The first one shares the dish's id, and each change gets a new one.
    var art: String { photo ?? id }
    var sizes: [Choice]? = nil, extras: [Choice]? = nil
    /// The part of the menu it is in. Empty is none.
    var section: String? = nil
    var custom: Bool { sizes?.isEmpty == false || extras?.isEmpty == false }
    /// The least it can cost.
    var from: Int { price + (sizes?.map(\.price).min() ?? 0) }
    /// The price of one as picked, or nil when the menu no longer offers that.
    func unit(_ p: Pick) -> Int? {
        let sizes = sizes ?? []
        guard sizes.isEmpty == p.size.isEmpty, let size = p.size.isEmpty ? 0 : sizes.first(where:{ $0.name == p.size })?.price else { return nil }
        var sum = price + size
        for x in p.extras {
            guard let extra = extras?.first(where:{ $0.name == x }) else { return nil }
            sum += extra.price
        }
        return sum
    }
}
/// A size or an extra. Its price is added to the dish's own.
struct Choice: Codable, Equatable { var name: String; var price: Int }
/// A dish as the customer wants it.
struct Pick: Codable, Equatable {
    let dish: String
    var size = "", extras: [String] = [], note = ""
    /// The same choices share one line in the bag. A dish as it comes is just its id.
    var key: String {
        size.isEmpty && extras.isEmpty && note.isEmpty ? dish
            : [dish,size,extras.sorted().joined(separator:"\u{1f}"),note].joined(separator:"\u{1e}")
    }
    var chosen: [String] { (size.isEmpty ? [] : [size]) + extras }
}
/// What distance adds to a delivery: nothing for the `free` first km, then `km` sen for each further km started, up to `far` km.
struct Rate: Codable { var free = 2, km = 80, far = 12 }
struct Shop: Codable, Identifiable {
    let id, name, category, rating, area: String
    let mins: Int
    var fee: Int
    let items: [Dish]
    let closed: Bool?
    /// Checked by an admin. Customers only get it while it is valid.
    var halal: Certificate? = nil
    /// Sent by the shop and not approved. Only the shop gets it.
    var claim: Certificate? = nil
    /// Monday to Sunday: when each day opens and closes, or null on a day off. Without hours it is open unless paused.
    var hours: [[String]?]? = nil
    /// When it next opens. Only sent while its hours say it is closed.
    var shut: String? = nil
    /// The shop's own photo. Without one it uses the photo that ships with the app.
    var photo: String? = nil
    var phone: String? = nil
    /// The percent of the food Foodify takes. Only the shop gets it.
    var commission: Int? = nil
    var lat: Double? = nil, lng: Double? = nil
    var rate: Rate? = nil
    /// Road km to the customer's door, once `to` knows it. Then the fee is what they pay.
    var km: Double? = nil
    var art: String { photo ?? id }
    var tooFar: Bool { km.map { $0 > Double((rate ?? Rate()).far) } ?? false }
    /// This shop for a customer at that door. The server works out the same fee, so change them together.
    func to(_ door: [Double]) -> Shop {
        guard let lat, let lng else { return self }
        let rate = rate ?? Rate(), (y1,x1) = (lat * .pi/180,lng * .pi/180), (y2,x2) = (door[0] * .pi/180,door[1] * .pi/180)
        let h = pow(sin((y2-y1)/2),2)+cos(y1)*cos(y2)*pow(sin((x2-x1)/2),2)
        let km = (6371*2*asin(sqrt(h))*1.3*10).rounded()/10
        var shop = self
        shop.km = km
        shop.fee += rate.km*Int(max(0,km-Double(rate.free)).rounded(.up))
        return shop
    }
    /// Why nobody can order now.
    var away: String? { closed == true ? "Paused" : shut.map { "Closed  ·  "+$0 } }
}
/// One day's completed orders, and what customers paid for them.
struct DayTotal: Codable, Equatable {
    let orders: Int
    var total: Int
    /// What a rider earned.
    var pay: Int? = nil
    /// What the shop sold at menu prices, and Foodify's part of it.
    var food: Int? = nil, commission: Int? = nil
}
let days = ["Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday"]
func clock(_ t: String) -> String {
    let h = Int(t.prefix(2)) ?? 0
    return "\((h+11)%12+1):\(t.suffix(2)) \(h < 12 ? "AM" : "PM")"
}
func span(_ day: [String]?) -> String {
    guard let day else { return "Closed" }
    return day[0] == day[1] ? "Open 24 hours" : clock(day[0])+" – "+clock(day[1])
}
struct Certificate: Codable, Equatable {
    let number, until: String
    var refused: Bool? = nil
    static let plain = Date.ISO8601FormatStyle(timeZone:.current).year().month().day()
    var day: String { (try? Date(until,strategy:Self.plain))?.formatted(date:.abbreviated,time:.omitted) ?? until }
}
struct Order: Codable, Identifiable {
    let id, shop, status, summary, created: String
    let qty: [String:Int]
    let total, rating: Int
    let pickup: Bool
    var picks: [String:Pick]? = nil
    /// What makes up the total, in sen. Nil on orders from before receipts.
    var food: Int? = nil, fee: Int? = nil, discount: Int? = nil
    /// How it is paid: cash, or a `Method` id. Until an online payment arrives the status is Unpaid and the shop can't see it.
    var method: String? = nil, paid: Bool? = nil, refund: Refund? = nil
    /// When an Unpaid order closes, or a Received one the shop hasn't answered. In seconds since 1970.
    var until: Double? = nil
    /// Leave it at the door, which a photo then proves. The photo is at GET /proof/id.
    var leave: Bool? = nil, proof: Bool? = nil
    /// The rider is about to arrive, or can't finish: unreachable, breakdown or accident.
    var near: Bool? = nil, problem: String? = nil
    var riderName: String? = nil, riderKind: String? = nil, riderPhone: String? = nil, shopPhone: String? = nil
    /// Stars this customer gave, by who got them, and how many chat messages there are.
    var rated: [String:Int]? = nil, messages: Int? = nil
    /// Where the shop and the customer's door are, and the line between them. It is a road when the server knows the way.
    var from: [Double]? = nil, to: [Double]? = nil, path: [[Double]]? = nil, road: Bool? = nil
    /// How far along the line the rider is, in points, and about when they arrive.
    var step: Double? = nil, arrive: Double? = nil
    /// When the shop expects it to be ready, in seconds since 1970, or why the shop declined it.
    var due: Double? = nil, reason: String? = nil
    /// Where the rider is. Only sent while the order is on the way.
    var lat: Double? = nil, lng: Double? = nil

    var stages: [String] { ["Received","Preparing","Ready"] + (pickup ? [] : ["On the way"]) + ["Completed"] }
    var active: Bool { status != "Completed" && status != "Cancelled" }
    var placed: String { (try? Date(created,strategy:.iso8601)).map { named($0)+", "+clock($0.timeIntervalSince1970) } ?? "" }
}
/// What goes back to the customer, and whether we have sent it.
struct Refund: Codable { let sen: Int, done: Bool }
/// A way to pay, from GET /methods.
struct Method: Codable, Identifiable { let id, name: String; var detail: String? = nil }
/// One week for a shop or a rider, from GET /weeks. Due is what Foodify owes them, or below zero what they owe.
struct Week: Codable, Identifiable {
    let week: String
    var orders = 0, food = 0, commission = 0, fee = 0, pay = 0, cash = 0, due = 0, settled = false
    var id: String { week }
}
/// Today, Yesterday or the date, with the year when it isn't this one.
func named(_ d: Date,weekday: Bool = false) -> String {
    let c = Calendar.current
    if c.isDateInToday(d) { return "Today" }
    if c.isDateInYesterday(d) { return "Yesterday" }
    var plain = Date.FormatStyle(locale:Locale(identifier:"en_MY")).day().month(.abbreviated)
    if weekday { plain = plain.weekday(.wide) }
    return d.formatted(c.isDate(d,equalTo:Date(),toGranularity:.year) ? plain : plain.year())
}
func clock(_ due: Double) -> String { Date(timeIntervalSince1970:due).formatted(date:.omitted,time:.shortened) }
func rm(_ value: Int) -> String { (value < 0 ? "−" : "")+String(format: "RM %.2f", Double(abs(value))/100) }

struct Rejected: Error, Decodable { let error: String }
extension Error {
    /// What to show someone when a request fails.
    var words: String { (self as? Rejected)?.error ?? "Couldn’t reach Foodify. Check your signal and try again." }
}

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
