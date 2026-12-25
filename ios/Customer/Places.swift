import SwiftUI
import MapKit

/// Where the phone is, asked once.
@MainActor final class Here: NSObject, @preconcurrency CLLocationManagerDelegate {
    enum Answer { case refused, lost, abroad, found(String,[Double],Bool) }
    private let manager = CLLocationManager()
    private var wait: CheckedContinuation<CLLocation?,Never>?
    func find() async -> Answer {
        guard wait == nil else { return .lost }
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
        let place = await withCheckedContinuation { wait = $0; locationManagerDidChangeAuthorization(manager) }
        guard let place else { return [.denied,.restricted].contains(manager.authorizationStatus) ? .refused : .lost }
        guard let p = try? await CLGeocoder().reverseGeocodeLocation(place,preferredLocale:Locale(identifier:"en_MY")).first else { return .lost }
        guard p.isoCountryCode == "MY" else { return .abroad }
        var parts: [String] = []
        for part in [p.name ?? "",p.subLocality ?? "",[p.postalCode,p.locality].compactMap { $0 }.joined(separator:" ")] {
            if !part.isEmpty, part != p.postalCode, !parts.contains(part) { parts.append(part) }
        }
        // Too rough to send a rider to, but close enough to start the map from.
        return .found(parts.joined(separator:", "),[place.coordinate.latitude,place.coordinate.longitude],place.horizontalAccuracy <= 100)
    }
    private func end(_ place: CLLocation?) { wait?.resume(returning:place); wait = nil }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard wait != nil else { return }
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .denied,.restricted: end(nil)
        default: manager.requestLocation()
        }
    }
    func locationManager(_ manager: CLLocationManager,didUpdateLocations places: [CLLocation]) { end(places.last) }
    func locationManager(_ manager: CLLocationManager,didFailWithError error: Error) { end(nil) }
}

/// Addresses the phone's own lookup knows for what is typed so far.
@MainActor private final class Finder: NSObject, ObservableObject, @preconcurrency MKLocalSearchCompleterDelegate {
    @Published private(set) var found: [MKLocalSearchCompletion] = []
    private let search = MKLocalSearchCompleter()
    override init() {
        super.init()
        search.delegate = self
        search.resultTypes = [.address,.pointOfInterest]
        // Malaysia. Before iOS 18 this only comes first, so a place abroad is refused when it is picked.
        search.region = .init(center:.init(latitude:4.1,longitude:109.5),span:.init(latitudeDelta:7,longitudeDelta:20))
        if #available(iOS 18,*) { search.regionPriority = .required }
    }
    func look(_ text: String) {
        if text.tidy.count < 3 { clear() } else { search.queryFragment = text }
    }
    func clear() { search.cancel(); found = [] }
    func completerDidUpdateResults(_ search: MKLocalSearchCompleter) { found = Array(search.results.prefix(5)) }
    func completer(_ search: MKLocalSearchCompleter,didFailWithError error: Error) { found = [] }
}
/// An address, with suggestions under it while they type. What they typed is fine too.
struct AddressEntry: View {
    var label = "Street, unit and city"
    @Binding var text: String
    /// Gets the address they picked and where it is.
    let pick: (String,[Double]?) -> Void
    @StateObject private var finder = Finder()
    @State private var problem: String?
    @FocusState private var typing: Bool
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            Entry(label:label,text:$text,content:.fullStreetAddress).focused($typing).autocorrectionDisabled()
            if typing {
                ForEach(finder.found,id:\.self) { c in
                    Button { choose(c) } label: {
                        HStack(spacing:16) {
                            Image(systemName:"mappin").font(.title3).frame(width:26).accessibilityHidden(true)
                            VStack(alignment:.leading,spacing:2) {
                                Text(c.title).font(.strong)
                                if !c.subtitle.isEmpty && c.subtitle != c.title { Text(c.subtitle).font(.subheadline).foregroundStyle(Color.muted) }
                            }.multilineTextAlignment(.leading)
                            Spacer(minLength:0)
                        }.padding(.vertical,8).frame(minHeight:56).contentShape(Rectangle())
                    }.buttonStyle(Press()).transition(.opacity)
                }
            }
            Problem(error:problem)
        }
        .animation(Motion.move,value:finder.found)
        .onChange(of:text) { if typing { problem = nil; finder.look(text) } }
    }
    private func choose(_ c: MKLocalSearchCompletion) {
        let address = c.title+(c.subtitle.isEmpty || c.subtitle == c.title ? "" : ", "+c.subtitle).replacingOccurrences(of:", Malaysia",with:"")
        finder.clear(); typing = false
        Task {
            let item = try? await MKLocalSearch(request:.init(completion:c)).start().mapItems.first
            if let code = item?.placemark.isoCountryCode, code != "MY" { problem = "Foodify only delivers in Malaysia."; return }
            pick(address,item?.door)
        }
    }
}

/// Home, Work and the rest. The first two are always there to fill in.
struct PlaceRows: View {
    @ObservedObject var m: Store
    let use: (Spot) -> Void
    let edit: (Spot) -> Void
    static let fixed = ["Home","Work"]
    static func icon(_ label: String) -> String { ["Home":"house","Work":"briefcase"][label] ?? "mappin" }
    var body: some View {
        let mine = m.local.places ?? []
        VStack(spacing:0) {
            ForEach(Self.fixed,id:\.self) { name in
                if let spot = mine.first(where:{ $0.label == name }) { row(spot) }
                else { Item(icon:Self.icon(name),title:name,detail:"Add your \(name.lowercased()) address") { edit(Spot(label:name)) } }
                Divider()
            }
            ForEach(mine.filter { !Self.fixed.contains($0.label) }) { row($0); Divider() }
            Item(icon:"plus",title:"Add another place") { edit(Spot()) }
        }
    }
    private func row(_ s: Spot) -> some View { Item(icon:Self.icon(s.label),title:s.label,detail:s.address) { use(s) } }
}
/// One saved place: what to call it, the address and the pin on its door.
struct PlaceEditor: View {
    @ObservedObject var m: Store
    @State var spot: Spot
    /// The address the pin is for. A new one needs a new look.
    @State private var pinned: String
    @State private var placing = false
    @State private var ask = false
    @Environment(\.dismiss) private var dismiss
    /// Home and Work keep their name.
    private let fixed: Bool
    init(m: Store,spot: Spot) {
        self.m = m; fixed = PlaceRows.fixed.contains(spot.label)
        _spot = State(initialValue:spot); _pinned = State(initialValue:spot.address)
    }
    var body: some View {
        let home = pinned == spot.address.tidy ? spot.at : nil, known = m.local.places?.contains { $0.id == spot.id } == true
        Page {
            if !fixed { Entry(label:"Name, for example Gym",text:$spot.label,most:30) }
            AddressEntry(text:$spot.address) { address,at in spot.address = address; spot.at = at; pinned = address.tidy }
            if spot.address.tidy.count >= 5 { DoorCard(home:home) { placing = true } }
            if known { Item(icon:"trash",title:"Delete this place",danger:true) { ask = true } }
        } controls: {
            Big(label:"Save place",enabled:!spot.label.tidy.isEmpty && spot.address.tidy.count >= 5) {
                var done = spot
                done.label = spot.label.tidy; done.address = spot.address.tidy; done.at = home
                m.keep(done); dismiss()
            }
        }
        .navigationTitle(fixed ? spot.label : known ? "Saved place" : "New place").navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(isPresented:$placing) {
            Door(m:m,address:spot.address,home:home,last:spot.at) { at in
                if let at { spot.at = at; pinned = spot.address.tidy }
                placing = false
            }
        }
        .alert("Delete this place?",isPresented:$ask) {
            Button("Delete",role:.destructive) { m.local.places?.removeAll { $0.id == spot.id }; dismiss() }
            Button("Keep it",role:.cancel) {}
        }
    }
}
/// Where to deliver: an address looked up while typing, where the phone is, or a saved place.
struct Addresses: View {
    @ObservedObject var m: Store
    @State private var text = ""
    @State private var busy = false
    @State private var problem: String?
    @State private var path: [Spot] = []
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack(path:$path) {
            Page {
                AddressEntry(label:"Search for a street or building",text:$text) { m.deliver($0,$1); dismiss() }
                VStack(alignment:.leading,spacing:0) {
                    Item(icon:"location",title:"Use my location",detail:busy ? "Finding you…" : nil) {
                        guard !busy else { return }
                        busy = true
                        Task { problem = await m.locateMe(); busy = false; if problem == nil { dismiss() } }
                    }
                    Problem(error:problem)
                    Divider()
                    PlaceRows(m:m) { m.deliver($0.address,$0.at); dismiss() } edit: { path = [$0] }
                }
            } controls: {
                Big(label:"Use this address",enabled:text.tidy.count >= 5) { m.deliver(text.tidy,nil); dismiss() }
            }
            .navigationTitle("Deliver to").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("Close") { dismiss() } } }
            .navigationDestination(for:Spot.self) { PlaceEditor(m:m,spot:$0) }
        }.app().presentationDragIndicator(.visible)
    }
}
