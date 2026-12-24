import SwiftUI
import PhotosUI

@main struct RiderApp: App {
    var body: some Scene {
        WindowGroup { Rider() }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}

struct Rider: View {
    @StateObject var m: Store
    init(store: Store? = nil) { _m = StateObject(wrappedValue:store ?? Store()) }
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var calm
    @State private var cash = false
    /// An order or a delivery always comes first.
    private var busy: Bool { m.key.isEmpty || !m.open.isEmpty || m.trip != nil || m.delivered != nil }
    private var screen: String {
        if m.key.isEmpty { return "key" }
        if m.delivered != nil { return "done" }
        guard let trip = m.trip else { return m.shift?.cleared == false && !m.online ? "papers" : cash && !busy ? "cash" : "home" }
        return trip.carrying ? "deliver" : "collect"
    }
    var body: some View {
        VStack(spacing:0) {
            if m.offline {
                Text("No connection. Trying again…").bold().foregroundStyle(Color.sambal)
                    .frame(maxWidth:.infinity).padding(12).background(Color.cream)
            }
            ZStack {
                Group {
                    if m.key.isEmpty { SignIn(m:m) }
                    else if let done = m.delivered { Delivered(m:m,t:done) { m.delivered=nil } }
                    else if let trip = m.trip {
                        if trip.carrying { Deliver(m:m,t:trip) } else { Collect(m:m,t:trip) }
                    } else if screen == "papers" { Papers(m:m) }
                    else if screen == "cash" { Trips(m:m) { cash = false } }
                    else { Home(m:m) { cash = true } }
                }
                .id(screen)
                .transition(calm ? .opacity : .asymmetric(insertion:.move(edge:.trailing).combined(with:.opacity),removal:.opacity))
            }.frame(maxWidth:650).frame(maxWidth:.infinity,maxHeight:.infinity)
            .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:screen)
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .onChange(of:busy) { _,now in if now { cash = false } }
        .onChange(of:phase,initial:true) { _,now in m.show(now != .background) }
        #if os(iOS)
        // Without a location offers only arrive while the app is open, so the screen stays on.
        .onChange(of:m.online && !m.located,initial:true) { _,on in UIApplication.shared.isIdleTimerDisabled = on }
        #endif
    }
}

private struct Place: View {
    let photo, name, detail: String
    var body: some View {
        HStack(spacing:12) {
            Photo(id:photo).frame(width:72,height:64).clipShape(RoundedRectangle(cornerRadius:15))
            VStack(alignment:.leading,spacing:3) {
                Text(name).font(.title3.bold())
                Text(detail).foregroundStyle(Color.muted)
            }
        }.accessibilityElement(children:.combine)
    }
}
/// Follows the finger and acts only when dragged to the end. Springs back if released early or refused.
private struct Slide: View {
    let label: String
    let busy: Bool
    let act: () -> Void
    @State private var at = 0.0
    @State private var sent = 0
    @GestureState private var held = false
    @Environment(\.accessibilityReduceMotion) private var calm
    private let size = 76.0
    var body: some View {
        GeometryReader { g in
            let far = max(1,g.size.width-size)
            ZStack(alignment:.leading) {
                Capsule().fill(Color.line)
                Capsule().fill(Color.mango).frame(width:max(size,at+size))
                Text(label).font(.headline).minimumScaleFactor(0.6).multilineTextAlignment(.center).lineLimit(2)
                    .padding(.leading,84).padding(.trailing,20).frame(maxWidth:.infinity).opacity(1-at/far*1.6)
                Circle().fill(Color.onMango).padding(7).frame(width:size,height:size)
                    .overlay {
                        if busy { ProgressView().controlSize(.small).tint(Color.mango).environment(\.colorScheme,.dark) }
                        else { Image(systemName:"arrow.right").font(.title2.bold()).foregroundStyle(Color.mango) }
                    }.offset(x:at)
            }
            .contentShape(Capsule())
            .gesture(DragGesture(minimumDistance:4).updating($held) { _,held,_ in held = true }
                .onChanged { at = min(far,max(0,$0.translation.width)) }.onEnded { drag in
                if drag.translation.width > far*0.8 {
                    withAnimation(Motion.snap) { at = far }
                    sent += 1
                    act()
                }
            })
            // Also runs when the system interrupts the drag, so the knob never sticks partway.
            .onChange(of:held) { _,now in if !now && !busy { back() } }
        }
        .frame(height:size).allowsHitTesting(!busy)
        .onChange(of:busy) { _,now in if !now { back() } }
        .sensoryFeedback(.impact,trigger:sent)
        .accessibilityElement(children:.ignore).accessibilityLabel(label).accessibilityAddTraits(.isButton)
        .accessibilityAction { if !busy { act() } }
    }
    private func back() { withAnimation(calm ? .easeOut(duration:0.2) : Motion.pop) { at = 0 } }
}

private struct SignIn: View {
    @ObservedObject var m: Store
    @State private var key = ""
    var body: some View {
        Page {
            Wordmark().frame(width:150,height:58)
            Drift { Art(name:"rider-documents") }.frame(maxWidth:.infinity).frame(height:230)
            Title(title:"Welcome, rider",detail:"Paste the rider key your Foodify admin gave you.")
            TextField("Rider key",text:$key).autocorrectionDisabled()
            #if os(iOS)
                .textInputAutocapitalization(.never)
            #endif
                .modifier(Entry())
        } controls: {
            Problem(error:m.error,fails:m.fails)
            Big(label:m.busy ? "Checking…" : "Sign in",enabled:!key.isEmpty && !m.busy) { m.signIn(key) }
        }
    }
}

private struct Party: View {
    @ObservedObject var m: Store
    let t: Trip
    var body: some View {
        Together(api:m.api,id:t.id,me:"rider",status:t.status,people:[Person(who:"buyer",name:t.name ?? "the customer",phone:t.phone ?? ""),
            Person(who:"staff",name:m.shop(t.shop)?.name ?? t.shop,phone:t.shopPhone ?? "")],rated:t.rated ?? [:],messages:t.messages ?? 0)
    }
}
private let papers = [("ic","MyKad"),("selfie","Photo of your face"),("licence","Driving licence"),("roadtax","Road tax"),("insurance","Insurance cover note")]
/// Everything a rider or walker must send before going online.
private struct Papers: View {
    @ObservedObject var m: Store
    @State private var phone = ""
    var body: some View {
        let me = m.shift
        Page {
            Title(title:"Get ready to deliver",detail:"Foodify checks these before you can go online as a \(me?.kind ?? "rider").")
            VStack(alignment:.leading,spacing:8) {
                Text("Phone number").font(.title3.bold())
                Text("Customers and shops can call it during a delivery.").foregroundStyle(Color.muted)
                TextField("Phone number",text:$phone)
                #if os(iOS)
                    .keyboardType(.phonePad)
                #endif
                    .modifier(Entry())
                if phone != me?.phone ?? "" { Big(label:"Save number",enabled:!m.busy) { m.phone(phone) } }
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            ForEach(papers.filter { me?.kind != "walker" || ["ic","selfie"].contains($0.0) },id:\.0) { doc,name in
                Document(m:m,doc:doc,name:name,paper:me?.papers?[doc],missing:me?.missing.contains(doc) == true)
            }
        } controls: {
            Problem(error:m.error,fails:m.fails)
            Button("Sign out") { m.signOut() }.foregroundStyle(Color.muted).frame(minHeight:48).disabled(m.busy)
        }.onChange(of:me?.phone,initial:true) { phone = me?.phone ?? "" }
    }
}
private struct Document: View {
    @ObservedObject var m: Store
    let doc, name: String
    let paper: Paper?
    let missing: Bool
    @State private var pick: PhotosPickerItem?
    @State private var until = Date.now
    private var dated: Bool { ["licence","roadtax","insurance"].contains(doc) }
    var body: some View {
        VStack(alignment:.leading,spacing:8) {
            Text(name).font(.title3.bold())
            if !missing { Text("✓ Approved"+(paper?.until.map { " until "+$0 } ?? "")).bold().foregroundStyle(Color.pandan) }
            else if paper?.state == "waiting" { Text("Waiting for Foodify to check it").bold().foregroundStyle(Color.muted) }
            else {
                if let paper { Text(paper.state == "ok" ? "Expired. Send a new one." : "Not accepted. Send a clearer or newer photo.").bold().foregroundStyle(Color.sambal) }
                else { Text("Not sent yet").foregroundStyle(Color.muted) }
                // The date goes with the photo, so it is chosen first.
                if dated { DatePicker("Expires on",selection:$until,in:Date.now...,displayedComponents:.date) }
                PhotosPicker(selection:$pick,matching:.images) {
                    Text("Choose a photo").fontWeight(.semibold).frame(maxWidth:.infinity,minHeight:52)
                        .overlay { Capsule().stroke(Color.muted,lineWidth:1) }.contentShape(Rectangle())
                }.buttonStyle(Press()).disabled(m.busy)
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .task(id:pick) {
            guard let chosen = pick else { return }
            m.paper(doc,try? await chosen.loadTransferable(type:Data.self),until:dated ? until.formatted(Certificate.plain) : nil)
            pick = nil
        }
    }
}
private struct Trips: View {
    @ObservedObject var m: Store
    let back: () -> Void
    var body: some View {
        Page {
            Title(title:"Trips and pay",detail:"What you earned from deliveries.")
            if let week = m.week, let today = week.last, week.contains(where:{ $0.orders > 0 }) {
                VStack(alignment:.leading,spacing:4) {
                    Text("Cash you collected from customers").bold()
                    Text("Today "+rm(today.total)+"  ·  This week "+rm(week.map(\.total).reduce(0,+)))
                    Text("This is separate from your pay.").foregroundStyle(Color.muted)
                }.frame(maxWidth:.infinity,alignment:.leading).panel()
            }
            Takings(week:m.week?.map { DayTotal(orders:$0.orders,total:$0.pay ?? 0) },offline:m.offline,unit:"trip",art:"rider-earnings",hint:"A trip counts once you deliver it.")
        } controls: { Quiet(label:"Back",tap:back) }
        .task { while !Task.isCancelled { await m.count(); try? await Task.sleep(for:.seconds(60)) } }
    }
}
private struct Home: View {
    @ObservedObject var m: Store
    let cash: () -> Void
    private var online: Bool { m.online }
    @Environment(\.openURL) private var open
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let offer = m.open.first
        Page {
            HStack {
                Wordmark().frame(width:120,height:46)
                Spacer()
                Text(online ? "● Online" : "○ Offline").bold().foregroundStyle(online ? Color.pandan : Color.muted)
            }
            if offer != nil { Title(title:"New order",detail:"First rider to accept gets it.") }
            else if online { Title(title:"Looking for orders",detail:m.working ? "You can use other apps. We’ll alert you to new orders." : "Keep Foodify open. New orders appear here.") }
            else { Title(title:"Hi, "+(m.shift?.name ?? ""),detail:"Go online when you’re ready to deliver.") }
            Drift { Art(name:"rider-waiting") }
                .background { if online { Radar() } }
                .frame(maxWidth:.infinity).frame(height:offer != nil ? 170 : 270)
            #if os(iOS)
            if online && !(m.located && m.notified) {
                VStack(alignment:.leading,spacing:10) {
                    Text(!m.located ? "Location is off. Customers can’t follow their food, and orders stop when you leave Foodify."
                         : "Notifications are off, so you won’t hear new orders while using other apps.")
                    Quiet(label:"Turn on in Settings") { open(URL(string:UIApplication.openSettingsURLString)!) }
                }.panel()
            } else { privacy }
            #else
            privacy
            #endif
        } controls: {
            Problem(error:m.error,fails:m.fails)
            ZStack(alignment:.bottom) {
                if let offer {
                    card(offer).id(offer.id).transition(calm ? .opacity : .move(edge:.bottom).combined(with:.opacity))
                } else if online {
                    VStack(spacing:10) {
                        if m.skipped > 0 { Quiet(label:"Show \(m.skipped) passed "+(m.skipped == 1 ? "order" : "orders")) { m.review() } }
                        Quiet(label:"Trips and pay",tap:cash)
                        Quiet(label:"Go offline") { m.online(false) }
                    }.transition(.opacity)
                } else {
                    VStack(spacing:10) {
                        Slide(label:"Slide to go online",busy:m.busy) { m.online(true) }
                        Quiet(label:"Trips and pay",tap:cash)
                        Button("Sign out") { m.signOut() }.foregroundStyle(Color.muted).frame(minHeight:48).disabled(m.busy)
                    }.transition(.opacity)
                }
            }
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:offer?.id)
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:online)
        .sensoryFeedback(trigger:offer?.id) { _,new in new == nil ? nil : .impact(weight:.heavy) }
    }
    private var privacy: some View {
        Text("Your location is shared while you’re online, even in other apps. The shop sees it once you accept an order, and the customer only while you carry their food.")
            .font(.subheadline).foregroundStyle(Color.muted)
    }
    private func card(_ o: Offer) -> some View {
        VStack(alignment:.leading,spacing:12) {
            Place(photo:o.photo ?? o.shop,name:m.shop(o.shop)?.name ?? o.shop,detail:m.shop(o.shop)?.area ?? "")
            HStack(alignment:.firstTextBaseline,spacing:8) {
                Text(rm(o.pay)).font(.system(.title,weight:.heavy))
                Text("you earn"+(o.km.map { "  ·  \($0.formatted()) km" } ?? "")).foregroundStyle(Color.muted)
            }.accessibilityElement(children:.combine)
            Text(o.summary)
            Text(o.status == "Ready" ? "Packed and ready" : "Still cooking").bold().foregroundStyle(Color.pandan)
            Slide(label:"Slide to accept",busy:m.busy) { m.accept(o) }
            HStack {
                Button { m.online(false) } label: {
                    Text("Go offline").foregroundStyle(Color.muted).frame(maxWidth:.infinity,minHeight:48).contentShape(Rectangle())
                }
                Button { m.pass(o) } label: {
                    Text(m.open.count > 1 ? "Pass · \(m.open.count-1) more" : "Pass").frame(maxWidth:.infinity,minHeight:48).contentShape(Rectangle())
                }
            }.disabled(m.busy)
        }.panel().compositingGroup().shadow(color:.black.opacity(0.18),radius:10,y:4)
    }
}
/// Rings spreading from the rider while waiting.
private struct Radar: View {
    var body: some View {
        Loop { t in
            Canvas { page, size in
                for k in 0..<3 {
                    let life = (t/3.6+Double(k)/3).truncatingRemainder(dividingBy:1)
                    let r = size.height*(0.2+life*0.42)
                    page.opacity = (1-life)*0.45
                    page.stroke(Path(ellipseIn:.init(x:size.width/2-r,y:size.height/2-r,width:r*2,height:r*2)),with:.color(.pandan),lineWidth:3)
                }
            }.padding(-30)
        }.accessibilityHidden(true)
    }
}

private extension Trip { var number: String { "Order #"+id.prefix(8) } }
// shortcut: hands over to Apple Maps, embed a map once shops have full addresses
private func directions(_ to: String) -> URL {
    var link = URLComponents(string:"https://maps.apple.com/")!
    link.queryItems = [.init(name:"daddr",value:to)]
    return link.url!
}

private struct Collect: View {
    @ObservedObject var m: Store
    let t: Trip
    @State private var code = ""
    @State private var ask = false
    @Environment(\.openURL) private var open
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let shop = m.shop(t.shop), name = shop?.name ?? t.shop, area = shop?.area ?? ""
        let ready = t.status == "Ready"
        Page {
            Title(title:(ready ? "Collect from " : "Head to ")+name,
                  detail:ready ? "Packed and ready. Ask the shop for the pickup code." : "Still cooking. We’ll tell you when it’s packed.")
            ZStack {
                if ready { Drift { Art(name:"rider-pickup") }.transition(.opacity) } else { Ride().transition(.opacity) }
            }.frame(maxWidth:.infinity).frame(height:220)
            if ready {
                TextField("Pickup code",text:$code).font(.system(size:30,weight:.bold)).monospacedDigit().multilineTextAlignment(.center)
                #if os(iOS)
                    .keyboardType(.numberPad)
                #endif
                    .modifier(Entry()).accessibilityLabel("4-digit pickup code")
                    .onChange(of:code) { code = String(code.filter { $0.isASCII && $0.isNumber }.prefix(4)) }
            }
            VStack(alignment:.leading,spacing:12) {
                Place(photo:t.photo ?? t.shop,name:name,detail:area)
                Text(t.number+"\n"+t.summary)
                Quiet(label:"Directions to shop") { open(directions(name+", "+area)) }
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            VStack(alignment:.leading,spacing:4) {
                Text("Then deliver to").foregroundStyle(Color.muted)
                Text(t.address ?? "").bold()
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            if t.from != nil { RouteMap(shop:t.from,home:t.to,own:true) }
            Party(m:m,t:t).panel()
            Button("Hand this order back") { ask=true }.foregroundStyle(Color.sambal).frame(minHeight:48).disabled(m.busy)
        } controls: {
            Problem(error:m.error,fails:m.fails)
            if ready { Big(label:m.busy ? "Checking…" : "Collect order",enabled:code.count == 4 && !m.busy) { m.collect(t,code) } }
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:ready)
        .sensoryFeedback(.impact,trigger:ready)
        .confirmationDialog("Hand this order back?",isPresented:$ask,titleVisibility:.visible) {
            Button("Hand back",role:.destructive) { m.handBack(t) }
            Button("Keep order",role:.cancel) {}
        } message: { Text("Another rider can then take it.") }
    }
}

private struct Deliver: View {
    @ObservedObject var m: Store
    let t: Trip
    @Environment(\.openURL) private var open
    var body: some View {
        Page {
            Title(title:"Deliver to "+(t.name ?? ""),detail:t.address ?? "")
            if t.to != nil { RouteMap(shop:t.from,home:t.to,own:true) } else { Ride().frame(height:220) }
            HStack(spacing:10) {
                Quiet(label:"Directions") { open(directions(t.address ?? "")) }
            }
            Party(m:m,t:t).panel()
            VStack(alignment:.leading,spacing:4) {
                Text("Collect in cash").foregroundStyle(Color.muted)
                Text(rm(t.total)).font(.system(.largeTitle,weight:.heavy))
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            VStack(alignment:.leading,spacing:8) {
                Text(t.number).bold()
                Text(t.summary)
                if let note = t.note, !note.isEmpty { Text("Note: "+note) }
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
        } controls: {
            Problem(error:m.error,fails:m.fails)
            Slide(label:"Slide when delivered",busy:m.busy) { m.deliver(t) }
        }
    }
}

/// Counts up to an amount while it animates.
private struct Cash: View, Animatable {
    var animatableData: Double
    var body: some View { Text(rm(Int(animatableData.rounded()))).monospacedDigit() }
}
private struct Delivered: View {
    let m: Store
    let t: Trip
    private var total: Int { t.total }
    let next: () -> Void
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        Page {
            Title(title:"Delivered",detail:"Nice work. The customer can no longer see your location.")
            Art(name:"doorstep-handover").frame(maxWidth:.infinity).frame(height:270)
                .scaleEffect(shown || calm ? 1 : 0.8).animation(Motion.pop,value:shown)
            VStack(alignment:.leading,spacing:4) {
                Text("Cash you collected").foregroundStyle(Color.muted)
                Cash(animatableData:shown || calm ? Double(total) : 0).font(.system(size:36,weight:.heavy))
                    .animation(.easeOut(duration:0.9),value:shown).accessibilityLabel(rm(total))
                Text("You earned "+rm(t.pay ?? 0)).font(.title3.bold())
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            Party(m:m,t:t).panel()
        } controls: {
            Big(label:"Find the next order",tap:next)
        }
        .onAppear { shown=true }
        .sensoryFeedback(.success,trigger:shown)
    }
}
