import SwiftUI
import UserNotifications

@main struct Foodify: App {
    init() { UNUserNotificationCenter.current().delegate = Alerts.shared }
    var body: some Scene { WindowGroup { Content() } }
}

struct Content: View {
    @StateObject private var m = Store()
    @State private var query = ""
    @State private var category = "All"
    @State private var halal = false
    @State private var veg = false
    @State private var fast = false
    @State private var top = false
    @State private var clear = false
    @State private var choosing = false
    @State private var reorder: Order?
    /// The order whose payment page opened last.
    @State private var paying: String?
    @Namespace private var photos
    @Environment(\.scenePhase) private var phase
    private var count: Int { m.bag.qty.values.reduce(0,+) }
    /// Whether the tab bar shows. One answer for every tab: a page that asks while its tab is still opening is ignored.
    private var bare: Visibility {
        (m.tab == 0 ? m.explore.contains { $0 != .saved } : m.tab == 1 ? !m.orders.isEmpty : !m.me.isEmpty) ? .hidden : .automatic
    }
    var body: some View {
        ZStack {
            if m.hello { Welcome(m:m).transition(.opacity) } else { tabs.transition(.opacity) }
        }
        .app().animation(Motion.move,value:m.offline).animation(Motion.move,value:m.hello)
        .sensoryFeedback(trigger:count) { old,new in new > old ? .impact(weight:.light) : nil }
        .sheet(item:$m.choosing) { c in
            if let s = m.shops.first(where:{ $0.id == c.shop }), let i = s.items.first(where:{ $0.id == c.dish }) {
                DishSheet(m:m,s:s,i:i,old:m.lines.first { $0.id == c.line })
            } else { Gone(title:"This dish is gone",detail:"The restaurant took it off the menu.",label:"Back to the menu") { m.choosing = nil }.app() }
        }
        .fullScreenCover(isPresented:$m.placing) {
            Door(m:m,address:m.bag.address,home:m.home,last:m.bag.to) { if let at = $0 { m.pin(at) } else { m.placing = false } }
        }
        .fullScreenCover(item:$m.page,onDismiss:{ let id = paying; Task { await m.check(closed:id) } }) { p in
            Safari(url:p.url).ignoresSafeArea().onAppear { paying = p.id }
        }
        .sheet(isPresented:$m.finding) { Addresses(m:m) }
        .sheet(isPresented:$m.inviting) { Invite() }
        // A new token is a new person, whose orders have to be asked for again.
        .task(id:"\(phase) \(m.local.token)") {
            m.visible = phase == .active
            if phase == .active {
                Task { await m.check() }
                await m.watch()
            } else if phase == .background { await m.linger() }
        }
        .onOpenURL { link in
            // Only a sign to ask the server. The link proves nothing.
            if link.host() == "paid" { m.page = nil; Task { await m.check() } }
            if link.host() == "order" { m.show(link.lastPathComponent) }
        }
        .onReceive(Alerts.shared.$tapped) { if let id = $0 { m.show(id) } }
        .alert("Foodify",isPresented:Binding(get:{m.error != nil},set:{_ in m.error=nil})) {
            Button("OK") { m.error=nil }
        } message: { Text(m.error ?? "") }
        .alert(reorder == nil ? "Clear bag?" : "Replace current bag?",isPresented:$clear) {
            Button(reorder == nil ? "Clear bag" : "Replace",role:.destructive) { m.replace(reorder) }
            Button("Keep bag",role:.cancel) {}
        }
    }
    private var tabs: some View {
        VStack(spacing:0) {
            if m.offline { Offline(text:"Offline. Showing saved data. Tap to retry.") { Task { await m.refresh() } } }
            TabView(selection:$m.tab) {
                NavigationStack(path:$m.explore) {
                    explore.toolbar(.hidden,for:.navigationBar).navigationDestination(for:Place.self) { place in
                        switch place {
                        case .saved: saved
                        case .bag: checkout
                        case .shop(let id):
                            if let shop = m.shops.first(where:{ $0.id == id }) {
                                ShopPage(m:m,shop:shop,veg:$veg).safeAreaInset(edge:.bottom,spacing:0) { bagBar }.grown(id,photos)
                            } else { Gone(title:"This restaurant is gone",detail:"It’s no longer on Foodify.",label:"Find another restaurant") { m.explore = [] } }
                        }
                    }
                }.toolbar(bare,for:.tabBar)
                .tabItem { Label("Explore",systemImage:"house.fill") }.tag(0)
                NavigationStack(path:$m.orders) {
                    history.navigationTitle("Orders").navigationDestination(for:String.self) { id in
                        if let o = m.local.orders.first(where:{ $0.id == id }) { Tracking(m:m,o:o) { again(o) } }
                        else { Gone(title:"We can’t find this order",detail:"It may belong to another account.",label:"See your orders") { m.orders = [] } }
                    }
                }.toolbar(bare,for:.tabBar)
                .tabItem { Label("Orders",systemImage:"list.bullet.rectangle.fill") }.tag(1)
                NavigationStack(path:$m.me) { Profile(m:m).safeAreaInset(edge:.bottom,spacing:0) { bagBar } }
                    .toolbar(bare,for:.tabBar).tabItem { Label("Profile",systemImage:"person.fill") }.tag(2)
            }
        }
    }
    private func again(_ o: Order) { if count > 0 { reorder = o; clear = true } else { m.replace(o) } }

    // MARK: Bag
    private var bagBar: some View {
        ZStack {
            if count > 0 {
                Button { m.openBag() } label: {
                    HStack(spacing:12) {
                        Text("\(count)").font(.label).monospacedDigit().foregroundStyle(Color.mango).padding(4).frame(minWidth:28,minHeight:28).background(Color.onMango,in:Capsule())
                        VStack(alignment:.leading,spacing:0) {
                            Text("View bag")
                            if !m.bag.pickup, let s = m.shop { Text(s.km == nil || s.tooFar ? s.delivery : "Includes "+s.delivery).font(.small) }
                        }
                        Spacer()
                        Text(rm(m.total)).monospacedDigit()
                    }.contentTransition(.numericText()).font(.strong).foregroundStyle(Color.onMango).padding(.horizontal,16).padding(.vertical,8).frame(minHeight:60).background(Color.mango,in:round)
                }.buttonStyle(Press()).padding(.horizontal,16).padding(.vertical,8).frame(maxWidth:650).transition(Motion.rise)
            }
        }
        .bar().frame(maxWidth:.infinity).animation(Motion.move,value:count)
    }
    private func cost(_ key: String,_ value: Int) -> some View { Ends { Text(key) } end: { Text(rm(value)).monospacedDigit() } }
    private var checkout: some View {
        let s = m.shop, open = m.local.pending == nil && s != nil && count > 0, online = m.way.id != "cash"
        let out = m.lines.contains { $0.dish.sold == true }
        return Page {
            if let pending = m.local.pending {
                if m.offline { Notice(art:"no-connection",title:"No connection",detail:"Your order isn’t confirmed yet. Reconnect and retry.") }
                Text("Waiting for confirmation  ·  " + rm(pending.total))
                Big(label:"Retry same order",busy:m.busy) { Task { await m.send() } }
            } else if let s, count > 0 {
                Picker("Method",selection:$m.local.bag.pickup) { Text("Delivery").tag(false); Text("Pickup").tag(true) }.pickerStyle(.segmented)
                VStack(alignment:.leading,spacing:2) {
                    Subhead(s.name)
                    if let away = s.away ?? (s.tooFar && !m.bag.pickup ? "Too far to deliver to this address" : nil) { Mark(text:away,good:false) }
                    else { Text(m.bag.pickup ? "Collect at "+s.area : "Arrives in about "+s.wait).foregroundStyle(Color.muted) }
                }
                VStack(spacing:0) {
                    ForEach(m.lines) { l in
                        if l.id != m.lines.first?.id { Divider() }
                        DishRow(m:m,s:s,i:l.dish,line:l)
                    }
                }
                Quiet(label:"Add more",icon:"plus") { m.explore = [.shop(s.id)] }
                Subhead(m.bag.pickup ? "Your details" : "Deliver to").padding(.top,8)
                Contact(m:m,address:!m.bag.pickup)
                Entry(label:"Instructions for the kitchen",text:$m.local.bag.note,lines:3)
                Entry(label:"Promo code (FEAST5)",text:Binding(get:{ m.bag.promo },set:{ m.local.bag.promo = $0.uppercased() }))
                if m.bag.promo == "FEAST5" && m.discount == 0 { Text("Add \(rm(m.feast-m.subtotal)) of food to get RM 5 off.").foregroundStyle(Color.muted) }
                else if !m.bag.promo.isEmpty && m.discount == 0 { Mark(text:"Use FEAST5, or clear the code.",good:false) }
                Divider()
                Item(icon:Method.icon(m.way.id),title:"Pay with",detail:m.way.name) { choosing = true }
                if online && !m.bag.pickup {
                    Toggle(isOn:.init(get:{ m.bag.leave == true },set:{ m.local.bag.leave = $0 })) {
                        VStack(alignment:.leading,spacing:2) {
                            Text("Leave at my door").font(.strong)
                            Text("Your rider sends you a photo of it.").font(.subheadline).foregroundStyle(Color.muted)
                        }
                    }.tint(Color.good).frame(minHeight:60).transition(.opacity)
                }
                Divider()
                VStack(spacing:8) {
                    cost("Food",m.subtotal); if !m.bag.pickup && !s.tooFar { cost("Delivery, "+(s.km.map { "\($0) km" } ?? "first \((s.rate ?? Rate()).free) km"),m.fee) }
                    if m.discount > 0 { cost("Discount",-m.discount) }
                    cost(online ? "Total" : m.bag.pickup ? "Cash at pickup" : "Cash at the door",m.total).font(.head)
                }
            } else {
                Notice(art:"empty-bag",title:"Your bag is empty",detail:"Add a dish to get started.")
                Big(label:"Find food") { m.explore = [] }
            }
        }
        // The total and the button stay in sight for the whole page.
        .safeAreaInset(edge:.bottom,spacing:0) {
            if open {
                Dock {
                    if out { Mark(text:"Take out what’s sold out to go on.",good:false) }
                    Big(label:online ? "Continue to payment" : "Place order",enabled:s?.away == nil && (m.bag.pickup || s?.tooFar != true) && !out,busy:m.busy,amount:rm(m.total)) { Task { await m.send() } }
                }
            }
        }
        .animation(Motion.move,value:online).task { await m.price() }
        .sheet(isPresented:$choosing) { PaySheet(m:m,now:m.way.id) { m.local.method = $0.id } }
        .navigationTitle("Your bag")
        .toolbar { if open { ToolbarItem(placement:.topBarTrailing) { Button("Clear") { reorder = nil; clear = true }.tint(Color.danger) } } }
    }

    // MARK: Orders
    private var history: some View {
        ScrollView {
            LazyVStack(alignment:.leading,spacing:0) {
                if m.local.orders.isEmpty {
                    if m.offline {
                        Notice(art:"no-connection",title:"No connection",detail:"Reconnect to see your orders.")
                        Big(label:"Try again") { Task { await m.refresh() } }
                    } else if !m.loaded { Loading() } else {
                        Notice(art:"orders-empty",title:"No orders yet",detail:"Your orders will appear here.")
                        Big(label:"Find food") { m.tab = 0; m.explore = [] }
                    }
                }
                ForEach(m.local.orders) { o in
                    let shop = m.shops.first { $0.id == o.shop }
                    if o.id != m.local.orders.first?.id { Divider() }
                    VStack(alignment:.leading,spacing:12) {
                        NavigationLink(value:o.id) {
                            HStack(spacing:16) {
                                Photo(id:shop?.art ?? o.shop).frame(width:64,height:64).clipShape(soft)
                                VStack(alignment:.leading,spacing:2) {
                                    Text(shop?.name ?? o.shop).font(.strong)
                                    Text(o.summary).font(.subheadline).foregroundStyle(Color.muted).lineLimit(1)
                                    Text((o.status == "Unpaid" ? "Waiting for payment" : o.status)+"  ·  "+rm(o.total)).font(.label)
                                    Text(o.placed).font(.small).foregroundStyle(Color.muted)
                                }
                                Spacer(minLength:0)
                                Image(systemName:"chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted)
                            }
                        }.buttonStyle(Press())
                        if o.status == "Unpaid" { Quiet(label:"Finish paying",wide:false) { m.orders = [o.id] } }
                        else if o.active { Steps(count:o.stages.count,now:o.stages.firstIndex(of:o.status) ?? 0) }
                        else { Quiet(label:"Order again",enabled:!m.busy,wide:false) { again(o) } }
                    }.padding(.vertical,16)
                }
                Older(more:m.older,tap:m.more).padding(.bottom,16)
            }.padding(.horizontal,16).frame(maxWidth:650).frame(maxWidth:.infinity).animation(Motion.move,value:m.local.orders.map(\.id))
        }.refreshable { await m.refresh() }.background(Color.surface.ignoresSafeArea()).safeAreaInset(edge:.bottom,spacing:0) { bagBar }
    }
    // MARK: Explore
    private var browsing: Bool { query.isEmpty && category == "All" && !halal && !veg && !fast && !top }
    private var results: [Shop] {
        var a = m.shops.filter { s in
            let terms = [s.name,s.category,s.area] + s.items.map(\.name)
            return (!halal || s.halal != nil)
                && (!veg || s.items.contains { $0.veg == true && $0.sold != true }) && (category == "All" || category == s.category)
                && (query.isEmpty || terms.joined(separator:" ").localizedCaseInsensitiveContains(query))
        }
        if fast { a.sort { $0.mins < $1.mins } }
        if top { a.sort { $0.rating > $1.rating } }
        // Closed ones last.
        return a.filter { $0.away == nil } + a.filter { $0.away != nil }
    }
    /// The latest finished order from each open shop.
    private var finished: [(Shop,Order)] {
        var seen = Set<String>()
        return m.local.orders.filter { $0.status == "Completed" && seen.insert($0.shop).inserted }
            .compactMap { o in m.shops.first { $0.id == o.shop && $0.away == nil }.map { ($0,o) } }
    }
    /// A category, shown by one of its dishes.
    private func kind(_ name: String,_ photo: String) -> some View {
        let on = category == name
        return Button { withAnimation(Motion.move) { category = name } } label: {
            VStack(spacing:4) {
                Photo(id:photo).frame(width:60,height:60).clipShape(Circle()).padding(4).overlay { Circle().stroke(on ? Color.ink : .clear,lineWidth:2) }
                Text(name).font(.small.weight(on ? .semibold : .regular))
            }
        }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : [])
    }
    private func filter(_ label: String,_ on: Binding<Bool>,_ change: @escaping () -> Void = {}) -> some View {
        Chip(label:label,on:on.wrappedValue) { withAnimation(Motion.move) { on.wrappedValue.toggle(); change() } }
    }
    private func card(_ s: Shop) -> some View {
        Button { m.explore.append(.shop(s.id)) } label: {
            VStack(alignment:.leading,spacing:12) {
                Photo(id:s.art).frame(height:180).clipShape(round).grows(s.id,photos)
                Details(s:s)
            }
        }.buttonStyle(Press()).overlay(alignment:.topTrailing) { Heart(m:m,id:s.id,floats:true).padding(8) }.transition(.opacity)
    }
    private func shelf<V: View>(_ gap: Double,@ViewBuilder _ row: () -> V) -> some View {
        ScrollView(.horizontal,showsIndicators:false) { HStack(alignment:.top,spacing:gap) { row() }.padding(.horizontal,16).padding(.vertical,2) }.padding(.horizontal,-16)
    }
    private var explore: some View {
        ScrollView {
            LazyVStack(alignment:.leading,spacing:24) {
                VStack(alignment:.leading,spacing:12) {
                    HStack(spacing:8) {
                        Image(systemName:"mappin.and.ellipse").font(.title3).accessibilityHidden(true)
                        Button { m.finding = true } label: {
                            VStack(alignment:.leading,spacing:0) {
                                Text("Deliver to").font(.small).foregroundStyle(Color.muted)
                                HStack(spacing:4) {
                                    Text(m.local.places?.first { $0.address == m.bag.address }?.label ?? (m.bag.address.isEmpty ? "Add your address" : m.bag.address)).font(.strong).lineLimit(1)
                                    Image(systemName:"chevron.down").font(.footnote.weight(.semibold))
                                }
                            }
                        }.buttonStyle(Press()).accessibilityHint("Change")
                        Spacer(minLength:0)
                        Tool(icon:"heart",label:"Saved restaurants") { m.explore = [.saved] }
                    }
                    Search(label:"Search dishes or restaurants",text:$query)
                    shelf(12) { kind("All","rice"); ForEach(m.shops) { kind($0.category,$0.id) } }
                    shelf(8) {
                        filter("Halal certified",$halal); filter("Vegetarian",$veg)
                        filter("Fastest",$fast) { top = false }; filter("Top rated",$top) { fast = false }
                    }
                }
                // Browsing only: a search or filter goes straight to its results.
                if browsing {
                    if !finished.isEmpty {
                        VStack(alignment:.leading,spacing:12) {
                            Subhead("Order again")
                            shelf(12) { ForEach(finished,id:\.1.id) { s,o in
                                Button { again(o) } label: {
                                    VStack(alignment:.leading,spacing:2) {
                                        Photo(id:s.art).frame(width:220,height:120).clipShape(round).padding(.bottom,6)
                                        Text(s.name).font(.strong)
                                        Text(o.summary).font(.small).foregroundStyle(Color.muted)
                                        Text(s.delivery+"  ·  "+s.wait).font(.small)
                                    }.lineLimit(1).frame(width:220,alignment:.leading)
                                }.buttonStyle(Press())
                            } }
                        }.transition(.opacity)
                    }
                    let on = m.bag.promo == "FEAST5"
                    Button { m.local.bag.promo = "FEAST5" } label: {
                        VStack(alignment:.leading,spacing:2) {
                            Text("RM 5 off food from RM 50").font(.strong)
                            Text(on ? "FEAST5 is in your bag" : "Tap to use FEAST5").font(.label)
                        }.foregroundStyle(Color.onMango).padding(16).padding(.trailing,110).frame(maxWidth:.infinity,alignment:.leading)
                            .background(alignment:.trailing) { Photo(id:"sushi").frame(width:110) }.background(Color.mango).clipShape(round)
                    }.buttonStyle(Press()).allowsHitTesting(!on).transition(.opacity)
                }
                Subhead("Around you")
                if m.shops.isEmpty {
                    if !m.offline && !m.loaded { Loading() } else {
                        Notice(art:m.offline ? "no-connection" : "something-wrong",title:m.offline ? "No connection" : "Something went wrong",detail:"We couldn’t load any restaurants.")
                        Big(label:"Try again") { Task { await m.refresh() } }
                    }
                } else if results.isEmpty {
                    Notice(art:"search-empty",title:"Nothing found",detail:halal ? "We only show halal restaurants whose certificate we’ve checked." : "Try another search or filter.")
                    Quiet(label:"Show every restaurant") { withAnimation(Motion.move) { query = ""; category = "All"; halal = false; veg = false; fast = false; top = false } }
                }
                ForEach(results) { card($0) }
            }
            .padding(.horizontal,16).padding(.top,8).padding(.bottom,24).frame(maxWidth:650).frame(maxWidth:.infinity).animation(Motion.move,value:results.map(\.id))
        }
        .scrollDismissesKeyboard(.immediately).refreshable { await m.refresh() }.background(Color.surface.ignoresSafeArea())
        .safeAreaInset(edge:.bottom,spacing:0) { bagBar }
    }
    private var saved: some View {
        let list = m.shops.filter { m.local.saved.contains($0.id) }
        return ScrollView {
            LazyVStack(alignment:.leading,spacing:24) {
                if list.isEmpty {
                    Notice(art:"saved-empty",title:"No saved restaurants yet",detail:"Tap a heart to save one.")
                    Big(label:"Find food") { m.explore = [] }
                }
                ForEach(list) { card($0) }
            }.padding(16).frame(maxWidth:650).frame(maxWidth:.infinity).animation(Motion.move,value:list.map(\.id))
        }.background(Color.surface.ignoresSafeArea()).navigationTitle("Saved restaurants")
    }
}
/// Something they came for is no longer there.
struct Gone: View {
    let title, detail, label: String
    let tap: () -> Void
    var body: some View { Page { Notice(art:"search-empty",title:title,detail:detail) } controls: { Big(label:label,tap:tap) } }
}
struct Search: View {
    let label: String
    @Binding var text: String
    var body: some View {
        HStack(spacing:12) {
            Image(systemName:"magnifyingglass").accessibilityHidden(true)
            TextField("",text:$text,prompt:Text(label).foregroundStyle(Color.muted)).submitLabel(.search).accessibilityLabel(label)
            if !text.isEmpty { Button { text = "" } label: { Image(systemName:"xmark.circle.fill").foregroundStyle(Color.muted).frame(width:32,height:44) }.accessibilityLabel("Clear") }
        }.padding(.horizontal,16).frame(minHeight:56).background(Color.fill,in:soft)
    }
}
