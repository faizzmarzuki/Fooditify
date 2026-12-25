import SwiftUI
import SafariServices

extension Method {
    static func icon(_ id: String) -> String { ["card":"creditcard","fpx":"building.columns","wallet":"wallet.pass","duitnow":"qrcode","cash":"banknote"][id] ?? "creditcard" }
}
extension Order {
    var online: Bool { method != nil && method != "cash" }
    /// How it was paid, for the receipt.
    var paidBy: String {
        ["card":"Paid by card","fpx":"Paid by online banking","wallet":"Paid by e-wallet","duitnow":"Paid by DuitNow QR"][method ?? "cash"] ?? (online ? "Paid online" : "Paid in cash")
    }
}
/// The ways to pay, for the next order or for one that still waits for its payment.
struct PaySheet: View {
    @ObservedObject var m: Store
    let now: String
    let pick: (Method) -> Void
    @State private var busy = false
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Art(name:"payment").frame(maxWidth:.infinity).frame(height:120).padding(.top,20)
            Title(title:"Pay with",detail:"You pay on the bank’s or wallet’s own page. Foodify never sees your card or bank details.")
            VStack(spacing:0) {
                ForEach(m.ways) { w in
                    if w.id != m.ways.first?.id { Divider() }
                    Button { pick(w); dismiss() } label: {
                        HStack(spacing:16) {
                            Image(systemName:Method.icon(w.id)).font(.title3).frame(width:26).accessibilityHidden(true)
                            VStack(alignment:.leading,spacing:2) {
                                Text(w.name).font(.strong)
                                if let detail = w.detail { Text(detail).font(.subheadline).foregroundStyle(Color.muted) }
                            }.multilineTextAlignment(.leading)
                            Spacer(minLength:0)
                            Image(systemName:w.id == now ? "largecircle.fill.circle" : "circle").font(.title2).foregroundStyle(w.id == now ? Color.ink : .muted).accessibilityHidden(true)
                        }.padding(.vertical,10).frame(minHeight:60).contentShape(Rectangle())
                    }.buttonStyle(Press()).accessibilityAddTraits(w.id == now ? .isSelected : [])
                }
            }
            if m.methods == nil {
                Mark(text:"We couldn’t load the other ways to pay.",good:false)
                Quiet(label:busy ? "Trying again…" : "Try again",enabled:!busy) { busy = true; Task { await m.price(); busy = false } }
            }
        }.app().presentationDetents([.fraction(0.8),.large]).presentationDragIndicator(.visible)
    }
}
/// The provider's own page. Card and bank details never reach the app.
struct Safari: UIViewControllerRepresentable {
    let url: URL
    @Environment(\.dismiss) private var dismiss
    func makeUIViewController(context: Context) -> SFSafariViewController {
        let page = SFSafariViewController(url:url)
        page.dismissButtonStyle = .close
        page.delegate = context.coordinator
        return page
    }
    func updateUIViewController(_ page: SFSafariViewController,context: Context) { context.coordinator.close = { dismiss() } }
    func makeCoordinator() -> Closer { Closer() }
    @MainActor final class Closer: NSObject, @preconcurrency SFSafariViewControllerDelegate {
        var close = {}
        func safariViewControllerDidFinish(_ page: SFSafariViewController) { close() }
    }
}
/// An order that waits for its payment. The shop hasn't seen it yet.
struct Unpaid: View {
    @ObservedObject var m: Store
    let o: Order
    @State private var choosing = false
    /// The way they picked, once its sheet has gone. The payment page can't open over it.
    @State private var next: String?
    @State private var ask = false
    @State private var busy = false
    var body: some View {
        let failed = m.unpaid.contains(o.id)
        let shop = m.shops.first { $0.id == o.shop }
        Page {
            Swap(key:failed ? "failed" : "waiting") {
                VStack(alignment:.leading,spacing:16) {
                    Art(name:failed ? "payment-failed" : "payment-waiting").frame(maxWidth:.infinity).frame(height:200)
                    if failed { Title(title:"Not paid yet",detail:"No payment has arrived. Try again or choose another way. If you did pay, this page changes by itself in a moment.") }
                    else { Title(title:"Waiting for payment",detail:"\(shop?.name ?? o.shop) gets your order as soon as you’ve paid.") }
                }
            }
            if let until = o.until { Ends { Text("Closes by itself in") } end: { Left(until:until).font(.strong) } }
            Divider()
            Summary(o:o,art:shop?.art ?? o.shop)
            Ends { Text("Total") } end: { Text(rm(o.total)).font(.strong).monospacedDigit() }
            VStack(spacing:0) {
                Item(icon:"creditcard",title:"Pay another way") { choosing = true }
                Divider()
                Item(icon:"banknote",title:"Pay cash instead",detail:o.leave == true ? "Your rider then hands you the food." : nil) { pay("cash") }
                Divider()
                Item(icon:"xmark",title:"Cancel order",danger:true) { if !m.busy { ask = true } }
            }
        } controls: {
            Problem(error:m.problem)
            Big(label:"Continue to payment",busy:busy || m.busy,amount:rm(o.total)) { pay(m.trying(o)) }
        }
        .refreshable { await m.check() }
        .task { await m.price() }.onDisappear { m.problem = nil }
        .sheet(isPresented:$choosing,onDismiss:{ if let next { pay(next) }; next = nil }) { PaySheet(m:m,now:m.trying(o)) { next = $0.id } }
        .alert("Cancel this order?",isPresented:$ask) {
            Button("Cancel order",role:.destructive) { Task { await m.send(["id":o.id,"status":"Cancelled"]) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("You haven’t paid, so there is nothing to give back.") }
    }
    private func pay(_ method: String) {
        guard !busy, !m.busy else { return }
        busy = true; m.problem = nil
        Task { m.problem = await m.pay(o.id,method); busy = false }
    }
}
/// The minutes and seconds left.
struct Left: View {
    let until: Double
    static func range(_ until: Double) -> ClosedRange<Date> { let now = Date.now; return now...max(now,Date(timeIntervalSince1970:until)) }
    var body: some View { Text(timerInterval:Self.range(until),countsDown:true).monospacedDigit() }
}
/// What was ordered, and when.
struct Summary: View {
    let o: Order
    let art: String
    var body: some View {
        HStack(alignment:.top,spacing:12) {
            Photo(id:art).frame(width:56,height:56).clipShape(soft)
            VStack(alignment:.leading,spacing:2) {
                Text("Order #\(o.id.prefix(8))").font(.strong)
                Text(o.summary).foregroundStyle(Color.muted)
                Text(o.placed).font(.small).foregroundStyle(Color.muted)
            }
        }.accessibilityElement(children:.combine)
    }
}
/// The photo of the food at the door.
struct Proof: View {
    let api: API
    let id: String
    @State private var photo: UIImage?
    @State private var failed = false
    @State private var tries = 0
    var body: some View {
        VStack(alignment:.leading,spacing:8) {
            Text("Left at your door").font(.strong)
            ZStack {
                if let photo { Image(uiImage:photo).resizable().scaledToFill().transition(.opacity).accessibilityLabel("Photo of your food at the door") }
                else if failed { Quiet(label:"Load the photo again",icon:"arrow.clockwise") { failed = false; tries += 1 }.padding(16) }
                else { ProgressView().accessibilityLabel("Loading the photo") }
            }.frame(maxWidth:.infinity).frame(height:240).background(Color.fill).clipShape(round)
        }
        .task(id:tries) {
            guard photo == nil else { return }
            do {
                let reply: [String:String] = try await api.request("proof/"+id)
                guard let data = Data(base64Encoded:reply["photo"] ?? ""), let image = UIImage(data:data) else { return failed = true }
                withAnimation(Motion.fade) { photo = image }
            } catch { if !Task.isCancelled { failed = true } }
        }
    }
}
