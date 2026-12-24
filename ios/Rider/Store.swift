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
}
/// A delivery this rider accepted. Customer details are gone once it is completed.
struct Trip: Codable, Identifiable, Equatable {
    let id, shop, status, summary: String
    let total: Int
    var name: String?, phone: String?, address: String?, note: String?, photo: String?
    var km: Double?, pay: Int?, shopPhone: String?, rated: [String:Int]?, messages: Int?
    /// Where the shop and the customer's door are.
    var from: [Double]?, to: [Double]?
    var carrying: Bool { status == "On the way" }
}

@MainActor final class Store: NSObject, ObservableObject, CLLocationManagerDelegate {
    // shortcut: the key sits in app preferences, move it to Keychain with phone sign-in (milestone step 5)
    @Published private(set) var key: String { didSet { box.set(key,forKey:"key"); sync() } }
    @Published private(set) var shift: Shift? { didSet { keep("shift",shift); sync() } }
    /// Kept on the phone so the address survives a lost signal or a restart.
    @Published private(set) var trip: Trip? { didSet { keep("trip",trip) } }
    @Published var delivered: Trip?
    /// This week from Monday to today, or nil before the first answer.
    @Published private(set) var week: [DayTotal]?
    @Published private var offers: [Offer] = []
    @Published private var passed = Set<String>()
    @Published private(set) var offline = false
    @Published private(set) var busy = false
    @Published var error: String?
    /// Counts failures, so the same message can shake again.
    @Published private(set) var fails = 0
    @Published private(set) var located = false { didSet { sync() } }
    @Published private(set) var notified = true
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
    private var seen = ""
    var api: API { API(token:key) }

    init(box: UserDefaults = .standard) {
        self.box = box
        let seed = Bundle.main.url(forResource:"menu",withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        shops = (try? JSONDecoder().decode([Shop].self,from:seed ?? Data())) ?? []
        key = box.string(forKey:"key") ?? ""
        shift = Self.saved(box,"shift")
        trip = Self.saved(box,"trip")
        super.init()
        locator.delegate = self
        locator.activityType = .otherNavigation
        locator.distanceFilter = 10
        locator.pausesLocationUpdatesAutomatically = false // A pause would let iOS suspend the app and miss offers.
    }
    func show(_ on: Bool) {
        visible = on
        if on { hush() }
        sync()
    }
    /// Starts or stops the live updates and location. It lives here because screens stop working behind other apps.
    private func sync() {
        if key.isEmpty || !(visible || working) { watching?.cancel(); watching = nil }
        else if watching == nil { watching = Task { await watch() } }
        #if os(iOS)
        // iOS only lets location start while the app is on screen.
        if working && visible {
            if !sharing {
                sharing = true
                locator.allowsBackgroundLocationUpdates = true
                locator.showsBackgroundLocationIndicator = true
                locator.startUpdatingLocation()
            }
            Task { notified = (try? await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound])) ?? false }
        } else if !working && sharing {
            sharing = false
            locator.stopUpdatingLocation()
            locator.allowsBackgroundLocationUpdates = false
        }
        #endif
    }
    private func tell(_ title: String,_ detail: String,offer: String? = nil) {
        guard !visible else { return }
        if offer != nil { alerted = offer }
        #if os(iOS)
        let note = UNMutableNotificationContent()
        note.title = title; note.body = detail; note.sound = .default
        UNUserNotificationCenter.current().add(.init(identifier:offer == nil ? "news" : "offer",content:note,trigger:nil))
        #endif
    }
    /// Clears the new order alert, and unless told otherwise, news about the delivery in hand.
    private func hush(_ ids: [String] = ["offer","news"]) {
        alerted = nil
        #if os(iOS)
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers:ids)
        #endif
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
        trip = t
        if t != nil { offers = []; seen = "" }
    }
    private func fail(_ msg: String) { error = msg; fails += 1 }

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
    func signOut(_ why: String? = nil) {
        revision += 1
        key = ""; shift = nil; trip = nil; delivered = nil; week = nil; offers = []; passed = []; seen = ""; offline = false
        hush()
        error = why
    }
    func online(_ on: Bool) {
        #if os(iOS)
        if on { locator.requestWhenInUseAuthorization() }
        #endif
        act { [self] in
            shift = try await api.request("shift",body(["online":on]))
            if !on { offers = []; passed = []; seen = "" }
        }
    }
    func phone(_ number: String) { act { [self] in shift = try await api.request("papers",body(["phone":number.trimmingCharacters(in:.whitespaces)])) } }
    func paper(_ doc: String,_ photo: Data?,until: String?) {
        act { [self] in
            guard let small = await Task.detached(operation:{ photo.flatMap(shrink) }).value else { throw Rejected(error:"That photo couldn’t be opened. Choose another one.") }
            var fields = ["doc":doc,"photo":small.base64EncodedString()]
            fields["until"] = until
            shift = try await api.request("papers",body(fields))
        }
    }
    func pass(_ o: Offer) { passed.insert(o.id) }
    func review() { passed = [] }
    func accept(_ o: Offer) { act { [self] in carry(try await api.request("accept",body(["id":o.id]))) } }
    func collect(_ t: Trip,_ code: String) { update(t,"On the way",code) }
    func deliver(_ t: Trip) { update(t,"Completed") }
    private func update(_ t: Trip,_ status: String,_ code: String = "") {
        act { [self] in settle(try await api.request("update",body(["id":t.id,"status":status,"code":code]))) }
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
        if t.status == "Completed" { delivered = t; carry(nil) } else { carry(t) }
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
            } catch { offline = true; fail("Couldn’t reach Foodify. Check your signal and try again.") }
            busy = false
        }
    }

    /// Keeps the last answer when this one fails. The screen already says when there is no connection.
    func count() async {
        let mine = key
        if let days: [DayTotal] = try? await api.request("trips"), key == mine { week = days }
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
            do { me = try await api.request("shift") }
            catch is Rejected {
                if start == revision { signOut("Your rider key was replaced. Sign in with the new one.") }
                return
            }
            let reply = try await api.send("orders")
            guard start == revision else { return }
            offline = false
            if me != shift { shift = me }
            try take(reply.data)
            if trip != nil {
                guard wait else { return }
                let next = try await api.send("orders",seen:reply.tag)
                if start == revision { try take(next.data) }
            } else {
                let next = try await api.send("offers",seen:wait ? seen : "")
                guard start == revision else { return }
                let old = Set(offers.map(\.id))
                offers = try JSONDecoder().decode([Offer].self,from:next.data)
                if let o = open.first(where:{ !old.contains($0.id) }) {
                    tell("New order",[shop(o.shop)?.name ?? o.shop,shop(o.shop)?.area].compactMap { $0 }.joined(separator:", "),offer:o.id)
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
        let now = all.first { $0.status != "Completed" }
        if let old = trip, now?.id != old.id {
            if let done = all.first(where:{ $0.id == old.id }) { return settle(done) }
            if !busy { // Not when the rider just handed it back.
                fail("This delivery is no longer yours.")
                tell("Delivery removed","It is no longer yours.")
            }
        }
        if now != trip { carry(now) }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor in
            #if os(iOS)
            located = status == .authorizedWhenInUse || status == .authorizedAlways
            #else
            located = false // The Mac preview never shares this Mac's location.
            #endif
        }
    }
    /// Sends the rider's position every few seconds.
    nonisolated func locationManager(_ manager: CLLocationManager,didUpdateLocations places: [CLLocation]) {
        guard let place = places.last?.coordinate else { return }
        Task { @MainActor in
            guard working, Date.now.timeIntervalSince(last) >= 5 else { return }
            last = .now
            // The next position replaces one that fails to send.
            _ = try? await api.send("shift",body(["lat":place.latitude,"lng":place.longitude]))
        }
    }
    // Core Location needs this to exist. It keeps trying by itself.
    nonisolated func locationManager(_ manager: CLLocationManager,didFailWithError error: Error) {}
}
