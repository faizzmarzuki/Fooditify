import SwiftUI
import CoreLocation
import UserNotifications

struct Shift: Codable, Equatable {
    let name: String
    let online: Bool
    let kind: String
    var phone: String?
    /// Documents sent so far, and those that still stop this rider from working.
    var papers: [String:Paper]?
    let missing: [String]
    var cleared: Bool { phone != nil && missing.isEmpty }
}
/// A document is waiting, ok or refused.
struct Paper: Codable, Equatable { let state: String; var until: String? }
struct Offer: Codable, Identifiable, Equatable {
    let id, shop, status, summary: String
    var photo: String?
    /// Road distance from the shop, when the address could be placed, and what this rider earns.
    var km: Double?, pay: Int
    /// Where the shop is, and about a kilometre around the door.
    var from: [Double]?, area: [Double]?
    /// What to collect at the door, 0 when it is paid, and how far this rider is from the shop.
    var cash: Int?, away: Double?
}
/// A delivery this rider accepted. Customer details are gone once it is completed.
struct Trip: Codable, Identifiable, Equatable {
    let id, shop, status, summary: String
    let total: Int
    var name: String?, phone: String?, address: String?, note: String?, photo: String?
    var km: Double?, pay: Int?, shopPhone: String?, rated: [String:Int]?, messages: Int?
    /// What to collect at the door, 0 when it is paid online. Nil on trips from before online payments, which were all cash.
    var cash: Int?
    /// Leave it at the door, which takes a photo. A problem is one the rider told us about after pickup.
    var leave: Bool?, problem: String?, created: String?
    /// Where the shop and the customer's door are, and the line between them. It is a road when the server knows the way.
    var from: [Double]?, to: [Double]?, path: [[Double]]?, road: Bool?
    var carrying: Bool { status == "On the way" }
    var live: Bool { status != "Completed" && status != "Cancelled" }
    var collect: Int { cash ?? total }
    var placed: String { created.flatMap { try? Date($0,strategy:.iso8601) }.map { named($0)+", "+clock($0.timeIntervalSince1970) } ?? "" }
}
/// Something that just happened to an order the rider no longer has. After a breakdown it suggests a rest and waits for an answer.
struct Note: Equatable { let title, detail: String; var rest = false }

@MainActor final class Store: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var key: String { didSet { Vault.write(key); sync() } }
    @Published private(set) var shift: Shift? { didSet { keep("shift",shift); sync() } }
    /// Kept on the phone so the address survives a lost signal or a restart.
    @Published private(set) var trip: Trip? { didSet { keep("trip",trip) } }
    @Published var delivered: Trip?
    @Published var note: Note?
    /// The photo of the food at the door. It stays on the phone until it is sent.
    @Published private(set) var proof: Data? { didSet {
        if let proof { try? proof.write(to:Self.film,options:.atomic) } else { try? FileManager.default.removeItem(at:Self.film) }
    } }
    private static let film = URL.documentsDirectory.appending(path:"proof.jpg")
    /// The rider finished this trip, but the server hasn't confirmed it.
    @Published private(set) var unsent: Bool { didSet { keep("unsent",unsent) } }
    /// When the wait at the customer's door is over.
    @Published private(set) var wait: Date? { didSet { keep("wait",wait) } }
    /// This week from Monday to today, or nil before the first answer.
    @Published private(set) var week: [DayTotal]?
    /// Trips that ended, newest first.
    @Published private(set) var past: [Trip] = []
    /// How many past trips to get, and how many the last answer had room for.
    @Published private var asked = 20
    @Published private var given = 20
    @Published private var offers: [Offer] = []
    @Published private var passed = Set<String>()
    @Published private(set) var offline = false
    @Published private(set) var busy = false
    @Published var error: String?
    /// Where this phone is, for the map.
    @Published private(set) var here: [Double]?
    /// What the phone lets Foodify do.
    @Published private(set) var access = CLAuthorizationStatus.notDetermined { didSet { sync() } }
    @Published private(set) var alerts = UNAuthorizationStatus.notDetermined
    var located: Bool { access == .authorizedWhenInUse || access == .authorizedAlways }
    /// Whether Foodify is on screen.
    private var visible = false
    private var watching: Task<Void,Never>?
    private var sharing = false
    private var last = Date.distantPast
    /// The offer the rider was last alerted to.
    private var alerted: String?
    var online: Bool { shift?.online == true }
    /// Online with a location to share, which is what lets the shift run behind other apps.
    var working: Bool { online && located }
    private let shops: [Shop]
    private let box: UserDefaults
    private let locator = CLLocationManager()
    private var revision = 0
    private var seen = "", known = ""
    var api: API { API(token:key) }
    /// The key this phone gets once it signs in. A new one after signing out, because the old one still belongs to that rider.
    private(set) var fresh = UUID().uuidString

    init(box: UserDefaults = .standard) {
        self.box = box
        let seed = Bundle.main.url(forResource:"menu",withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        shops = (try? JSONDecoder().decode([Shop].self,from:seed ?? Data())) ?? []
        key = Vault.read()
        shift = Self.saved(box,"shift")
        trip = Self.saved(box,"trip")
        unsent = Self.saved(box,"unsent") ?? false
        wait = Self.saved(box,"wait")
        proof = try? Data(contentsOf:Self.film)
        super.init()
        locator.delegate = self
        locator.activityType = .otherNavigation
        locator.distanceFilter = 10
        locator.pausesLocationUpdatesAutomatically = false // A pause would let iOS suspend the app and miss offers.
    }
    func show(_ on: Bool) {
        visible = on
        if on { hush(); check() }
        sync()
    }
    /// Starts or stops the live updates and location. It lives here because screens stop working behind other apps.
    private func sync() {
        if key.isEmpty || !(visible || working) { watching?.cancel(); watching = nil }
        else if watching == nil { watching = Task { await watch() } }
        // iOS only lets location start while the app is on screen.
        if working && visible {
            if !sharing {
                sharing = true
                locator.allowsBackgroundLocationUpdates = true
                locator.showsBackgroundLocationIndicator = true
                locator.startUpdatingLocation()
            }
            ring()
        } else if !working && sharing {
            sharing = false
            locator.stopUpdatingLocation()
            locator.allowsBackgroundLocationUpdates = false
        }
    }
    /// Asks to send alerts. The phone shows the question only once.
    func ring() { Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound]); check() } }
    private func check() { Task { alerts = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus } }
    func locate() { locator.requestWhenInUseAuthorization() }
    private func tell(_ title: String,_ detail: String,offer: String? = nil) {
        guard !visible else { return }
        if offer != nil { alerted = offer }
        let note = UNMutableNotificationContent()
        note.title = title; note.body = detail; note.sound = .default
        UNUserNotificationCenter.current().add(.init(identifier:offer == nil ? "news" : "offer",content:note,trigger:nil))
    }
    /// Clears the new order alert, and unless told otherwise, news about the delivery in hand.
    private func hush(_ ids: [String] = ["offer","news","wait"]) {
        alerted = nil
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers:ids)
    }
    var open: [Offer] { offers.filter { !passed.contains($0.id) } }
    var skipped: Int { offers.count-open.count }
    func shop(_ id: String) -> Shop? { shops.first { $0.id == id } }
    private static func saved<T: Decodable>(_ box: UserDefaults,_ name: String) -> T? {
        box.data(forKey:name).flatMap { try? JSONDecoder().decode(T.self,from:$0) }
    }
    private func keep<T: Encodable>(_ name: String,_ value: T?) {
        box.set(value.flatMap { try? JSONEncoder().encode($0) },forKey:name)
    }
    private func carry(_ t: Trip?) {
        if let t, t.status == "Ready", trip?.status == "Preparing" { tell("Order packed",(shop(t.shop)?.name ?? t.shop)+" is ready for you.") }
        if t?.id != trip?.id {
            proof = nil; unsent = false; wait = nil
            UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers:["wait"])
        }
        trip = t
        if t != nil { offers = []; seen = ""; note = nil }
    }
    private func fail(_ msg: String) { error = msg }

    func signIn(_ text: String) {
        let entry = text.trimmingCharacters(in:.whitespacesAndNewlines)
        guard entry.range(of:"^[A-Za-z0-9_-]{32,128}$",options:.regularExpression) != nil else {
            return fail("That isn’t a rider key. Copy the whole key.")
        }
        act { [self] in
            let me: Shift
            do { me = try await API(token:entry).request("shift") }
            catch is Rejected { throw Rejected(error:"This key doesn’t work. Ask for a new one.") }
            key = entry
            shift = me
        }
    }
    /// The answer to a phone number and its code.
    func enter(_ reply: Data) {
        guard let me = try? JSONDecoder().decode(Shift.self,from:reply) else { return fail("Something went wrong. Try again.") }
        error = nil
        key = fresh
        shift = me
    }
    func signOut(_ why: String? = nil) {
        revision += 1
        carry(nil)
        key = ""; shift = nil; delivered = nil; note = nil; week = nil; past = []; asked = 20; given = 20; offers = []; passed = []; seen = ""; known = ""; offline = false
        fresh = UUID().uuidString
        hush()
        error = why
    }
    /// Goes offline too, so no order waits for someone who left.
    func quit() {
        act { [self] in
            if online { _ = try await api.send("shift",body(["online":false])) }
            _ = try await api.send("logout",body([:]))
            signOut()
        }
    }
    func erase() { act { [self] in _ = try await api.send("erase",body([:])); signOut() } }
    func online(_ on: Bool) {
        if on { locate() }
        act { [self] in
            shift = try await api.request("shift",body(["online":on]))
            if !on { offers = []; passed = []; seen = ""; note = nil }
        }
    }
    func phone(_ number: String) { act { [self] in shift = try await api.request("papers",body(["phone":number.trimmingCharacters(in:.whitespaces)])) } }
    func paper(_ doc: String,_ photo: Data?,until: String?,done: @escaping () -> Void) {
        act { [self] in
            guard let small = await Task.detached(operation:{ photo.flatMap(shrink) }).value else { throw Rejected(error:"That photo couldn’t be opened. Choose another one.") }
            var fields = ["doc":doc,"photo":small.base64EncodedString()]
            fields["until"] = until
            shift = try await api.request("papers",body(fields))
            done()
        }
    }
    func pass(_ o: Offer) { passed.insert(o.id) }
    func review() { passed = [] }
    func accept(_ o: Offer) { act { [self] in carry(try await api.request("accept",body(["id":o.id]))) } }
    func collect(_ t: Trip,_ code: String) { update(t,"On the way",code) }
    private func update(_ t: Trip,_ status: String,_ code: String) {
        act { [self] in settle(try await api.request("update",body(["id":t.id,"status":status,"code":code]))) }
    }
    func snap(_ photo: Data) {
        Task {
            guard let small = await Task.detached(operation:{ shrink(photo) }).value else { return fail("That photo couldn’t be used. Take another one.") }
            if trip?.carrying == true { proof = small }
        }
    }
    /// Without a signal the trip stays finished on this phone, and `refresh` sends it as soon as there is one.
    func deliver(_ t: Trip) {
        act { [self] in
            var fields: [String:Any] = ["id":t.id,"status":"Completed"]
            fields["photo"] = proof?.base64EncodedString()
            unsent = true
            do { settle(try await api.request("update",body(fields))) }
            catch let no as Rejected { unsent = false; throw no }
        }
    }
    /// Starts the wait at a door nobody opens. The alert comes even behind other apps.
    func hold(_ time: Double = 600) {
        wait = .now+time
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers:["wait"])
        guard time > 0 else { return }
        let news = UNMutableNotificationContent()
        news.title = "The 10 minutes are over"; news.body = "If they still don’t answer, tell us in Problem."; news.sound = .default
        UNUserNotificationCenter.current().add(.init(identifier:"wait",content:news,trigger:UNTimeIntervalNotificationTrigger(timeInterval:time,repeats:false)))
    }
    /// Before pickup the delivery goes to someone else. After it, it stays here and an admin helps.
    func trouble(_ t: Trip,_ kind: String,_ text: String,done: @escaping () -> Void) {
        act { [self] in
            let now: Trip = try await api.request("problem",body(["id":t.id,"kind":kind,"text":text]))
            if now.carrying { carry(now) } else {
                passed.insert(t.id)
                carry(nil)
                let rest = kind == "breakdown" || kind == "accident"
                note = .init(title:"Someone else will take it",detail:rest ? "Look after yourself first. Go offline until you’re ready to ride again." : "Thanks for telling us. New orders appear here.",rest:rest)
            }
            done()
        }
    }
    func handBack(_ t: Trip) {
        act { [self] in
            _ = try await api.send("release",body(["id":t.id]))
            passed.insert(t.id)
            carry(nil)
        }
    }
    private func body(_ fields: [String:Any]) -> Data { try! JSONSerialization.data(withJSONObject:fields) }
    private func settle(_ t: Trip) {
        if t.status == "Completed" { delivered = t; error = nil; carry(nil) } else { carry(t) }
    }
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
            } catch {
                offline = true
                if !unsent { fail("Couldn’t reach Foodify. Check your signal and try again.") }
            }
            busy = false
        }
    }

    var older: Bool? { asked > given ? nil : past.count >= given }
    func more() { asked = given+20; Task { await count() } }
    /// Keeps the last answer when this one fails. The screen already says when there is no connection.
    func count() async {
        let mine = key, room = asked
        do {
            let days: [DayTotal] = try await api.request("trips"), all: [Trip] = try await api.request("orders/\(room)")
            guard key == mine else { return }
            week = days; past = all.filter { !$0.live }; given = room
        } catch { if key == mine && !Task.isCancelled { offline = true } }
    }
    /// Keeps the shift, trip and offers live.
    private func watch() async {
        while !Task.isCancelled {
            await refresh(wait:true)
            try? await Task.sleep(for:.milliseconds(offline ? 5000 : 300))
        }
    }
    private func refresh(wait: Bool = false) async {
        revision += 1
        let start = revision
        do {
            let me: Shift
            do {
                // Offline there are no offers to wait for, only news about the documents.
                let reply = try await api.send("shift",seen:wait && !online && trip == nil ? known : "")
                me = try JSONDecoder().decode(Shift.self,from:reply.data)
                known = reply.tag
            } catch is Rejected {
                if start == revision { signOut("You were signed out because you signed in on another phone, or your key was replaced.") }
                return
            }
            let reply = try await api.send("orders")
            guard start == revision else { return }
            offline = false
            if me != shift { shift = me }
            try take(reply.data)
            if let trip {
                if unsent && trip.carrying { return deliver(trip) }
                guard wait else { return }
                let next = try await api.send("orders",seen:reply.tag)
                if start == revision { try take(next.data) }
            } else if online {
                let next = try await api.send("offers",seen:wait ? seen : "")
                // While the rider accepts one, its answer says what happened to it.
                guard start == revision, !(wait && busy) else { return }
                let old = Set(offers.map(\.id)), shown = open.first
                offers = try JSONDecoder().decode([Offer].self,from:next.data)
                if let o = open.first(where:{ !old.contains($0.id) }) {
                    tell("New order",[shop(o.shop)?.name ?? o.shop,shop(o.shop)?.area].compactMap { $0 }.joined(separator:", "),offer:o.id)
                }
                if let shown, visible, online, note == nil, !offers.contains(where:{ $0.id == shown.id }) {
                    error = nil
                    note = .init(title:"That order is gone",detail:"Another rider took it first, or it was cancelled.")
                }
                if let id = alerted, !open.contains(where:{ $0.id == id }) { hush(["offer"]) }
                seen = next.tag
            }
        } catch {
            if !Task.isCancelled && start == revision { offline = true }
        }
    }
    private func take(_ data: Data) throws {
        let all = try JSONDecoder().decode([Trip].self,from:data)
        let now = all.first(where:\.live)
        if let old = trip, now?.id != old.id {
            let end = all.first { $0.id == old.id }
            if let end, end.status == "Completed" { return settle(end) }
            if !busy { // Not when the rider just handed it back.
                let why = end == nil ? "This delivery is no longer yours." : "This order was cancelled. You don’t need to deliver it."
                fail(why)
                tell(end == nil ? "Delivery removed" : "Order cancelled",why)
            }
        }
        if now != trip { carry(now) }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor in access = status }
    }
    /// Sends the rider's position every few seconds.
    nonisolated func locationManager(_ manager: CLLocationManager,didUpdateLocations places: [CLLocation]) {
        guard let place = places.last?.coordinate else { return }
        Task { @MainActor in
            here = [place.latitude,place.longitude]
            guard working, Date.now.timeIntervalSince(last) >= 5 else { return }
            last = .now
            // The next position replaces one that fails to send.
            _ = try? await api.send("shift",body(["lat":place.latitude,"lng":place.longitude]))
        }
    }
    // Core Location needs this to exist. It keeps trying by itself.
    nonisolated func locationManager(_ manager: CLLocationManager,didFailWithError error: Error) {}
}
