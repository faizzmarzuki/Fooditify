import SwiftUI
import PhotosUI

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
                    case "key": SignIn(m:m)
                    case "done": if let t = m.delivered { Delivered(m:m,t:t) { m.delivered = nil } }
                    case "papers": Papers(m:m)
                    default: Work(m:m) { pages = ["pay"] }
                    }
                }
                .toolbar(.hidden,for:.navigationBar)
                .navigationDestination(for:String.self) { _ in Trips(m:m) }
            }
        }
        .app().animation(Motion.move,value:m.offline)
        .onChange(of:busy) { _,now in if now { pages = [] } }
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
    private let size = 64.0
    var body: some View {
        GeometryReader { g in
            let far = max(1,g.size.width-size)
            ZStack(alignment:.leading) {
                Color.fill
                round.fill(Color.mango).frame(width:at+size)
                Text(label).font(.strong).minimumScaleFactor(0.6).multilineTextAlignment(.center).lineLimit(2)
                    .padding(.horizontal,72).frame(maxWidth:.infinity).opacity(1-at/far*1.6)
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

private struct SignIn: View {
    @ObservedObject var m: Store
    @State private var key = ""
    var body: some View {
        Page {
            Wordmark().frame(width:120,height:46)
            Art(name:"rider-documents").frame(maxWidth:.infinity).frame(height:200)
            Title(title:"Welcome, rider",detail:"Paste the rider key your Foodify admin gave you.")
            Entry(label:"Rider key",text:$key).autocorrectionDisabled().textInputAutocapitalization(.never)
        } controls: {
            Problem(error:m.error)
            Big(label:"Sign in",enabled:!key.isEmpty,busy:m.busy) { m.signIn(key) }
        }
    }
}
private struct Party: View {
    @ObservedObject var m: Store
    let t: Trip
    var body: some View {
        Together(api:m.api,id:t.id,me:"rider",status:t.status,people:[Person(who:"buyer",name:t.name.flatMap { $0.isEmpty ? nil : $0 } ?? "Your customer",phone:t.phone ?? ""),
            Person(who:"staff",name:m.shop(t.shop)?.name ?? t.shop,phone:t.shopPhone ?? "")],rated:t.rated ?? [:],messages:t.messages ?? 0)
    }
}

private let papers = [("ic","MyKad"),("selfie","Photo of your face"),("licence","Driving licence"),("roadtax","Road tax"),("insurance","Insurance cover note")]
/// Everything a rider or walker must send before going online.
private struct Papers: View {
    @ObservedObject var m: Store
    @State private var phone = ""
    var body: some View {
        let me = m.shift, missing = me?.missing ?? []
        let needed = papers.filter { me?.kind != "walker" || ["ic","selfie"].contains($0.0) }
        Page {
            Title(title:"Get ready to deliver",detail:"Foodify checks these before you can go online as a \(me?.kind ?? "rider").")
            Steps(count:needed.count+1,now:needed.filter { !missing.contains($0.0) }.count+(me?.phone?.isEmpty == false ? 1 : 0)-1)
            VStack(alignment:.leading,spacing:8) {
                Subhead("Phone number")
                Text("Customers and shops can call it during a delivery.").foregroundStyle(Color.muted)
                Entry(label:"Phone number",text:$phone,keys:.phonePad)
            }
            VStack(alignment:.leading,spacing:0) {
                Subhead("Documents")
                ForEach(needed,id:\.0) { doc,name in
                    if doc != needed.first?.0 { Divider() }
                    Document(m:m,doc:doc,name:name,paper:me?.papers?[doc],missing:missing.contains(doc))
                }
            }
        } controls: {
            Problem(error:m.error)
            if phone != me?.phone ?? "" { Big(label:"Save number",busy:m.busy) { m.phone(phone) } }
            Plain(label:"Sign out",enabled:!m.busy) { m.signOut() }
        }.onChange(of:me?.phone,initial:true) { phone = me?.phone ?? "" }
    }
}
private struct Document: View {
    @ObservedObject var m: Store
    let doc, name: String
    let paper: Paper?
    let missing: Bool
    @State private var pick: PhotosPickerItem?
    /// The photo just chosen, until its date is given.
    @State private var photo: Data?
    @State private var ask = false
    @State private var until = Date.now
    var body: some View {
        let words = VStack(alignment:.leading,spacing:2) {
            Text(name).font(.strong)
            if paper == nil { Text("Not sent yet").font(.label).foregroundStyle(Color.muted) }
            else if !missing { Mark(text:"Approved"+(paper?.until.map { " until "+$0 } ?? ""),good:true) }
            else if paper?.state == "waiting" { Mark(text:"Being checked",good:nil) }
            else { Mark(text:paper?.state == "ok" ? "Expired, send a new one" : "Not accepted, send a clearer photo",good:false) }
        }
        let button = PhotosPicker(selection:$pick,matching:.images) { Quiet.face("Add photo","camera.fill",false) }.buttonStyle(Press()).disabled(m.busy).accessibilityLabel("Add photo, "+name)
        Group {
            if missing && paper?.state != "waiting" {
                // The button drops below when the text is large.
                ViewThatFits(in:.horizontal) { HStack { words; Spacer(minLength:8); button.fixedSize() }; VStack(alignment:.leading,spacing:8) { words; button } }
            } else { words }
        }
        .frame(maxWidth:.infinity,alignment:.leading).padding(.vertical,14)
        .task(id:pick) {
            guard let chosen = pick else { return }
            let data = try? await chosen.loadTransferable(type:Data.self)
            // One that runs out needs its date before it is sent.
            if data != nil && ["licence","roadtax","insurance"].contains(doc) { photo = data; ask = true } else { m.paper(doc,data,until:nil) }
            pick = nil
        }
        .sheet(isPresented:$ask) {
            Page {
                Title(title:"When does it expire?",detail:name).padding(.top,16)
                DatePicker("Expires on",selection:$until,in:Date.now...,displayedComponents:.date).datePickerStyle(.graphical)
            } controls: {
                // Today is only the starting value, so sending needs a later date.
                Big(label:"Send",enabled:!Calendar.current.isDateInToday(until)) { m.paper(doc,photo,until:until.formatted(Certificate.plain)); ask = false }
                Plain(label:"Cancel") { ask = false }
            }.app().presentationDragIndicator(.visible)
        }
    }
}
private struct Trips: View {
    @ObservedObject var m: Store
    var body: some View {
        Page {
            Text("What you earned from deliveries.").foregroundStyle(Color.muted)
            Takings(week:m.week?.map { DayTotal(orders:$0.orders,total:$0.pay ?? 0) },offline:m.offline,unit:"trip",art:"rider-earnings",hint:"A trip counts once you deliver it.")
            if let week = m.week, let today = week.last, week.contains(where:{ $0.orders > 0 }) {
                VStack(alignment:.leading,spacing:12) {
                    Text("Cash you collected").font(.strong)
                    Ends("Today",rm(today.total))
                    Ends("This week",rm(week.map(\.total).reduce(0,+)))
                    Text("This is separate from your pay.").font(.small).foregroundStyle(Color.muted)
                }.panel()
            }
        }
        .navigationTitle("Trips and pay")
        .task { while !Task.isCancelled { await m.count(); try? await Task.sleep(for:.seconds(60)) } }
    }
}

/// Everything from waiting to the customer's door shares one map, which stays put while the sheet changes.
private struct Work: View {
    @ObservedObject var m: Store
    let pay: () -> Void
    @State private var code = ""
    @State private var ask = false
    /// Keeps the last trip while this page fades out after the delivery.
    @State private var last: Trip?
    @Environment(\.openURL) private var open
    var body: some View {
        let t = m.trip ?? (m.delivered != nil ? last : nil), offer = m.open.first
        let job = t != nil ? t!.carrying ? "deliver" : "collect" : offer != nil ? "offer"+offer!.id : m.online ? "online" : "offline"
        MapSheet(about:job) { inset in
            LiveMap(from:t?.from ?? offer?.from,to:t?.to,rider:m.here,walks:m.shift?.kind == "walker",path:t?.path,road:t?.road,going:t?.carrying == true,inset:inset)
        } top: {
            if let t {
                Tool(icon:"arrow.triangle.turn.up.right.diamond.fill",label:t.carrying ? "Directions to the customer" : "Directions to the shop",floats:true) {
                    let shop = m.shop(t.shop)
                    // The pin, not the address, is the door.
                    open(directions(t.carrying ? t.to.map { "\($0[0]),\($0[1])" } ?? t.address ?? "" : (shop?.name ?? t.shop)+", "+(shop?.area ?? "")))
                }
            }
        } controls: {
            Problem(error:m.error)
            Swap(key:job+(t?.status == "Ready" ? "ready" : ""),alignment:.bottom) { VStack(spacing:8) {
                if let t {
                    if t.carrying { Slide(label:"Slide when delivered",busy:m.busy) { m.deliver(t) } }
                    else if t.status == "Ready" {
                        Entry(label:"4-digit pickup code",text:Binding(get:{ code },set:{ code = String($0.filter { $0.isASCII && $0.isNumber }.prefix(4)) }),font:.heading.monospacedDigit(),keys:.numberPad)
                        Big(label:"Collect order",enabled:code.count == 4,busy:m.busy) { m.collect(t,code) }
                    } else { Mark(text:"Still cooking. We’ll tell you when it’s packed.",good:nil).frame(maxWidth:.infinity,alignment:.leading) }
                } else if let offer {
                    Slide(label:"Slide to accept",busy:m.busy) { m.accept(offer) }
                    HStack {
                        Plain(label:"Go offline",enabled:!m.busy) { m.online(false) }
                        Plain(label:m.open.count > 1 ? "Pass · \(m.open.count-1) more" : "Pass",enabled:!m.busy) { m.pass(offer) }
                    }
                } else if m.online {
                    if m.skipped > 0 { Quiet(label:"Show \(m.skipped) passed "+(m.skipped == 1 ? "order" : "orders")) { m.review() } }
                    Quiet(label:"Go offline",enabled:!m.busy) { m.online(false) }
                } else { Slide(label:"Slide to go online",busy:m.busy) { m.online(true) } }
            } }
        } sheet: {
            Swap(key:job) { VStack(alignment:.leading,spacing:16) {
                if let t { if t.carrying { deliver(t) } else { collect(t) } }
                else if let offer { card(offer) }
                else { waiting }
            }.frame(maxWidth:.infinity,alignment:.leading) }
        }
        .sensoryFeedback(trigger:job) { _,new in new.hasPrefix("offer") ? .impact(weight:.heavy) : nil }
        .sensoryFeedback(.impact,trigger:t?.status == "Ready")
        .onChange(of:m.trip,initial:true) { old,new in
            if new != nil { last = new }
            if old?.id != new?.id { code = "" }
        }
        .alert("Hand this order back?",isPresented:$ask) {
            Button("Hand back",role:.destructive) { if let t = m.trip { m.handBack(t) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("Another rider can then take it.") }
    }
    @ViewBuilder private var waiting: some View {
        Title(title:m.online ? "Looking for orders" : "Hi, "+(m.shift?.name ?? ""),detail:m.working ? "You can use other apps. We’ll alert you to new orders."
            : m.online ? "Keep Foodify open. New orders appear here." : "Go online when you’re ready to deliver.")
        if m.online && !(m.located && m.notified) {
            VStack(alignment:.leading,spacing:12) {
                Mark(text:!m.located ? "Location is off" : "Notifications are off",good:false)
                Text(!m.located ? "Customers can’t follow their food, and orders stop when you leave Foodify." : "You won’t hear new orders while using other apps.")
                Quiet(label:"Turn on in Settings") { open(URL(string:UIApplication.openSettingsURLString)!) }
            }.panel()
        }
        VStack(spacing:0) {
            Item(icon:"banknote",title:"Trips and pay",tap:pay)
            if !m.online { Divider(); Item(icon:"rectangle.portrait.and.arrow.right",title:"Sign out") { if !m.busy { m.signOut() } } }
        }
        Text("Your location is shared while you’re online, even in other apps. The shop sees it once you accept an order, and the customer only while you carry their food.")
            .font(.small).foregroundStyle(Color.muted)
    }
    @ViewBuilder private func card(_ o: Offer) -> some View {
        VStack(alignment:.leading,spacing:0) {
            Text("New order").font(.strong)
            Text(rm(o.pay)).font(.display)
            Text("You earn"+(o.km.map { "  ·  \($0.formatted()) km to the customer" } ?? "")).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine)
        Divider()
        place(o.photo ?? o.shop,m.shop(o.shop)?.name ?? o.shop,m.shop(o.shop)?.area ?? "")
        Mark(text:o.status == "Ready" ? "Packed and ready" : "Still cooking",good:o.status == "Ready" ? true : nil)
        Text(o.summary).foregroundStyle(Color.muted)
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
        Item(icon:"xmark",title:"Hand this order back",danger:true) { if !m.busy { ask = true } }
    }
    @ViewBuilder private func deliver(_ t: Trip) -> some View {
        Title(title:"Deliver to "+(t.name ?? ""),detail:t.address ?? "")
        if let note = t.note, !note.isEmpty { Text("“\(note)”").font(.strong).padding(12).frame(maxWidth:.infinity,alignment:.leading).background(Color.fill,in:soft) }
        Ends { Text("Collect in cash") } end: { Text(rm(t.total)).font(.heading) }
        Divider()
        Party(m:m,t:t)
        Divider()
        place(t.photo ?? t.shop,"Order #"+t.id.prefix(8),t.summary)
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
            Ends { Text("Cash you collected") } end: { Text(rm(t.total)).font(.strong) }
            Divider()
            Party(m:m,t:t)
        } controls: { Big(label:"Find the next order",tap:next) }
        .onAppear { shown = true }.sensoryFeedback(.success,trigger:shown)
    }
}
