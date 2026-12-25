import SwiftUI
import AudioToolbox
import PhotosUI

@main struct ShopApp: App {
    var body: some Scene { WindowGroup { Front() } }
}

struct Front: View {
    @StateObject private var m = Store()
    @Environment(\.scenePhase) private var phase
    @State private var beats = 0
    @AppStorage("awake") private var awake = true
    private var ringing: Bool { !m.fresh.isEmpty && phase != .background }
    var body: some View {
        VStack(spacing:0) {
            if m.offline && !m.key.isEmpty { Offline(text:"No connection. New orders can’t ring. Trying again…") }
            Swap(key:m.key.isEmpty ? "key" : "main",alignment:.top) { if m.key.isEmpty { Welcome(m:m) } else { Main(m:m) } }
        }
        .app().animation(Motion.move,value:m.offline)
        .task(id:"\(phase == .background)"+m.key) {
            guard phase != .background, !m.key.isEmpty else { return }
            await m.watch()
        }
        .task(id:ringing) { if ringing { await ring() } }
        .sensoryFeedback(.warning,trigger:beats)
        // A phone on silent buzzes instead.
        .onChange(of:m.arrivals) {
            AudioServicesPlayAlertSound(1013)
            AccessibilityNotification.Announcement("A rider is almost here").post()
        }
        // Orders only ring while the app is open, so the screen stays on unless the shop turns that off.
        .onChange(of:awake && !m.key.isEmpty,initial:true) { _,on in UIApplication.shared.isIdleTimerDisabled = on }
    }
    /// Rings and buzzes until every new order is answered.
    // shortcut: silent when the app is closed or the phone is locked, needs push notifications before a pilot
    private func ring() async {
        defer { Bell.stop() }
        while !Task.isCancelled {
            Bell.ring()
            beats += 1
            try? await Task.sleep(for:.seconds(3))
        }
    }
}

enum Place: Hashable { case dish(String), choices(String), draft, sales, statements, past, cover, hours, phone, halal, help }
private struct Main: View {
    @ObservedObject var m: Store
    @State private var tab = 0
    @State private var stage: Int? = 0
    /// New orders someone chose to answer on the board.
    @State private var aside: Set<String> = []
    private var call: Ticket? { m.fresh.first { !aside.contains($0.id) } }
    @State private var menu: [Place] = []
    @State private var shop: [Place] = []
    var body: some View {
        // The tabs stay in reach on every page, so a ringing order can be answered halfway through writing a dish.
        VStack(spacing:0) {
        if !m.lost.isEmpty { gone.transition(Motion.calm ? .opacity : .move(edge:.top).combined(with:.opacity)) }
        TabView(selection:$tab) {
            Board(m:m,stage:$stage).tabItem { Label("Orders",systemImage:"list.bullet.rectangle.fill") }.badge(m.fresh.count).tag(0)
            NavigationStack(path:$menu) { Dishes(m:m) { menu.append($0) }.navigationDestination(for:Place.self,destination:page) }
                .tabItem { Label("Menu",systemImage:"fork.knife") }.tag(1)
            NavigationStack(path:$shop) { Settings(m:m) { shop.append($0) }.navigationDestination(for:Place.self,destination:page) }
                .tabItem { Label("Shop",systemImage:"storefront.fill") }.tag(2)
        }
        }
        .animation(Motion.move,value:m.lost)
        .accessibilityHidden(call != nil)
        .overlay {
            ZStack {
                if let t = call {
                    Call(m:m,t:t,more:m.fresh.count-1) { aside.formUnion(m.fresh.map(\.id)); tab = 0; stage = 0 }
                        .id(t.id).transition(Motion.through)
                }
            }.animation(Motion.move,value:call?.id)
        }
        .overlay(alignment:.top) {
            ZStack {
                if m.saved != nil {
                    Label("Saved",systemImage:"checkmark.circle.fill").font(.strong).foregroundStyle(Color.surface).padding(.horizontal,20).frame(minHeight:48)
                        .background(Color.ink,in:Capsule()).transition(Motion.calm ? .opacity : .move(edge:.top).combined(with:.opacity))
                }
            }.padding(.top,4).animation(Motion.move,value:m.saved)
        }
        .sensoryFeedback(trigger:m.saved) { _,now in now == nil ? nil : .success }
        .task(id:m.fails) {
            guard m.error != nil, (try? await Task.sleep(for:.seconds(6))) != nil else { return }
            m.error = nil
        }
        .task(id:m.saved) {
            guard let done = m.saved else { return }
            AccessibilityNotification.Announcement("Saved").post()
            // A page that only had one thing to save is finished with.
            if let open = shop.last, [.cover:"cover",.hours:"hours",.phone:"phone"][open] == done { shop = [] }
            guard (try? await Task.sleep(for:.seconds(2.5))) != nil else { return }
            m.saved = nil
        }
        // A form closes once it is saved, and leaving it drops what was in it.
        .onChange(of:m.draft == nil) { _,none in if none { menu.removeAll { $0 == .draft } } }
        .onChange(of:m.options == nil) { _,none in if none { menu.removeAll { if case .choices = $0 { true } else { false } } } }
        .onChange(of:menu) { _,now in
            if !now.contains(.draft) { m.draft = nil }
            if !now.contains(where:{ if case .choices = $0 { true } else { false } }) { m.options = nil }
        }
        .onChange(of:shop) { _,now in
            if !now.contains(.cover) { m.cover = nil }
            if !now.contains(.hours) { m.hours = nil }
            if !now.contains(.past) { m.fewer() }
        }
        .onChange(of:m.shop?.items.map(\.id)) { _,now in
            if case .dish(let id)? = menu.first, now?.contains(id) != true { menu = [] }
        }
    }
    /// Why an order is no longer on the board. Stays until someone has read it.
    private var gone: some View {
        HStack(alignment:.top,spacing:12) {
            VStack(alignment:.leading,spacing:8) { ForEach(m.lost,id:\.self) { Mark(text:$0,good:false) } }.frame(maxWidth:.infinity,alignment:.leading).padding(.vertical,12)
            Tool(icon:"xmark",label:"Close") { m.read() }
        }.bar().padding(.horizontal,16).padding(.vertical,8).background(Color.surface).overlay(alignment:.bottom) { Color.line.frame(height:1) }
            .onChange(of:m.lost,initial:true) { if let last = m.lost.last { AccessibilityNotification.Announcement(last).post() } }
    }
    @ViewBuilder private func page(_ p: Place) -> some View {
        Group {
            switch p {
            case .dish(let id): if let d = m.shop?.items.first(where:{ $0.id == id }) { DishPage(m:m,d:d) { menu.append($0) } }
            case .choices(let id): if let d = m.shop?.items.first(where:{ $0.id == id }) { Choices(m:m,d:d) }
            case .draft: NewDish(m:m)
            case .sales: Sales(m:m) { shop.append(.statements) }
            case .statements: Statement(api:m.api,rider:false)
            case .past: Past(m:m)
            case .cover: Cover(m:m)
            case .hours: Hours(m:m)
            case .phone: Phone(m:m)
            case .halal: Halal(m:m)
            case .help: HelpPage(api:m.api,who:"shop")
            }
        }.navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: Orders
private struct Board: View {
    @ObservedObject var m: Store
    @Binding var stage: Int?
    private let names = ["New","Cooking","Ready"]
    var body: some View {
        let lists = [m.fresh,m.cooking,m.ready]
        VStack(spacing:0) {
            Header(m:m).bar()
            if !m.loaded { Page { Pending(m:m) } } else { GeometryReader { g in
                if g.size.width >= 700 {
                    HStack(alignment:.top,spacing:0) {
                        ForEach(0..<3,id:\.self) { k in
                            VStack(alignment:.leading,spacing:0) {
                                Subhead("\(names[k])  ·  \(lists[k].count)").padding(.horizontal,16).padding(.vertical,8)
                                Lane(m:m,stage:k,list:lists[k])
                            }
                        }
                    }
                } else {
                    VStack(spacing:0) {
                        Picker("Orders",selection:.init(get:{ stage ?? 0 },set:{ k in withAnimation(Motion.move) { stage = k } })) {
                            ForEach(0..<3,id:\.self) { k in Text(lists[k].isEmpty ? names[k] : "\(names[k]) \(lists[k].count)").tag(k) }
                        }.pickerStyle(.segmented).padding(.horizontal,16).padding(.vertical,8)
                        ScrollView(.horizontal) {
                            HStack(spacing:0) { ForEach(0..<3,id:\.self) { k in Lane(m:m,stage:k,list:lists[k]).frame(width:g.size.width) } }.scrollTargetLayout()
                        }
                        .scrollTargetBehavior(.paging).scrollPosition(id:$stage).scrollIndicators(.hidden)
                    }
                }
            } }
            if m.error != nil { Problem(error:m.error).padding(.horizontal,16).padding(.vertical,8) }
        }.background(Color.surface.ignoresSafeArea())
    }
}
private struct Header: View {
    @ObservedObject var m: Store
    @State private var ask = false
    var body: some View {
        if let shop = m.shop {
            let paused = shop.closed == true
            let name = VStack(alignment:.leading,spacing:2) {
                Heading(shop.name)
                Mark(text:paused ? "Paused" : shop.shut ?? "Open for orders",good:shop.away == nil)
            }
            let button = Quiet(label:paused ? "Open shop" : "Pause",icon:paused ? "play.fill" : "pause.fill",enabled:!m.busy,wide:false) { if paused { m.open(true) } else { ask = true } }
            // The button drops to a second line when the text is large.
            ViewThatFits(in:.horizontal) {
                HStack { name.fixedSize(); Spacer(minLength:8); button.fixedSize() }
                VStack(alignment:.leading,spacing:8) { name; button }.frame(maxWidth:.infinity,alignment:.leading)
            }
            .padding(.horizontal,16).padding(.vertical,8)
            .alert("Pause new orders?",isPresented:$ask) {
                Button("Pause",role:.destructive) { m.open(false) }
                Button("Stay open",role:.cancel) {}
            } message: { Text("Customers can’t order until you open again. Orders you already have stay on the board.") }
        }
    }
}
/// One stage of the kitchen. A ticket fades in where it belongs, and the rest slide to make room.
private struct Lane: View {
    @ObservedObject var m: Store
    let stage: Int
    let list: [Ticket]
    var body: some View {
        ScrollView {
            VStack(spacing:12) {
                if list.isEmpty { empty.transition(Motion.through) }
                ForEach(list) { t in
                    Group {
                        switch stage {
                        case 0: Fresh(m:m,t:t)
                        case 1: Cooking(m:m,t:t)
                        default: Ready(m:m,t:t)
                        }
                    }.transition(Motion.through)
                }
            }.padding(.horizontal,16).padding(.top,8).padding(.bottom,24).animation(Motion.move,value:list.map(\.id))
        }
    }
    private var empty: some View {
        let closed = m.shop?.away != nil, shut = m.shop?.closed == true ? nil : m.shop?.shut
        return switch stage {
        case 1: Notice(art:"shop-kitchen",title:"Nothing cooking",detail:"Orders you accept appear here.")
        case 2: Notice(art:"rider-pickup",title:"Nothing to hand over",detail:"Packed orders wait here to be collected.")
        default: Notice(art:closed ? "shop-closed" : "shop-open",title:shut != nil ? "Closed now" : closed ? "Orders are paused" : "Open and waiting",
            detail:shut != nil ? "Change your hours in Shop." : closed ? "Customers can’t order until you open." : "New orders ring here. Keep Foodify open on this screen.")
        }
    }
}
private struct Slip<S: View, V: View>: View {
    @ObservedObject var m: Store
    let t: Ticket
    @ViewBuilder let side: S
    @ViewBuilder let content: V
    private var live: Bool { !["Completed","Cancelled"].contains(t.status) }
    private let trouble = ["unreachable":"The customer isn’t answering the rider. Foodify is helping.","breakdown":"The rider broke down. Foodify is helping.",
        "accident":"The rider had an accident. Foodify is helping."]
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            ViewThatFits(in:.horizontal) {
                HStack(spacing:12) { Named(t:t).fixedSize(); Spacer(minLength:0); side.fixedSize() }
                VStack(alignment:.leading,spacing:12) { Named(t:t); side }
            }
            Divider()
            Plates(t:t)
            if live {
                Owed(t:t)
                if t.leave == true { News(icon:"door.left.hand.closed",text:"Leave at the door") }
                if let problem = t.problem { News(icon:"exclamationmark.triangle.fill",text:trouble[problem] ?? "The rider needs help. Foodify is on it.",back:.danger,front:.surface) }
                else if t.coming { News(icon:t.riderKind == "walker" ? "figure.walk" : bike,text:"Rider is almost here",back:.ink,front:.surface) }
            }
            if let back = t.refund { Mark(text:back.done ? "\(rm(back.sen)) sent back to the customer" : "\(rm(back.sen)) is on its way back to the customer",good:back.done ? true : nil) }
            content
            if let lat = t.lat, let lng = t.lng {
                LiveMap(from:t.from,to:t.to,rider:[lat,lng],walks:t.riderKind == "walker",path:t.path,road:t.road,step:t.step,going:t.status == "On the way",still:true).frame(height:200).clipShape(soft)
            }
            Together(api:m.api,id:t.id,me:"staff",status:t.status,people:[Person(who:"buyer",name:t.name,phone:t.phone ?? "")]
                + (t.riderName.map { [Person(who:"rider",name:$0,phone:t.riderPhone ?? "",walks:t.riderKind == "walker")] } ?? []),rated:t.rated ?? [:],messages:t.messages ?? 0)
        }.panel()
    }
}
private struct Fresh: View {
    @ObservedObject var m: Store
    let t: Ticket
    @State private var mins: Int
    @State private var ask = false
    init(m: Store,t: Ticket) { self.m = m; self.t = t; _mins = State(initialValue:m.usual) }
    var body: some View {
        Slip(m:m,t:t) {
            if let until = t.until { TimeLeft(until:until) }
        } content: {
            Minutes(mins:$mins)
            Big(label:"Accept",enabled:!m.busy) { m.accept(t,mins) }
            Plain(label:"Decline",danger:true,enabled:!m.busy) { ask = true }
        }
        .declines(t,m,$ask)
    }
}
private struct Cooking: View {
    @ObservedObject var m: Store
    let t: Ticket
    var body: some View {
        Slip(m:m,t:t) {
            if let due = t.due {
                TimelineView(.periodic(from:.now,by:1)) { now in Ring(left:Int(due-now.date.timeIntervalSince1970),whole:max(1,t.mins ?? 15)*60) }
            }
        } content: {
            if let rider = t.riderName { if !t.coming { Mark(text:rider+" is coming to collect",good:true) } }
            else if t.norider == true { News(icon:"clock",text:"No rider yet. You can deliver it yourself once it’s packed.") }
            Big(label:"Packed and ready",enabled:!m.busy) { m.advance(t,"Ready") }
        }
    }
}
/// Fills as the prep time runs out, then counts how late the order is.
private struct Ring: View {
    let left, whole: Int
    @ScaledMetric(relativeTo:.title3) private var wide = 60.0
    var body: some View {
        let late = left < 0
        let minutes = late ? -left/60 : (left+59)/60
        ZStack {
            Circle().stroke(Color.line,lineWidth:5)
            Circle().trim(from:0,to:min(1,max(0,1-Double(left)/Double(whole)))).rotation(.degrees(-90))
                .stroke(late ? Color.danger : .ink,style:.init(lineWidth:5,lineCap:.round)).animation(.linear(duration:1),value:left)
            VStack(spacing:-2) {
                Text("\(minutes)").font(.head).foregroundStyle(late ? Color.danger : .ink)
                Text(late ? "late" : "min").font(.caption2).foregroundStyle(late ? Color.danger : .muted)
            }.lineLimit(1).minimumScaleFactor(0.5).padding(6)
        }
        .padding(2.5).frame(width:min(wide,96),height:min(wide,96))
        .accessibilityElement(children:.ignore).accessibilityLabel(late ? "\(minutes) minutes late" : "\(minutes) minutes left")
    }
}
private struct Ready: View {
    @ObservedObject var m: Store
    let t: Ticket
    @State private var ask = false
    var body: some View {
        Slip(m:m,t:t) {} content: {
            if t.pickup {
                Text("Check the order number on the customer’s phone.").foregroundStyle(Color.muted)
                Big(label:"Collected",enabled:!m.busy) { m.advance(t,"Completed") }
            } else if t.status == "On the way" {
                // One with a rider is only here because of a problem, and Foodify settles that.
                if t.own {
                    Mark(text:"You’re delivering this one",good:true)
                    Text(t.address ?? "").font(.strong)
                    Big(label:"Delivered",enabled:!m.busy) { m.advance(t,"Completed") }
                }
            } else if let code = t.code {
                VStack(spacing:0) {
                    Text("Give this code to "+(t.riderName ?? "the rider")).font(.label).multilineTextAlignment(.center)
                    Text(code).font(.display).monospacedDigit().tracking(8).accessibilityLabel("Pickup code "+code.map(String.init).joined(separator:" "))
                }.foregroundStyle(Color.onMango).padding(12).frame(maxWidth:.infinity).background(Color.mango,in:soft).accessibilityElement(children:.combine)
            } else if t.norider == true {
                News(icon:"clock",text:"No rider yet. You can deliver it yourself.")
                Big(label:"Deliver it yourself",enabled:!m.busy) { ask = true }
            } else {
                Mark(text:"Waiting for a rider",good:nil)
                Quiet(label:"Deliver it yourself") { ask = true }
            }
        }
        .alert("Deliver \(t.number) yourself?",isPresented:$ask) {
            Button("Deliver it") { m.advance(t,"On the way") }
            Button("Wait for a rider",role:.cancel) {}
        } message: { Text("Riders will no longer be offered this order."+(t.owed > 0 ? " Collect \(rm(t.owed)) in cash at the door." : "")) }
    }
}

// MARK: Menu
private func some(_ list: [Choice]?,_ word: String) -> String {
    guard let n = list?.count, n > 0 else { return "" }
    return "  ·  \(n) \(word)"+(n == 1 ? "" : "s")
}
/// The parts of the menu in the order they first appear. Dishes in none come last.
private func parts(_ dishes: [Dish]) -> [String] {
    var all: [String] = []
    for d in dishes { if let s = d.section, !s.isEmpty, !all.contains(s) { all.append(s) } }
    return all
}
private struct Dishes: View {
    @ObservedObject var m: Store
    let open: (Place) -> Void
    @State private var find = ""
    var body: some View {
        let dishes = m.shop?.items ?? []
        // Searching a short menu takes longer than looking at it.
        if dishes.count > 8 { list(dishes).searchable(text:$find,prompt:"Search your menu") } else { list(dishes) }
    }
    private func list(_ dishes: [Dish]) -> some View {
        let word = dishes.count > 8 ? find.trimmingCharacters(in:.whitespaces) : ""
        let found = word.isEmpty ? dishes : dishes.filter { d in [d.name,d.detail,d.section ?? ""].contains { $0.localizedStandardContains(word) } }
        let names = parts(found)
        return ScrollViewReader { page in
            ScrollView {
                LazyVGrid(columns:[GridItem(.adaptive(minimum:320),spacing:32)],alignment:.leading,spacing:0) {
                    ForEach(names+[""],id:\.self) { name in
                        let some = found.filter { ($0.section ?? "") == name }
                        if !some.isEmpty {
                            Section { ForEach(some) { row($0,first:$0.id == some.first?.id) } } header: {
                                if !names.isEmpty { Subhead(name.isEmpty ? "No section" : name).frame(maxWidth:.infinity,alignment:.leading).padding(.top,20).padding(.bottom,4) }
                            }
                        }
                    }
                }.padding(.horizontal,16).padding(.bottom,24).animation(Motion.move,value:found.map { $0.id+($0.section ?? "") })
                if m.shop == nil { Pending(m:m).padding(.horizontal,16) }
                else if dishes.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"Customers see each dish as soon as you add it.") }
                else if found.isEmpty { Notice(art:"search-empty",title:"No dish called “\(word)”",detail:"Check the spelling, or add it with the plus at the top.") }
            }
            // Bring a new dish into view.
            .onChange(of:m.saved) { _,id in if let id, dishes.contains(where:{ $0.id == id }) { withAnimation(Motion.move) { page.scrollTo(id) } } }
        }
        .scrollDismissesKeyboard(.immediately)
        .background(Color.surface.ignoresSafeArea())
        .safeAreaInset(edge:.bottom) { if m.error != nil { Problem(error:m.error).padding(16).background(Color.surface) } }
        .navigationTitle("Menu")
        .toolbar { ToolbarItem(placement:.topBarTrailing) { Button { m.draft = Draft(); open(.draft) } label: { Label("Add a dish",systemImage:"plus") }.disabled(m.shop == nil) } }
    }
    private func row(_ d: Dish,first: Bool) -> some View {
        let sold = d.sold == true
        return VStack(spacing:0) {
            if !first { Divider() }
            HStack(spacing:12) {
                Button { open(.dish(d.id)) } label: {
                    HStack(spacing:12) {
                        Photo(id:d.art).frame(width:64,height:64).clipShape(soft).opacity(sold ? 0.45 : 1)
                        VStack(alignment:.leading,spacing:2) {
                            Text(d.name).font(.strong)
                            Text(rm(d.price)+some(d.sizes,"size")+some(d.extras,"extra")).font(.subheadline).foregroundStyle(Color.muted)
                            if sold { Text("Sold out").font(.label).foregroundStyle(Color.danger).transition(.opacity) }
                        }.multilineTextAlignment(.leading)
                        Spacer(minLength:0)
                    }.padding(.vertical,12)
                }.buttonStyle(Press()).accessibilityHint("Edit")
                Toggle(d.name+" is available",isOn:.init(get:{ !sold },set:{ m.sold(d,!$0) })).labelsHidden().tint(Color.good).disabled(m.busy)
            }.animation(Motion.fade,value:sold)
        }.transition(.opacity)
    }
}
struct Switch: View {
    let title: String
    var detail: String? = nil
    let on: Bool
    var enabled = true
    let change: (Bool) -> Void
    var body: some View {
        Toggle(isOn:.init(get:{ on },set:change)) {
            VStack(alignment:.leading,spacing:2) {
                Text(title).font(.strong)
                if let detail { Text(detail).font(.subheadline).foregroundStyle(Color.muted) }
            }
        }.tint(Color.good).padding(.vertical,8).frame(minHeight:60).disabled(!enabled)
    }
}
private struct DishPage: View {
    @ObservedObject var m: Store
    let d: Dish
    let open: (Place) -> Void
    @State private var price = false
    @State private var ask = false
    var body: some View {
        let sold = d.sold == true, choices = (d.sizes?.count ?? 0)+(d.extras?.count ?? 0)
        Page {
            Photo(id:d.art).frame(height:200).clipShape(round)
            VStack(alignment:.leading,spacing:4) {
                Heading(d.name)
                if !d.detail.isEmpty { Text(d.detail).foregroundStyle(Color.muted) }
            }
            if m.error != nil { Problem(error:m.error) }
            VStack(spacing:0) {
                Switch(title:"Available",detail:sold ? "Sold out. Customers can’t order it." : nil,on:!sold,enabled:!m.busy) { m.sold(d,!$0) }
                Divider()
                Switch(title:"Vegetarian",detail:"No meat, poultry or seafood",on:d.veg == true,enabled:!m.busy) { m.veg(d,$0) }
                Divider()
                Item(icon:"pencil",title:"Name, photo and section",detail:d.section.flatMap { $0.isEmpty ? nil : "In "+$0 } ?? "In no section") { m.draft = Draft(d); open(.draft) }
                Divider()
                Item(icon:"banknote",title:"Price",end:rm(d.price)) { price = true }
                Divider()
                Item(icon:"plus",title:"Sizes and extras",end:choices > 0 ? "\(choices)" : "None") { m.options = Options(d); open(.choices(d.id)) }
                Divider()
                Item(icon:"trash",title:"Remove from menu",danger:true) { if !m.busy { ask = true } }
            }
        }
        .sheet(isPresented:$price) { Price(d:d) { m.price(d,$0) } }
        .alert("Remove \(d.name)?",isPresented:$ask) {
            Button("Remove",role:.destructive) { m.remove(d) }
            Button("Keep it",role:.cancel) {}
        } message: { Text("It leaves your menu for good, with its photo. Orders you already have keep it. If it’s only run out, mark it sold out.") }
    }
}
/// The photo just chosen, else the one in use.
private struct Chosen: View {
    let new: Data?, old: String?
    var body: some View {
        ZStack {
            Color.fill
            if let photo = new.flatMap({ UIImage(data:$0) }) {
                GeometryReader { g in Image(uiImage:photo).resizable().scaledToFill().frame(width:g.size.width,height:g.size.height).clipped() }.transition(.opacity)
            } else if let old { Photo(id:old) }
            else { Art(name:"menu-empty").padding(12) }
        }.frame(height:200).clipShape(round).animation(Motion.fade,value:new).accessibilityHidden(true)
    }
}
private struct NewDish: View {
    @ObservedObject var m: Store
    @State private var pick: PhotosPickerItem?
    /// Reads and writes the draft, which is gone once the dish is saved.
    private func part<T>(_ key: WritableKeyPath<Draft,T>,_ none: T) -> Binding<T> {
        .init(get:{ m.draft?[keyPath:key] ?? none },set:{ m.draft?[keyPath:key] = $0 })
    }
    var body: some View {
        let photo = m.draft?.photo, old = m.draft?.old
        Page {
            PhotosPicker(selection:$pick,matching:.images) {
                VStack(spacing:12) { Chosen(new:photo,old:old?.art); Quiet.face(photo == nil && old == nil ? "Choose a photo" : "Change photo","camera.fill") }
            }.buttonStyle(Press())
            Entry(label:"Name",text:part(\.name,""),most:60)
            Entry(label:"Description (optional)",text:part(\.detail,""),lines:4,most:200)
            VStack(alignment:.leading,spacing:4) {
                Entry(label:"Section (optional), for example Drinks",text:part(\.section,""),most:30)
                let names = parts(m.shop?.items ?? []), now = m.draft?.section ?? ""
                if !names.isEmpty {
                    ScrollView(.horizontal) {
                        HStack(spacing:8) { ForEach(names,id:\.self) { name in Chip(label:name,on:now == name) { m.draft?.section = now == name ? "" : name } } }
                    }.scrollIndicators(.hidden)
                }
            }
            if old == nil { Sen(label:"Price, for example 1250 for RM 12.50",sen:part(\.sen,0)) }
        } controls: {
            let d = m.draft, named = d?.name.trimmingCharacters(in:.whitespaces).isEmpty == false
            Problem(error:m.error)
            if let d, let old = d.old { Big(label:"Save",enabled:named && (d.photo != nil || d.name != old.name || d.detail != old.detail || d.section != old.section ?? ""),busy:m.busy) { m.edit(d) } }
            else { Big(label:"Add to menu",enabled:d?.photo != nil && named && (d?.sen ?? 0) > 0,busy:m.busy) { if let d { m.add(d) } } }
        }
        .navigationTitle(old == nil ? "New dish" : "Edit dish")
        .task(id:pick) { if let pick { await m.choose(try? await pick.loadTransferable(type:Data.self)) { m.draft?.photo = $0 } } }
    }
}
private struct Choices: View {
    @ObservedObject var m: Store
    let d: Dish
    /// Reads and writes the open form, which is gone once it is saved.
    private func rows(_ key: WritableKeyPath<Options,[Options.Row]>) -> Binding<[Options.Row]> {
        .init(get:{ m.options?[keyPath:key] ?? [] },set:{ m.options?[keyPath:key] = $0 })
    }
    var body: some View {
        Page {
            Title(title:d.name,detail:"The dish is \(rm(d.price)). Each size or extra can add to that.")
            list("Sizes","Customers must pick one","Add a size",rows(\.sizes),6,true)
            list("Extras","Customers can pick any","Add an extra",rows(\.extras),20,false)
        } controls: {
            let sizes = m.options?.sizes.map(\.choice) ?? [], extras = m.options?.extras.map(\.choice) ?? []
            Problem(error:m.error)
            Big(label:"Save",enabled:!(sizes+extras).contains { $0.name.trimmingCharacters(in:.whitespaces).isEmpty } && (sizes != d.sizes ?? [] || extras != d.extras ?? []),busy:m.busy) {
                if let o = m.options { m.options(o) }
            }
        }.animation(Motion.move,value:[m.options?.sizes.count,m.options?.extras.count])
    }
    @ViewBuilder private func list(_ title: String,_ rule: String,_ more: String,_ rows: Binding<[Options.Row]>,_ most: Int,_ size: Bool) -> some View {
        VStack(alignment:.leading,spacing:2) {
            Text(title).font(.head)
            Text(rule).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
        ForEach(rows) { $row in
            VStack(alignment:.leading,spacing:12) {
                Entry(label:"Name",text:$row.choice.name,most:40)
                Sen(label:"Adds, for example 250 for RM 2.50",sen:$row.choice.price)
                HStack {
                    Text(size ? "Customers pay "+rm(d.price+row.choice.price) : row.choice.price == 0 ? "Free" : "").foregroundStyle(Color.muted)
                    Spacer()
                    Plain(label:"Remove",danger:true) { rows.wrappedValue.removeAll { $0.id == row.id } }.fixedSize()
                }
            }.panel().transition(.opacity)
        }
        if rows.wrappedValue.count < most { Quiet(label:more,icon:"plus") { rows.wrappedValue.append(.init()) } }
    }
}
/// Digits fill in from the right, as on a card machine, so there is no decimal point to get wrong.
private struct Sen: View {
    let label: String
    @Binding var sen: Int
    @State private var typed: String
    init(label: String,sen: Binding<Int>) { self.label = label; _sen = sen; _typed = State(initialValue:rm(sen.wrappedValue)) }
    var body: some View {
        Entry(label:label,text:$typed,font:.heading.monospacedDigit(),keys:.numberPad).onChange(of:typed) { _,text in
            if let n = Int(text.filter { ("0"..."9").contains($0) }), n <= 100000 { sen = n }
            typed = rm(sen)
        }
    }
}
private struct Price: View {
    let d: Dish
    let save: (Int) -> Void
    @State private var sen = 0
    @FocusState private var focus: Bool
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Title(title:d.name,detail:"Now \(rm(d.price)). Type the new price, for example 1250 for RM 12.50.").padding(.top,16)
            Sen(label:"New price",sen:$sen).focused($focus)
        } controls: {
            Big(label:"Save",enabled:sen > 0 && sen != d.price,amount:sen > 0 ? rm(sen) : nil) { save(sen); dismiss() }
            Plain(label:"Cancel") { dismiss() }
        }
        .app().presentationDetents([.medium,.large]).presentationDragIndicator(.visible).onAppear { focus = true }
    }
}

// MARK: Shop
private struct Sales: View {
    @ObservedObject var m: Store
    let statements: () -> Void
    var body: some View {
        Page {
            Text("What customers paid for completed orders, including delivery.").foregroundStyle(Color.muted)
            if m.sales == nil, let error = m.uncounted { Failed(error:error) { Task { await m.count() } } }
            else { Takings(week:m.sales,offline:false,unit:"order",art:"sales-empty",hint:"An order counts once it’s handed over.") }
            if let week = m.sales, week.contains(where:{ $0.food ?? 0 > 0 }) {
                let food = week.compactMap(\.food).reduce(0,+), cut = week.compactMap(\.commission).reduce(0,+)
                VStack(alignment:.leading,spacing:12) {
                    Text("What you keep this week").font(.strong)
                    Ends("Food sold",rm(food))
                    Ends("Foodify commission, \(m.shop?.commission ?? 0)%","−"+rm(cut))
                    Ends("You keep",rm(food-cut)).font(.strong)
                    Text("Worked out on your menu prices, before discounts. Nothing is charged yet.").font(.small).foregroundStyle(Color.muted)
                }.panel()
            }
            Item(icon:"doc.text.fill",title:"Weekly statements",detail:"What Foodify owes you, week by week",tap:statements)
        }
        .navigationTitle("Sales")
        // A finished order leaves the board, so count again then, and each minute so the day can change.
        .task(id:m.past.map(\.id)) { while !Task.isCancelled { await m.count(); try? await Task.sleep(for:.seconds(60)) } }
    }
}
private struct Past: View {
    @ObservedObject var m: Store
    var body: some View {
        let list = Dictionary(grouping:m.past) { Calendar.current.startOfDay(for:Date(timeIntervalSince1970:$0.placed)) }
        ScrollView {
            LazyVStack(alignment:.leading,spacing:12) {
                if list.isEmpty {
                    if m.loaded { Notice(art:"orders-empty",title:"No past orders yet",detail:"Orders move here once they’re handed over or declined.") }
                    else { Pending(m:m) }
                }
                ForEach(list.keys.sorted(by:>),id:\.self) { d in
                    Subhead(named(d,weekday:true)).padding(.top,8)
                    ForEach(list[d] ?? []) { t in
                        Slip(m:m,t:t) { Text(clock(t.placed)).foregroundStyle(Color.muted) } content: {
                            if t.status == "Completed" { Mark(text:"Completed  ·  "+rm(t.total)+(t.owed == 0 ? " paid online" : " in cash"),good:true) }
                            else { Mark(text:t.ended,good:false) }
                            if let rider = t.riderName { Text("Delivered by "+rider).foregroundStyle(Color.muted) }
                            if let stars = t.rating, stars > 0 {
                                HStack(spacing:4) { Image(systemName:"star.fill"); Text("\(stars) from the customer") }.accessibilityElement(children:.ignore).accessibilityLabel("\(stars) out of 5 stars from the customer")
                            }
                        }
                    }
                }
                Older(more:m.older,tap:m.more)
            }.padding(.horizontal,16).padding(.bottom,24).frame(maxWidth:650).frame(maxWidth:.infinity)
        }.background(Color.surface.ignoresSafeArea()).navigationTitle("Past orders")
    }
}
/// The big photo customers see. A new one is shown here first, and only goes out when the shop says so.
private struct Cover: View {
    @ObservedObject var m: Store
    @State private var pick: PhotosPickerItem?
    var body: some View {
        let change = m.cover == nil ? "Change photo" : "Choose another"
        Page {
            Title(title:"Shop photo",detail:m.cover == nil ? "The big picture on the home screen and your page." : "Customers don’t see this one yet.")
            Chosen(new:m.cover,old:m.shop?.art)
        } controls: {
            Problem(error:m.error)
            if let new = m.cover { Big(label:"Use this photo",busy:m.busy) { m.cover(new) } }
            PhotosPicker(selection:$pick,matching:.images) { Quiet.face(change,"camera.fill") }.buttonStyle(Press()).disabled(m.busy)
        }
        .task(id:pick) {
            guard let chosen = pick else { return }
            await m.choose(try? await chosen.loadTransferable(type:Data.self)) { m.cover = $0 }
            pick = nil // So the same photo can be chosen again.
        }
    }
}
private struct Phone: View {
    @ObservedObject var m: Store
    @State private var text = ""
    var body: some View {
        Page {
            Title(title:"Phone number",detail:"Customers and riders can call it while they have an order with you.")
            Entry(label:"Phone number",text:$text,keys:.phonePad)
        } controls: {
            Problem(error:m.error)
            Big(label:"Save number",enabled:text != m.shop?.phone ?? "",busy:m.busy) { m.phone(text.trimmingCharacters(in:.whitespaces)) }
        }.onChange(of:m.shop?.phone,initial:true) { text = m.shop?.phone ?? "" }
    }
}
private struct Hours: View {
    @ObservedObject var m: Store
    /// The time as a date, which is what the picker works with.
    private func time(_ n: Int,_ k: Int) -> Binding<Date> {
        .init(get:{
            let t = m.hours?[n]?[k] ?? "00:00"
            return Calendar.current.date(bySettingHour:Int(t.prefix(2)) ?? 0,minute:Int(t.suffix(2)) ?? 0,second:0,of:Date()) ?? Date()
        },set:{
            let c = Calendar.current.dateComponents([.hour,.minute],from:$0)
            m.hours?[n]?[k] = String(format:"%02d:%02d",c.hour ?? 0,c.minute ?? 0)
        })
    }
    var body: some View {
        let hours = m.hours ?? []
        Page {
            Title(title:"Opening hours",detail:"Customers can only order in these hours. Pause still closes your shop at any time.")
            VStack(alignment:.leading,spacing:0) {
                ForEach(Array(hours.enumerated()),id:\.offset) { n,day in
                    if n > 0 { Divider() }
                    Switch(title:days[n],detail:day == nil ? "Closed" : day![0] == day![1] ? "Open 24 hours" : day![1] < day![0] ? "Closes the next day" : nil,on:day != nil) { m.hours?[n] = $0 ? ["10:00","22:00"] : nil }
                    if let day {
                        VStack(alignment:.leading,spacing:8) {
                            DatePicker("Opens",selection:time(n,0),displayedComponents:.hourAndMinute)
                            DatePicker("Closes",selection:time(n,1),displayedComponents:.hourAndMinute)
                            if n == 0 { Plain(label:"Copy Monday to every day") { m.hours = Array(repeating:day,count:7) } }
                        }.padding(.bottom,12).transition(.opacity)
                    }
                }
            }.animation(Motion.move,value:hours.map { $0 == nil })
        } controls: {
            Problem(error:m.error)
            Big(label:"Save hours",enabled:hours.contains { $0 != nil } && hours != m.shop?.hours,busy:m.busy) { m.hours(hours) }
            if m.shop?.hours != nil { Plain(label:"Clear hours",danger:true,enabled:!m.busy) { m.hours(nil) } }
        }
    }
}
/// The shop's halal certificate, and where checking it has got to.
private struct Halal: View {
    @ObservedObject var m: Store
    @State private var ask = false
    @State private var number = ""
    @State private var until = Date()
    var body: some View {
        let old = m.shop?.halal, claim = m.shop?.claim, day = until.formatted(Certificate.plain)
        Page {
            Title(title:"Halal certificate",detail:"In Malaysia, only certified restaurants can be called halal. Customers see it once we’ve checked your certificate.")
            if let old {
                let ended = old.until < Date().formatted(Certificate.plain)
                VStack(alignment:.leading,spacing:8) {
                    Mark(text:ended ? "Expired on \(old.day)" : "Halal certified until \(old.day)",good:!ended)
                    Text(old.number).foregroundStyle(Color.muted)
                }.panel()
            }
            if let claim {
                let no = claim.refused == true
                VStack(alignment:.leading,spacing:8) {
                    Mark(text:no ? "We couldn’t confirm this one. Check the details and send it again." : "Being checked by Foodify",good:no ? false : nil)
                    Text("\(claim.number)  ·  until \(claim.day)").foregroundStyle(Color.muted)
                }.panel()
            }
            Subhead(old != nil || claim != nil ? "New details" : "Your certificate")
            Text("Copy these from your JAKIM or state certificate.").foregroundStyle(Color.muted)
            Entry(label:"Certificate number",text:$number,most:60).autocorrectionDisabled().textInputAutocapitalization(.characters)
            DatePicker("Expires on",selection:$until,in:Date()...Date().addingTimeInterval(3*365*86400),displayedComponents:.date)
        } controls: {
            // Today is only the starting value, so sending needs a later date.
            let ready = number.trimmingCharacters(in:.whitespaces).count > 2 && !Calendar.current.isDateInToday(until)
            Problem(error:m.error)
            Big(label:"Send to check",enabled:ready && (claim == nil || claim?.refused == true || number != claim?.number || day != claim?.until),busy:m.busy) { m.halal(.init(number:number,until:day)) }
            if old != nil || claim != nil { Plain(label:"Remove certificate",danger:true,enabled:!m.busy) { ask = true } }
        }
        .onAppear { if let claim { number = claim.number; until = (try? Date(claim.until,strategy:Certificate.plain)) ?? until } }
        .alert("Remove your halal certificate?",isPresented:$ask) {
            Button("Remove",role:.destructive) { m.halal(nil) }
            Button("Keep it",role:.cancel) {}
        } message: { Text("Customers stop seeing your shop as halal certified. To show it again, you’ll need another check.") }
    }
}
