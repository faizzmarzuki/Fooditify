import SwiftUI
import ImageIO

struct Desk: Codable { let admin: Bool; let shop: String }
/// An order as the kitchen sees it.
struct Ticket: Codable, Identifiable {
    let id, status, summary, created: String
    let total: Int
    let pickup: Bool
    let name: String
    var note = ""
    /// Gone once the order ends.
    var phone: String?, address: String?
    var lines: [Cook]?
    var riderName: String?, riderKind: String?, riderPhone: String?, code: String?
    /// Where the shop, the customer's door and the rider are, and the line between them. It is a road when the server knows the way.
    var from: [Double]?, to: [Double]?, lat: Double?, lng: Double?, path: [[Double]]?, road: Bool?
    /// How far along the line the rider is, in points.
    var step: Double?
    var rated: [String:Int]?, messages: Int?
    /// The time the shop gave itself, and when that runs out in seconds since 1970.
    var mins: Int?, due: Double?
    /// The customer's stars, 0 without any, and why the shop declined it.
    var rating: Int?, reason: String?
    /// How it is paid, the cash still to be handed over, and what went back to the customer.
    var method: String?, cash: Int?, refund: Refund?
    /// When a new order cancels itself.
    var until: Double?
    /// Leave it at the door. Nobody has taken it for a while. The rider is about to arrive, or can't finish.
    var leave: Bool?, norider: Bool?, near: Bool?, problem: String?
    var number: String { "#"+id.prefix(8) }
    /// Cash, on orders from before online payment too.
    var owed: Int { cash ?? total }
    /// The shop gives it to the customer, so the shop takes the cash.
    var own: Bool { pickup || status == "On the way" && riderName == nil }
    /// The rider is close and hasn't collected it yet.
    var coming: Bool { near == true && riderName != nil && ["Preparing","Ready"].contains(status) }
    static let reasons = ["Too busy right now","Something is sold out","Closing soon"]
    /// How a cancelled order ended, for the list of past ones.
    var ended: String { reason.map { (Self.reasons.contains($0) ? "Declined" : "Cancelled")+"  ·  "+$0 } ?? "Cancelled by the customer" }
    var placed: Double { (try? Date(created,strategy:.iso8601))?.timeIntervalSince1970 ?? 0 }
}

/// One line of a ticket.
struct Cook: Codable { let qty: Int, name: String, chosen: [String], note: String }
/// A dish's sizes and extras while they are being changed. Each row keeps its id, so removing one cannot mix up the others.
struct Options {
    struct Row: Identifiable { let id = UUID(); var choice = Choice(name:"",price:0) }
    let dish: String
    var sizes, extras: [Row]
    init(_ d: Dish) { dish = d.id; sizes = (d.sizes ?? []).map { Row(choice:$0) }; extras = (d.extras ?? []).map { Row(choice:$0) } }
}

/// A dish being written, or one being changed when it has old. The id stays the same until it is saved, so trying again cannot add it twice.
struct Draft {
    var id = UUID().uuidString, name = "", detail = "", section = "", sen = 0, photo: Data?, old: Dish?
    init() {}
    init(_ d: Dish) { id = d.id; name = d.name; detail = d.detail; section = d.section ?? ""; old = d }
}

@MainActor final class Store: ObservableObject {
    @Published private(set) var key: String { didSet { Vault.write(key) } }
    @Published private(set) var shop: Shop?
    @Published private(set) var tickets: [Ticket] = []
    /// This week from Monday to today, or null before the first answer.
    @Published private(set) var sales: [DayTotal]?
    /// False until the first answer, so the board never claims there are no orders before it knows.
    @Published private(set) var loaded = false
    /// How many past orders to get, and how many the last answer had room for.
    @Published private var asked = 20
    @Published private var given = 20
    var older: Bool? { asked > given ? nil : past.count >= given }
    func more() { asked = given+20; seen = ""; Task { await refresh() } }
    /// Leaving past orders goes back to a short list, so the board stays quick.
    func fewer() { asked = 20 }
    /// The prep time used last, offered first on the next order.
    var usual: Int { box.object(forKey:"mins") as? Int ?? 15 }
    @Published private(set) var offline = false
    @Published private(set) var busy = false
    @Published var error: String?
    /// Counts failures, so the same message shows for its full time again.
    @Published private(set) var fails = 0
    /// The dish whose change the server just confirmed.
    @Published var saved: String?
    /// Kept here so an order can be answered halfway through writing a dish.
    @Published var draft: Draft?
    @Published var options: Options?
    /// A new shop photo that customers don't see yet.
    @Published var cover: Data?
    /// Opening hours while they are being changed.
    @Published var hours: [[String]?]?
    /// The key stopped working. Kept until the next sign-in, so whoever opens the app next also sees why it is signed out.
    @Published private(set) var replaced: Bool { didSet { box.set(replaced,forKey:"replaced") } }
    /// Orders that were cancelled while they were on the board, until someone has read it.
    @Published private(set) var lost: [String] = []
    func read() { lost = [] }
    /// Counts riders who are about to arrive. Each one is told once.
    @Published private(set) var arrivals = 0
    private var told: Set<String> = []
    /// Why the last update and the last count of the sales failed.
    private(set) var trouble: Error = URLError(.unknown)
    @Published private(set) var uncounted: Error?
    private let seed: [Shop]
    private let box: UserDefaults
    private var revision = 0
    private var seen = ""
    var api: API { API(token:key) }

    var fresh: [Ticket] { tickets.filter { $0.status == "Received" }.sorted { $0.placed < $1.placed } }
    var cooking: [Ticket] { tickets.filter { $0.status == "Preparing" }.sorted { ($0.due ?? $0.placed) < ($1.due ?? $1.placed) } }
    /// Packed orders, and those the shop is delivering itself. A rider's order leaves once it is collected, and is back if the rider needs help.
    var ready: [Ticket] {
        tickets.filter { $0.status == "Ready" || $0.status == "On the way" && ($0.riderName == nil || $0.problem != nil) }.sorted { $0.placed < $1.placed }
    }

    /// Finished, declined and cancelled orders, newest first.
    // shortcut: every order comes with each update, send past ones in pages once a shop has thousands
    var past: [Ticket] { tickets.filter { ["Completed","Cancelled"].contains($0.status) }.sorted { $0.placed > $1.placed } }

    init(box: UserDefaults = .standard) {
        self.box = box
        let data = Bundle.main.url(forResource:"menu",withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        seed = (try? JSONDecoder().decode([Shop].self,from:data ?? Data())) ?? []
        key = Vault.read()
        replaced = box.bool(forKey:"replaced")
        shop = seed.first { $0.id == box.string(forKey:"shop") }
    }
    private func fail(_ msg: String) { error = msg; fails += 1 }

    func signIn(_ text: String) {
        let entry = text.trimmingCharacters(in:.whitespacesAndNewlines)
        guard entry.range(of:"^[A-Za-z0-9_-]{32,128}$",options:.regularExpression) != nil else {
            return fail("That isn’t a shop key. Copy the whole key.")
        }
        act { [self] in
            let desk: Desk
            do { desk = try await API(token:entry).request("staff") }
            catch is Rejected { throw Rejected(error:"This key doesn’t work. Ask for a new one.") }
            if desk.admin { throw Rejected(error:"That is the admin key. Use the key for your shop.") }
            box.set(desk.shop,forKey:"shop")
            shop = seed.first { $0.id == desk.shop }
            replaced = false
            key = entry
        }
    }
    /// Asks to join. The caller keeps one key for the form, so sending it again after a lost reply asks only once.
    func apply(_ key: String,_ fields: [String:String],_ done: @escaping @MainActor () -> Void) {
        act { [self] in _ = try await API(token:key).send("apply",body(fields)); done() }
    }
    func signOut() {
        revision += 1
        key = ""; draft = nil; options = nil; hours = nil; cover = nil; sales = nil; tickets = []; loaded = false; seen = ""; offline = false
        lost = []; told = []; uncounted = nil
        box.removeObject(forKey:"shop")
        error = nil
    }
    func open(_ on: Bool) {
        act { [self] in shop = try await api.request("menu",body(["shop":shop?.id ?? "","closed":!on])) }
    }
    func price(_ d: Dish,_ sen: Int) { change(d.id,["item":d.id,"price":sen]) }
    func sold(_ d: Dish,_ on: Bool) { change(d.id,["item":d.id,"sold":on]) }
    func veg(_ d: Dish,_ on: Bool) { change(d.id,["item":d.id,"veg":on]) }
    /// Sends a certificate to be checked, or takes it away.
    func halal(_ c: Certificate?) { change("halal",["halal":c.map { ["number":$0.number,"until":$0.until] as Any } ?? NSNull()]) }
    /// Without hours the shop is open whenever it isn't paused.
    func hours(_ h: [[String]?]?) { change("hours",["hours":h.map { $0.map { $0 as Any? ?? NSNull() } as Any } ?? NSNull()]) }
    func options(_ o: Options) {
        let plain = { (rows: [Options.Row]) in rows.map { ["name":$0.choice.name,"price":$0.choice.price] as [String:Any] } }
        change(o.dish,["item":o.dish,"sizes":plain(o.sizes),"extras":plain(o.extras)])
    }
    func remove(_ d: Dish) { change(nil,["remove":d.id]) }
    /// Typed in other capitals it is still the section the menu already has.
    private func section(_ d: Draft) -> String {
        let name = d.section.split(whereSeparator:\.isWhitespace).joined(separator:" ")
        return shop?.items.compactMap(\.section).first { $0.localizedCaseInsensitiveCompare(name) == .orderedSame } ?? name
    }
    func add(_ d: Draft) {
        change(d.id,["add":["id":d.id,"name":d.name,"detail":d.detail,"section":section(d),"price":d.sen,"photo":d.photo?.base64EncodedString() ?? ""]])
    }
    /// Saves the words, and the photo only if a new one was chosen.
    func edit(_ d: Draft) {
        var fields = ["item":d.id,"name":d.name,"detail":d.detail,"section":section(d)]
        fields["photo"] = d.photo?.base64EncodedString()
        change(d.id,fields)
    }
    func phone(_ number: String) { change("phone",["phone":number]) }
    func cover(_ photo: Data) { change("cover",["photo":photo.base64EncodedString()]) }
    private func change(_ done: String?,_ fields: [String:Any]) {
        act { [self] in
            saved = nil
            shop = try await api.request("menu",body(fields.merging(["shop":shop?.id ?? ""]) { $1 }))
            saved = done
            if draft?.id == done { draft = nil }
            if options?.dish == done { options = nil }
            if done == "hours" { hours = nil }
            if done == "cover" { cover = nil }
        }
    }
    func choose(_ photo: Data?,_ use: (Data) -> Void) async {
        let small = await Task.detached { photo.flatMap(shrink) }.value
        if let small { use(small) } else { fail("That photo couldn’t be opened. Choose another one.") }
    }
    func accept(_ t: Ticket,_ mins: Int) {
        box.set(mins,forKey:"mins")
        update(t,["status":"Preparing","mins":mins])
    }
    func decline(_ t: Ticket,_ why: String) { update(t,["status":"Cancelled","reason":why]) }
    func advance(_ t: Ticket,_ status: String) { update(t,["status":status]) }
    private func update(_ t: Ticket,_ fields: [String:Any]) {
        act { [self] in
            let next: Ticket = try await api.request("update",body(fields.merging(["id":t.id]) { $1 }))
            tickets = tickets.map { $0.id == next.id ? next : $0 }
        }
    }
    private func body(_ fields: [String:Any]) -> Data { try! JSONSerialization.data(withJSONObject:fields) }
    private func act(_ what: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        error = nil
        Task {
            do {
                try await what()
                revision += 1
                offline = false
            } catch let no as Rejected {
                fail(no.error)
                if !key.isEmpty { await refresh() }
            } catch { offline = true; fail("Couldn’t reach Foodify. Check the connection and try again.") }
            busy = false
        }
    }

    /// Keeps the last answer when this one fails. The board already says when there is no connection.
    func count() async {
        let mine = key
        do {
            let week: [DayTotal] = try await api.request("sales")
            if key == mine { sales = week; uncounted = nil }
        } catch { if key == mine && !Task.isCancelled { uncounted = error } }
    }
    func again() { offline = false; Task { await refresh() } }
    /// Keeps the board live while the app is on screen.
    func watch() async {
        while !Task.isCancelled {
            await refresh(wait:true)
            try? await Task.sleep(for:.milliseconds(offline ? 5000 : 300))
        }
    }
    /// Says why an order left the board, and when a rider is about to arrive.
    private func notice(_ now: [Ticket]) {
        for t in now where t.status == "Cancelled" {
            guard let old = tickets.first(where:{ $0.id == t.id }), old.status != "Cancelled" else { continue }
            if let why = t.reason {
                // Declined on another of the shop's devices.
                if Ticket.reasons.contains(why) { continue }
                lost.append(old.until.map { $0 <= Date().timeIntervalSince1970+5 } == true
                    ? "Nobody answered \(t.number) in time, so it was cancelled. The customer has been told." : "Foodify cancelled \(t.number). \(why)")
            } else { lost.append("The customer cancelled \(t.number).") }
        }
        for t in now where t.coming && told.insert(t.id+(t.riderName ?? "")).inserted { arrivals += 1 }
    }
    private func refresh(wait: Bool = false) async {
        revision += 1
        let start = revision
        do {
            // A replaced key is not refused by the other requests, so ask about it first.
            let desk: Desk
            do { desk = try await api.request("staff") }
            catch is Rejected {
                if start == revision { signOut(); replaced = true }
                return
            }
            let menu: [Shop] = try await api.request("menu")
            guard start == revision else { return }
            shop = menu.first { $0.id == desk.shop } ?? shop
            offline = false
            let room = asked
            let next = try await api.send("orders/\(room)",seen:wait ? seen : "")
            guard start == revision else { return }
            let now = try JSONDecoder().decode([Ticket].self,from:next.data)
            notice(now)
            tickets = now
            // The board needs the room. Past orders has the rest.
            if lost.count > 3 { lost = lost.suffix(3) }
            seen = next.tag
            given = room
            loaded = true
        } catch {
            if !Task.isCancelled && start == revision { trouble = error; offline = true }
        }
    }
}
