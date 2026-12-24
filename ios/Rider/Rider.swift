import SwiftUI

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
    private var screen: String {
        if m.key.isEmpty { return "key" }
        if m.delivered != nil { return "done" }
        guard let trip = m.trip else { return "home" }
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
                    else if let done = m.delivered { Delivered(total:done.total) { m.delivered=nil } }
                    else if let trip = m.trip {
                        if trip.carrying { Deliver(m:m,t:trip) } else { Collect(m:m,t:trip) }
                    } else { Home(m:m) }
                }
                .id(screen)
                .transition(calm ? .opacity : .asymmetric(insertion:.move(edge:.trailing).combined(with:.opacity),removal:.opacity))
            }.frame(maxWidth:650).frame(maxWidth:.infinity,maxHeight:.infinity)
            .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:screen)
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .onChange(of:phase,initial:true) { _,now in m.show(now != .background) }
        #if os(iOS)
        // Without a location offers only arrive while the app is open, so the screen stays on.
        .onChange(of:m.online && !m.located,initial:true) { _,on in UIApplication.shared.isIdleTimerDisabled = on }
        #endif
    }
}

/// Scrolls its content above controls that stay within reach of a thumb.
private struct Page<V: View, C: View>: View {
    @ViewBuilder let content: V
    @ViewBuilder let controls: C
    var body: some View {
        ScrollView {
            VStack(alignment:.leading,spacing:16) { content }.padding(18).frame(maxWidth:.infinity,alignment:.leading)
        }
        .safeAreaInset(edge:.bottom,spacing:0) {
            VStack(spacing:10) { controls }.padding(.horizontal,18).padding(.vertical,12)
                .frame(maxWidth:.infinity).background(Color.surface)
        }
    }
}
private struct Title: View {
    let title, detail: String
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(title).font(.largeTitle.bold())
            Text(detail).font(.body).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine)
    }
}
/// The last failure, next to the control that caused it. It shakes once.
private struct Problem: View {
    @ObservedObject var m: Store
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        if let error = m.error {
            Text(error).bold().foregroundStyle(Color.sambal).frame(maxWidth:.infinity,alignment:.leading)
                .keyframeAnimator(initialValue:0.0,trigger:m.fails) { [calm] text,x in text.offset(x:calm ? 0 : x) } keyframes: { _ in
                    LinearKeyframe(-10,duration:0.06); LinearKeyframe(10,duration:0.08)
                    LinearKeyframe(-7,duration:0.08); LinearKeyframe(5,duration:0.08); LinearKeyframe(0,duration:0.08)
                }
                .onChange(of:m.fails,initial:true) { AccessibilityNotification.Announcement(error).post() }
                .sensoryFeedback(.error,trigger:m.fails)
        }
    }
}
private struct Big: View {
    let label: String
    var enabled = true
    let tap: () -> Void
    var body: some View {
        Button(action:tap) { Text(label).frame(minHeight:32).action() }
            .buttonStyle(Press()).disabled(!enabled).opacity(enabled ? 1 : 0.45)
    }
}
private struct Quiet: View {
    let label: String
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            Text(label).fontWeight(.semibold).multilineTextAlignment(.center).padding(.horizontal,16)
                .frame(maxWidth:.infinity,minHeight:52).overlay { Capsule().stroke(Color.muted,lineWidth:1) }.contentShape(Capsule())
        }.buttonStyle(Press())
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
private struct Entry: ViewModifier {
    func body(content: Self.Content) -> some View {
        content.textFieldStyle(.plain).padding(16).overlay { RoundedRectangle(cornerRadius:14).stroke(Color.muted,lineWidth:1.5) }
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
            Problem(m:m)
            Big(label:m.busy ? "Checking…" : "Sign in",enabled:!key.isEmpty && !m.busy) { m.signIn(key) }
        }
    }
}

private struct Home: View {
    @ObservedObject var m: Store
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
            Problem(m:m)
            ZStack(alignment:.bottom) {
                if let offer {
                    card(offer).id(offer.id).transition(calm ? .opacity : .move(edge:.bottom).combined(with:.opacity))
                } else if online {
                    VStack(spacing:10) {
                        if m.skipped > 0 { Quiet(label:"Show \(m.skipped) passed "+(m.skipped == 1 ? "order" : "orders")) { m.review() } }
                        Quiet(label:"Go offline") { m.online(false) }
                    }.transition(.opacity)
                } else {
                    VStack(spacing:4) {
                        Slide(label:"Slide to go online",busy:m.busy) { m.online(true) }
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
        Text("Your location is shared while you’re online, even in other apps. A customer sees it only while you carry their food.")
            .font(.subheadline).foregroundStyle(Color.muted)
    }
    private func card(_ o: Offer) -> some View {
        VStack(alignment:.leading,spacing:12) {
            Place(photo:o.shop,name:m.shop(o.shop)?.name ?? o.shop,detail:m.shop(o.shop)?.area ?? "")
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
                Place(photo:t.shop,name:name,detail:area)
                Text(t.number+"\n"+t.summary)
                Quiet(label:"Directions to shop") { open(directions(name+", "+area)) }
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            VStack(alignment:.leading,spacing:4) {
                Text("Then deliver to").foregroundStyle(Color.muted)
                Text(t.address ?? "").bold()
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
            Button("Hand this order back") { ask=true }.foregroundStyle(Color.sambal).frame(minHeight:48).disabled(m.busy)
        } controls: {
            Problem(m:m)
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
            Ride().frame(height:220)
            HStack(spacing:10) {
                Quiet(label:"Directions") { open(directions(t.address ?? "")) }
                Quiet(label:"Call") {
                    open(URL(string:"tel:"+(t.phone ?? ""))!) { if !$0 { m.error="This device can’t make calls." } }
                }
            }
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
            Problem(m:m)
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
    let total: Int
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
            }.frame(maxWidth:.infinity,alignment:.leading).panel()
        } controls: {
            Big(label:"Find the next order",tap:next)
        }
        .onAppear { shown=true }
        .sensoryFeedback(.success,trigger:shown)
    }
}
