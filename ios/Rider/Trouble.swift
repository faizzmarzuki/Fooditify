import SwiftUI

/// What can stop a delivery. The names are the server's.
enum Mishap: String, Identifiable {
    case closed, unreachable, breakdown, accident
    var id: String { rawValue }
    func name(_ walks: Bool) -> String {
        switch self {
        case .closed: "The shop is closed"
        case .unreachable: "I can’t reach the customer"
        case .breakdown: walks ? "I can’t go on" : "My bike broke down"
        case .accident: "I had an accident"
        }
    }
    func told(_ walks: Bool) -> String {
        switch self {
        case .closed: "the shop is closed"
        case .unreachable: "you can’t reach the customer"
        case .breakdown: walks ? "you can’t go on" : "your bike broke down"
        case .accident: "you had an accident"
        }
    }
    var icon: String {
        switch self {
        case .closed: "storefront"
        case .unreachable: "phone.down"
        case .breakdown: "wrench.and.screwdriver"
        case .accident: "cross.case"
        }
    }
    var art: String { self == .closed ? "shop-closed" : self == .unreachable ? "customer-unreachable" : "rider-breakdown" }
    /// What to do before anything else.
    var first: String {
        switch self {
        case .closed: "Call them first. Someone may still be inside."
        case .unreachable: "Call and message them, then wait 10 minutes at the door."
        case .breakdown: "Get yourself somewhere safe, away from the traffic."
        case .accident: "Look after yourself first. If anyone is hurt, call 999. The food can wait."
        }
    }
    /// What can go wrong at this point of the delivery.
    static func now(_ carrying: Bool) -> [Mishap] { [carrying ? .unreachable : .closed,.breakdown,.accident] }
}

/// Something is wrong with the trip in hand: what it is, then what to do about it.
struct Trouble: View {
    @ObservedObject var m: Store
    let t: Trip
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        let walks = m.shift?.kind == "walker"
        NavigationStack {
            Page {
                Title(title:"What happened?",detail:"We’ll show you what to do first.").padding(.top,16)
                VStack(spacing:0) {
                    ForEach(Mishap.now(t.carrying)) { kind in
                        if kind == .breakdown || kind == .accident { Divider() }
                        NavigationLink(value:kind) {
                            HStack(spacing:16) {
                                Image(systemName:kind.icon).font(.title3).frame(minWidth:26).accessibilityHidden(true)
                                Text(kind.name(walks)).font(.strong).multilineTextAlignment(.leading)
                                Spacer(minLength:0)
                                Image(systemName:"chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted).accessibilityHidden(true)
                            }.padding(.vertical,10).frame(minHeight:64).contentShape(Rectangle())
                        }.buttonStyle(Press())
                    }
                }
            }
            .toolbar(.hidden,for:.navigationBar)
            .navigationDestination(for:Mishap.self) { Steer(m:m,t:t,kind:$0,walks:walks) { dismiss() } }
        }.app().presentationDragIndicator(.visible).interactiveDismissDisabled(m.busy)
    }
}
private struct Steer: View {
    @ObservedObject var m: Store
    let t: Trip
    let kind: Mishap
    let walks: Bool
    let close: () -> Void
    @State private var text = ""
    @State private var chat = false
    @State private var over = false
    /// Why a call didn't start.
    @State private var mute: String?
    @Environment(\.openURL) private var open
    var body: some View {
        // The one who can help first: the shop until pickup, then the customer.
        let who = m.people(t)[t.carrying ? 0 : 1], waits = kind == .unreachable
        Page {
            Art(name:kind.art).frame(maxWidth:.infinity).frame(height:160)
            Title(title:kind.name(walks),detail:kind.first)
            if waits, let end = m.wait {
                if over { Mark(text:"You waited 10 minutes",good:true) } else {
                    VStack(alignment:.leading,spacing:0) {
                        Text("Time left to wait").foregroundStyle(Color.muted)
                        Text(timerInterval:end-600...end).font(.display).monospacedDigit()
                    }.accessibilityElement(children:.combine)
                }
            }
            VStack(spacing:8) {
                if !who.phone.isEmpty { Quiet(label:"Call "+who.name,icon:"phone.fill") { call(who.phone) } }
                Quiet(label:"Message "+who.name,icon:"bubble.left.fill") { chat = true }
            }
            Text(!t.carrying ? "When you confirm, the delivery goes to someone else and leaves your list." : waits ? "When you confirm, we tell you what to do with the food. The delivery stays with you until then."
                : "When you confirm, help is on the way. The delivery stays with you until we tell you what to do.")
            Entry(label:"What happened? (optional)",text:$text,lines:4,most:500)
        } controls: {
            Problem(error:mute ?? m.error)
            if kind == .accident {
                Big(label:"Call 999") { call("999") }
                Quiet(label:m.busy ? "Sending…" : "I’m safe, tell Foodify",enabled:!m.busy,tap:report)
            } else if waits && m.wait == nil {
                Big(label:"I’m at the door, start 10 minutes") { m.hold() }
                Plain(label:"I already waited") { m.hold(0) }
            } else if waits && !over {
                Big(label:send,enabled:false) {}
                Plain(label:"I already waited") { m.hold(0) }
            } else { Big(label:send,busy:m.busy,tap:report) }
        }
        .navigationBarTitleDisplayMode(.inline)
        .task(id:m.wait) {
            guard let end = m.wait else { over = false; return }
            over = end <= .now
            if !over, (try? await Task.sleep(for:.seconds(end.timeIntervalSinceNow))) != nil { over = true }
        }
        .sensoryFeedback(.success,trigger:over) { _,now in now }
        .sheet(isPresented:$chat) { Chat(api:m.api,id:t.id,me:"rider",people:m.people(t)) }
        .onAppear { m.error = nil }
        // Why the trip went away is for the page behind this one.
        .onDisappear { if m.trip != nil { m.error = nil } }
    }
    private var send: String { t.carrying ? "Ask Foodify for help" : "Give this delivery back" }
    private func report() { mute = nil; m.trouble(t,kind.rawValue,text,done:close) }
    private func call(_ number: String) {
        guard let url = URL(string:"tel:"+number) else { return }
        open(url) { mute = $0 ? nil : "This device can’t make calls." }
    }
}
