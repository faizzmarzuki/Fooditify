import SwiftUI
import CoreLocation

struct Shift: Codable, Equatable { let name: String; let online: Bool }
struct Offer: Codable, Identifiable, Equatable { let id, shop, status, summary: String }
/// A delivery this rider accepted. Customer details are gone once it is completed.
struct Trip: Codable, Identifiable, Equatable {
    let id, shop, status, summary: String
    let total: Int
    var name: String?, phone: String?, address: String?, note: String?
    var carrying: Bool { status == "On the way" }
}

@MainActor final class Store: NSObject, ObservableObject, CLLocationManagerDelegate {
    // shortcut: the key sits in app preferences, move it to Keychain with phone sign-in (milestone step 5)
    @Published private(set) var key: String { didSet { box.set(key,forKey:"key") } }
    @Published private(set) var shift: Shift? { didSet { keep("shift",shift) } }
    /// Kept on the phone so the address survives a lost signal or a restart.
    @Published private(set) var trip: Trip? { didSet { keep("trip",trip) } }
    @Published var delivered: Trip?
    @Published private var offers: [Offer] = []
    @Published private var passed = Set<String>()
    @Published private(set) var offline = false
    @Published private(set) var busy = false
    @Published var error: String?
    /// Counts failures, so the same message can shake again.
    @Published private(set) var fails = 0
    @Published private(set) var located = false
    private let shops: [Shop]
    private let box: UserDefaults
    private let locator = CLLocationManager()
    private var revision = 0
    private var seen = ""
    private var api: API { API(token:key) }

    init(box: UserDefaults = .standard) {
        self.box = box
        let seed = Bundle.main.url(forResource:"menu",withExtension:"json").flatMap { try? Data(contentsOf:$0) }
        shops = (try? JSONDecoder().decode([Shop].self,from:seed ?? Data())) ?? []
        key = box.string(forKey:"key") ?? ""
        shift = Self.saved(box,"shift")
        trip = Self.saved(box,"trip")
        super.init()
        locator.delegate = self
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
        key = ""; shift = nil; trip = nil; delivered = nil; offers = []; passed = []; seen = ""; offline = false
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

    /// Keeps the shift, trip and offers live while the app is on screen.
    func watch() async {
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
                offers = try JSONDecoder().decode([Offer].self,from:next.data)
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
            if !busy { fail("This delivery is no longer yours.") } // Not when the rider just handed it back.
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
    // shortcut: stops when the app leaves the screen, add background location before a real pilot
    func share() async {
        var last = Date.distantPast
        do {
            for try await update in CLLocationUpdate.liveUpdates(.otherNavigation) {
                guard let place = update.location?.coordinate, Date.now.timeIntervalSince(last) >= 5 else { continue }
                last = .now
                // The next position replaces one that fails to send.
                _ = try? await api.send("shift",body(["lat":place.latitude,"lng":place.longitude]))
            }
        } catch {}
    }
}
