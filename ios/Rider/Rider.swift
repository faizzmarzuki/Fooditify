import SwiftUI

@main struct RiderApp: App {
    var body: some Scene { WindowGroup { Rider() } }
}

struct Rider: View {
    @StateObject private var m = Store()
    @Environment(\.scenePhase) private var phase
    @State private var pages: [String] = []
    /// An order or a delivery always comes first.
    private var busy: Bool { m.key.isEmpty || !m.open.isEmpty || m.trip != nil || m.delivered != nil }
    private var screen: String {
        m.key.isEmpty ? "key" : m.delivered != nil ? "done" : m.trip == nil && m.shift?.cleared == false && !m.online ? "papers" : "map"
    }
    var body: some View {
        VStack(spacing:0) {
            if m.offline { Offline(text:"No connection. Trying again…") }
            NavigationStack(path:$pages) {
                Swap(key:screen,alignment:.top) {
                    switch screen {
                    case "key": Welcome(m:m) { pages = ["key"] }
                    case "done": if let t = m.delivered { Delivered(m:m,t:t) { m.delivered = nil } }
                    case "papers": Papers(m:m) { pages = ["account"] }
                    default: Work(m:m) { pages = [$0] }
                    }
                }
                .toolbar(.hidden,for:.navigationBar)
                .navigationDestination(for:String.self) { page in
                    switch page {
                    case "key": KeyEntry(m:m)
                    case "pay": Pay(m:m) { pages.append("weeks") }
                    case "weeks": Statement(api:m.api,rider:true)
                    case "help": HelpPage(api:m.api,who:"rider")
                    default: Account(m:m) { pages.append("help") }
                    }
                }
            }
        }
        .app().animation(Motion.move,value:m.offline)
        .onChange(of:busy) { _,now in if now { pages = [] } }
        .onChange(of:m.key) { pages = [] }
        .onChange(of:phase,initial:true) { _,now in m.show(now != .background) }
        // Without a location offers only arrive while the app is open, so the screen stays on.
        .onChange(of:m.online && !m.located,initial:true) { _,on in UIApplication.shared.isIdleTimerDisabled = on }
    }
}

/// Follows the finger and acts only when dragged to the end. Returns if released early or refused.
private struct Slide: View {
    let label: String
    let busy: Bool
    let act: () -> Void
    @State private var at = 0.0
    @State private var sent = 0
    @GestureState private var held = false
    @Environment(\.dynamicTypeSize.isAccessibilitySize) private var big
    private let size = 64.0
    var body: some View {
        GeometryReader { g in
            let far = max(1,g.size.width-size)
            ZStack(alignment:.leading) {
                Color.fill
                round.fill(Color.mango).frame(width:at+size)
                Text(label).font(.strong).minimumScaleFactor(0.4).multilineTextAlignment(.center).lineLimit(2)
                    .padding(.leading,72).padding(.trailing,big ? 12 : 72).frame(maxWidth:.infinity).opacity(1-at/far*1.6)
                ZStack {
                    if busy { ProgressView().tint(Color.onMango) }
                    else { Image(systemName:"arrow.right").font(.title3.bold()).foregroundStyle(Color.onMango) }
                }.frame(width:size,height:size).offset(x:at)
            }
            .clipShape(round).contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance:4).updating($held) { _,held,_ in held = true }
                .onChanged { at = min(far,max(0,$0.translation.width)) }.onEnded { drag in
                if drag.translation.width > far*0.8 {
                    withAnimation(Motion.quick) { at = far }
                    sent += 1
                    act()
                }
            })
            // Also runs when the system interrupts the drag, so it never sticks partway.
            .onChange(of:held) { _,now in if !now && !busy { back() } }
        }
        .frame(height:size).allowsHitTesting(!busy)
        .onChange(of:busy) { _,now in if !now { back() } }
        .sensoryFeedback(.impact,trigger:sent)
        .accessibilityElement(children:.ignore).accessibilityLabel(label).accessibilityAddTraits(.isButton)
        .accessibilityAction { if !busy { act() } }
    }
    private func back() { withAnimation(Motion.move) { at = 0 } }
}

private struct Party: View {
    @ObservedObject var m: Store
    let t: Trip
    var body: some View {
        Together(api:m.api,id:t.id,me:"rider",status:t.status,people:m.people(t),rated:t.rated ?? [:],messages:t.messages ?? 0)
    }
}
extension Store {
    func people(_ t: Trip) -> [Person] {
        [Person(who:"buyer",name:t.name.flatMap { $0.isEmpty ? nil : $0 } ?? "Your customer",phone:t.phone ?? ""),Person(who:"staff",name:shop(t.shop)?.name ?? t.shop,phone:t.shopPhone ?? "")]
    }
}

/// Everything from waiting to the customer's door shares one map, which stays put while the sheet changes.
private struct Work: View {
    @ObservedObject var m: Store
    let go: (String) -> Void
    @State private var code = ""
    @State private var ask = false
    @State private var camera = false
    @State private var trouble = false
    @State private var prime = false
    /// Keeps the last trip while this page fades out after the delivery.
    @State private var last: Trip?
    @Environment(\.openURL) private var open
    var body: some View {
        let t = m.trip ?? (m.delivered != nil ? last : nil), offer = m.open.first
        let job = t != nil ? t!.carrying ? "deliver" : "collect" : m.note != nil ? "note" : offer != nil ? "offer"+offer!.id : m.online ? "online" : "offline"
        MapSheet(about:job) { inset in
            LiveMap(from:t?.from ?? offer?.from,to:t?.to,rider:m.here,walks:m.shift?.kind == "walker",path:t?.path,road:t?.road,going:t?.carrying == true,area:t == nil ? offer?.area : nil,inset:inset)
        } top: {
            if let t {
                Tool(icon:"arrow.triangle.turn.up.right.diamond.fill",label:t.carrying ? "Directions to the customer" : "Directions to the shop",floats:true) {
                    let shop = m.shop(t.shop)
                    // The pin, not the address, is the door.
                    open(directions(t.carrying ? t.to.map { "\($0[0]),\($0[1])" } ?? t.address ?? "" : (shop?.name ?? t.shop)+", "+(shop?.area ?? "")))
                }
            }
        } controls: {
            Problem(error:m.unsent && t != nil && !m.busy ? "Not sent yet. Keep Foodify open and we’ll send it when you have signal." : m.error)
            Swap(key:job+(t?.status == "Ready" ? "ready" : m.proof != nil ? "photo" : ""),alignment:.bottom) { VStack(spacing:8) {
                if let t {
                    if t.carrying { finish(t) }
                    else if t.status == "Ready" {
                        Entry(label:"4-digit pickup code",text:Binding(get:{ code },set:{ code = String($0.filter { $0.isASCII && $0.isNumber }.prefix(4)) }),font:.heading.monospacedDigit(),keys:.numberPad)
                        Big(label:"Collect order",enabled:code.count == 4,busy:m.busy) { m.collect(t,code) }
                    } else { Mark(text:"Still cooking. We’ll tell you when it’s packed.",good:nil).frame(maxWidth:.infinity,alignment:.leading) }
                    HStack {
                        if t.carrying && t.leave != true && m.proof == nil { Plain(label:"Add a photo",enabled:!m.busy) { camera = true } }
                        Plain(label:"Problem",enabled:!m.busy) { m.error = nil; trouble = true }
                    }
                } else if let note = m.note {
                    if note.rest {
                        Big(label:"Go offline",busy:m.busy) { m.online(false) }
                        Plain(label:"Keep looking for orders",enabled:!m.busy) { m.note = nil }
                    } else { Quiet(label:m.open.isEmpty ? "Keep looking" : "See the next order") { m.note = nil } }
                } else if let offer {
                    Slide(label:"Slide to accept",busy:m.busy) { m.accept(offer) }
                    HStack {
                        Plain(label:"Go offline",enabled:!m.busy) { m.online(false) }
                        Plain(label:m.open.count > 1 ? "Pass · \(m.open.count-1) more" : "Pass",enabled:!m.busy) { m.pass(offer) }
                    }
                } else if m.online {
                    if m.skipped > 0 { Quiet(label:"Show \(m.skipped) passed "+(m.skipped == 1 ? "order" : "orders")) { m.review() } }
                    Quiet(label:"Go offline",enabled:!m.busy) { m.online(false) }
                } else { Slide(label:"Slide to go online",busy:m.busy) { if m.access == .notDetermined { prime = true } else { m.online(true) } } }
            } }
        } sheet: {
            Swap(key:job) { VStack(alignment:.leading,spacing:16) {
                if let t { if t.carrying { deliver(t) } else { collect(t) } }
                else if let note = m.note { Title(title:note.title,detail:note.detail) }
                else if let offer { card(offer) }
                else { waiting }
            }.fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity,alignment:.leading) }
        }
        .sensoryFeedback(trigger:job) { _,new in new.hasPrefix("offer") ? .impact(weight:.heavy) : nil }
        .sensoryFeedback(.impact,trigger:t?.status == "Ready")
        .onChange(of:m.trip,initial:true) { old,new in
            if new != nil { last = new }
            if old?.id != new?.id { code = ""; camera = false; trouble = false }
        }
        // Long enough to read, and the next order never slips under a finger that was accepting this one.
        .task(id:m.note) {
            guard let note = m.note, !note.rest else { return }
            AccessibilityNotification.Announcement(note.title+". "+note.detail).post()
            guard (try? await Task.sleep(for:.seconds(5))) != nil else { return }
            m.note = nil
        }
        .camera($camera) { m.snap($0) }
        // Says why, before the phone asks its own two questions.
        .sheet(isPresented:$prime) {
            Page {
                Art(name:"location-permission").frame(maxWidth:.infinity).frame(height:200).padding(.top,16)
                Title(title:"Your phone will ask two things",detail:"Allow both to get orders all through your shift.")
                leg("location.fill","Location","So shops and customers can follow their food. Only while you’re online.")
                leg("bell.fill","Notifications","So you hear new orders while using other apps.")
            } controls: {
                Big(label:"Continue") { prime = false; m.online(true) }
                Plain(label:"Not now") { prime = false }
            }.app().presentationDragIndicator(.visible)
        }
        .sheet(isPresented:$trouble) { if let t = m.trip { Trouble(m:m,t:t) } }
        .alert("Hand this order back?",isPresented:$ask) {
            Button("Hand back",role:.destructive) { if let t = m.trip { m.handBack(t) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("Another rider can then take it.") }
    }
    @ViewBuilder private var waiting: some View {
        Title(title:m.online ? "Looking for orders" : "Hi, "+(m.shift?.name ?? ""),detail:m.working ? "You can use other apps. We’ll alert you to new orders."
            : m.online ? "Keep Foodify open. New orders appear here." : "Go online when you’re ready to deliver.")
        silence
        if let due = m.shift?.due {
            VStack(alignment:.leading,spacing:12) {
                Mark(text:due,good:false)
                Text("You can’t take new orders once a document has run out.")
                Quiet(label:"Send a new one") { go("account") }
            }.panel()
        }
        VStack(spacing:0) {
            Item(icon:"banknote",title:"Trips and pay") { go("pay") }
            Divider()
            Item(icon:"person",title:"Account and help") { go("account") }
        }
        Text("Your location is shared while you’re online, even in other apps. The shop sees it once you accept an order, and the customer only while you carry their food.")
            .font(.small).foregroundStyle(Color.muted)
    }
    /// What the phone keeps Foodify from doing.
    @ViewBuilder private var silence: some View {
        if m.online && (!m.located || m.alerts == .denied) {
            VStack(alignment:.leading,spacing:12) {
                Mark(text:!m.located ? "Location is off" : "Notifications are off",good:false)
                Text(!m.located ? "Customers can’t follow their food, and orders stop when you leave Foodify." : "You won’t hear new orders while using other apps.")
                Quiet(label:"Turn on in Settings") { open(URL(string:UIApplication.openSettingsURLString)!) }
            }.panel()
        }
    }
    @ViewBuilder private func card(_ o: Offer) -> some View {
        let shop = m.shop(o.shop)
        VStack(alignment:.leading,spacing:0) {
            Text("New order. You earn").foregroundStyle(Color.muted)
            Text(rm(o.pay)).font(.display)
        }.accessibilityElement(children:.combine)
        leg("storefront.fill",o.away.map { "\($0.formatted()) km to "+(shop?.name ?? o.shop) } ?? shop?.name ?? o.shop,shop?.area ?? "")
        leg("house.fill",o.km.map { "Then \($0.formatted()) km to the door" } ?? "Then to the customer’s door",o.area == nil ? "You see the address once you accept" : "Inside the circle on the map")
        if let cash = o.cash {
            if cash > 0 { leg("banknote.fill","Collect "+rm(cash),"In cash, at the door") } else { Mark(text:"Paid online",good:true) }
        }
        Divider()
        place(o.photo ?? o.shop,o.status == "Ready" ? "Packed and ready" : "Still cooking",o.summary)
    }
    private func leg(_ icon: String,_ text: String,_ detail: String) -> some View {
        HStack(spacing:12) {
            Image(systemName:icon).font(.title3).frame(width:28)
            VStack(alignment:.leading,spacing:0) {
                Text(text).font(.head)
                if !detail.isEmpty { Text(detail).foregroundStyle(Color.muted) }
            }
        }.accessibilityElement(children:.combine)
    }
    @ViewBuilder private func collect(_ t: Trip) -> some View {
        let shop = m.shop(t.shop), name = shop?.name ?? t.shop, ready = t.status == "Ready"
        Title(title:(ready ? "Collect from " : "Head to ")+name,detail:ready ? "Packed and ready. Ask the shop for the pickup code." : shop?.area ?? "")
        Party(m:m,t:t)
        Divider()
        place(t.photo ?? t.shop,"Order #"+t.id.prefix(8),t.summary)
        VStack(alignment:.leading,spacing:0) {
            Text("Then deliver to").foregroundStyle(Color.muted)
            Text(t.address ?? "").font(.strong)
        }.accessibilityElement(children:.combine)
        Item(icon:"person",title:"Account and help") { go("account") }
        Item(icon:"xmark",title:"Hand this order back",danger:true) { if !m.busy { ask = true } }
    }
    /// The last step. Food left at a door needs its photo first.
    @ViewBuilder private func finish(_ t: Trip) -> some View {
        if let photo = m.proof.flatMap(UIImage.init) {
            HStack(spacing:12) {
                Image(uiImage:photo).resizable().scaledToFill().frame(width:96,height:96).clipShape(soft).accessibilityLabel("Your photo of the food")
                Quiet(label:"Retake",icon:"camera.fill",enabled:!m.busy) { camera = true }
            }
        }
        if t.leave == true && m.proof == nil { Big(label:"Take a photo at the door") { camera = true } }
        else { Slide(label:"Slide when delivered",busy:m.busy) { m.deliver(t) } }
    }
    @ViewBuilder private func deliver(_ t: Trip) -> some View {
        if let kind = t.problem.flatMap(Mishap.init) {
            VStack(alignment:.leading,spacing:4) {
                Text("Help is on the way").font(.strong)
                Text("You told us \(kind.told(m.shift?.kind == "walker")). Keep the food with you for now. If it works out, finish the delivery as usual.")
            }.panel()
        }
        silence
        VStack(alignment:.leading,spacing:2) {
            Text("Deliver to "+(t.name ?? "")).foregroundStyle(Color.muted)
            Text(t.address ?? "").font(.heading)
        }.accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
        if t.leave == true { leg("door.left.hand.closed","Leave it at the door","Then take a photo, so they can find it") }
        if let note = t.note, !note.isEmpty { Text("“\(note)”").font(.strong).padding(12).frame(maxWidth:.infinity,alignment:.leading).background(Color.fill,in:soft) }
        if t.collect > 0 {
            VStack(alignment:.leading,spacing:0) {
                Text("Collect in cash").foregroundStyle(Color.muted)
                Text(rm(t.collect)).font(.display)
            }.accessibilityElement(children:.combine)
        } else { Mark(text:"Paid online",good:true) }
        Divider()
        Party(m:m,t:t)
        Divider()
        place(t.photo ?? t.shop,"Order #"+t.id.prefix(8),t.summary)
        Item(icon:"person",title:"Account and help") { go("account") }
    }
    private func place(_ photo: String,_ name: String,_ detail: String) -> some View {
        HStack(spacing:12) {
            Photo(id:photo).frame(width:56,height:56).clipShape(soft)
            VStack(alignment:.leading,spacing:2) {
                Text(name).font(.strong)
                Text(detail).foregroundStyle(Color.muted)
            }
        }.accessibilityElement(children:.combine)
    }
}
/// Turn by turn belongs to the phone's own map app.
private func directions(_ to: String) -> URL {
    var link = URLComponents(string:"https://maps.apple.com/")!
    link.queryItems = [.init(name:"daddr",value:to)]
    return link.url!
}
private struct Delivered: View {
    @ObservedObject var m: Store
    let t: Trip
    let next: () -> Void
    @State private var shown = false
    var body: some View {
        Page {
            Tick()
            Title(title:"Delivered",detail:"Nice work. The customer can no longer see your location.")
            VStack(alignment:.leading,spacing:0) {
                Text("You earned").foregroundStyle(Color.muted)
                Text(rm(t.pay ?? 0)).font(.display)
            }.accessibilityElement(children:.combine)
            if t.collect > 0 { Ends { Text("Cash you collected") } end: { Text(rm(t.collect)).font(.strong) } }
            Divider()
            Party(m:m,t:t)
        } controls: { Big(label:"Find the next order",tap:next) }
        .onAppear { shown = true }.sensoryFeedback(.success,trigger:shown)
    }
}
