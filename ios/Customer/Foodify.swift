import SwiftUI

@main struct Foodify: App {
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
    @State private var reorder: Order?
    @Namespace private var photos
    @Environment(\.scenePhase) private var phase
    private var count: Int { m.bag.qty.values.reduce(0,+) }
    /// Whether the tab bar shows. One answer for every tab: a page that asks while its tab is still opening is ignored.
    private var bare: Visibility {
        (m.tab == 0 ? m.explore.contains { $0 != .saved } : m.tab == 1 && !m.orders.isEmpty) ? .hidden : .automatic
    }
    var body: some View {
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
                            }
                        }
                    }
                }.toolbar(bare,for:.tabBar)
                .tabItem { Label("Explore",systemImage:"house.fill") }.tag(0)
                NavigationStack(path:$m.orders) {
                    history.navigationTitle("Orders").navigationDestination(for:String.self) { id in
                        if let o = m.local.orders.first(where:{ $0.id == id }) { Tracking(m:m,o:o) { again(o) } }
                    }
                }.toolbar(bare,for:.tabBar)
                .tabItem { Label("Orders",systemImage:"list.bullet.rectangle.fill") }.tag(1)
                NavigationStack { profile.safeAreaInset(edge:.bottom,spacing:0) { bagBar }.navigationTitle("Your profile") }.toolbar(bare,for:.tabBar).tabItem { Label("Profile",systemImage:"person.fill") }.tag(2)
            }
        }
        .app().animation(Motion.move,value:m.offline)
        .sensoryFeedback(trigger:count) { old,new in new > old ? .impact(weight:.light) : nil }
        .sheet(item:$m.choosing) { c in
            if let s = m.shops.first(where:{ $0.id == c.shop }), let i = s.items.first(where:{ $0.id == c.dish }) {
                DishSheet(m:m,s:s,i:i,old:m.lines.first { $0.id == c.line })
            }
        }
        .fullScreenCover(isPresented:$m.placing) { Door(m:m) }
        .task(id:phase) { if phase == .active { await m.watch() } }
        .alert("Foodify",isPresented:Binding(get:{m.error != nil},set:{_ in m.error=nil})) {
            Button("OK") { m.error=nil }
        } message: { Text(m.error ?? "") }
        .alert(reorder == nil ? "Clear bag?" : "Replace current bag?",isPresented:$clear) {
            Button(reorder == nil ? "Clear bag" : "Replace",role:.destructive) { m.replace(reorder) }
            Button("Keep bag",role:.cancel) {}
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
        }.frame(maxWidth:.infinity).animation(Motion.move,value:count)
    }
    private func cost(_ key: String,_ value: Int) -> some View { Ends { Text(key) } end: { Text(rm(value)).monospacedDigit() } }
    private var contact: some View {
        VStack(spacing:8) {
            Entry(label:"Full name",text:$m.local.bag.name)
            Entry(label:"Phone number",text:$m.local.bag.phone,keys:.phonePad)
            Entry(label:"Street, unit and city",text:$m.local.bag.address)
            if !m.bag.pickup { DoorCard(m:m) }
        }
    }
    private var checkout: some View {
        let s = m.shop, open = m.local.pending == nil && s != nil && count > 0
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
                contact
                Entry(label:"Instructions for the kitchen",text:$m.local.bag.note,lines:3)
                Entry(label:"Promo code (FEAST5)",text:Binding(get:{ m.bag.promo },set:{ m.local.bag.promo = $0.uppercased() }))
                if m.bag.promo == "FEAST5" && m.discount == 0 { Text("Add \(rm(m.feast-m.subtotal)) of food to get RM 5 off.").foregroundStyle(Color.muted) }
                else if !m.bag.promo.isEmpty && m.discount == 0 { Mark(text:"Use FEAST5, or clear the code.",good:false) }
                Divider()
                VStack(spacing:8) {
                    cost("Food",m.subtotal); if !m.bag.pickup && !s.tooFar { cost("Delivery, "+(s.km.map { "\($0) km" } ?? "first \((s.rate ?? Rate()).free) km"),m.fee) }
                    if m.discount > 0 { cost("Savings",-m.discount) }
                    cost("Cash at handoff",m.total).font(.head)
                }
            } else {
                Notice(art:"empty-bag",title:"Your bag is empty",detail:"Add a dish to get started.")
                Big(label:"Find food") { m.explore = [] }
            }
        }
        // The total and the button stay in sight for the whole page.
        .safeAreaInset(edge:.bottom,spacing:0) {
            if open { Dock { Big(label:"Place order",enabled:s?.away == nil && (m.bag.pickup || s?.tooFar != true) && !m.lines.contains { $0.dish.sold == true },busy:m.busy,amount:rm(m.total)) { Task { await m.send() } } } }
        }
        .navigationTitle("Your bag")
        .toolbar { if open { ToolbarItem(placement:.topBarTrailing) { Button("Clear") { reorder = nil; clear = true }.tint(Color.danger) } } }
    }

    // MARK: Orders and profile
    private var history: some View {
        ScrollView {
            LazyVStack(alignment:.leading,spacing:0) {
                if m.local.orders.isEmpty {
                    if m.offline { Notice(art:"no-connection",title:"No connection",detail:"Reconnect to see your orders.") }
                    else { Notice(art:"orders-empty",title:"No orders yet",detail:"Your orders will appear here.") }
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
                                    Text(o.status+"  ·  "+rm(o.total)).font(.label)
                                    Text(o.placed).font(.small).foregroundStyle(Color.muted)
                                }
                                Spacer(minLength:0)
                                Image(systemName:"chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted)
                            }
                        }.buttonStyle(Press())
                        if o.active { Steps(count:o.stages.count,now:o.stages.firstIndex(of:o.status) ?? 0) }
                        else { Quiet(label:"Order again",enabled:!m.busy,wide:false) { again(o) } }
                    }.padding(.vertical,16)
                }
                Older(more:m.older,tap:m.more).padding(.bottom,16)
            }.padding(.horizontal,16).frame(maxWidth:650).frame(maxWidth:.infinity).animation(Motion.move,value:m.local.orders.map(\.id))
        }.refreshable { await m.refresh() }.background(Color.surface.ignoresSafeArea()).safeAreaInset(edge:.bottom,spacing:0) { bagBar }
    }
    private var profile: some View {
        Page {
            Item(icon:"heart",title:"Saved places",end:"\(m.local.saved.count)") { m.tab = 0; m.explore = [.saved] }
            Divider()
            Subhead("Contact and delivery")
            contact
            Mark(text:"Saved on this phone",good:true)
            Wordmark().frame(width:110,height:42).frame(maxWidth:.infinity).padding(.top,24)
        }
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
                        Button { m.tab = 2 } label: {
                            VStack(alignment:.leading,spacing:0) {
                                Text("Deliver to").font(.small).foregroundStyle(Color.muted)
                                HStack(spacing:4) {
                                    Text(m.bag.address.isEmpty ? "Kuala Lumpur" : m.bag.address).font(.strong).lineLimit(1)
                                    Image(systemName:"chevron.down").font(.footnote.weight(.semibold))
                                }
                            }
                        }.buttonStyle(Press()).accessibilityHint("Change")
                        Spacer(minLength:0)
                        Tool(icon:"heart",label:"Saved places") { m.explore = [.saved] }
                    }
                    HStack(spacing:12) {
                        Image(systemName:"magnifyingglass").accessibilityHidden(true)
                        TextField("",text:$query,prompt:Text("Search dishes or restaurants").foregroundStyle(Color.muted)).submitLabel(.search).accessibilityLabel("Search dishes or restaurants")
                        if !query.isEmpty { Button { query = "" } label: { Image(systemName:"xmark.circle.fill").foregroundStyle(Color.muted).frame(width:32,height:44) }.accessibilityLabel("Clear") }
                    }.padding(.horizontal,16).frame(minHeight:56).background(Color.fill,in:soft)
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
                    Notice(art:"something-wrong",title:"Something went wrong",detail:"We couldn’t load any restaurants.")
                    Big(label:"Try again") { Task { await m.refresh() } }
                } else if results.isEmpty {
                    Notice(art:"empty-bag",title:"No matches",detail:halal ? "We only show halal restaurants whose certificate we’ve checked." : "Try another search or filter.")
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
                if list.isEmpty { Notice(art:"saved-empty",title:"No saved places yet",detail:"Tap a heart to save a place.") }
                ForEach(list) { card($0) }
            }.padding(16).frame(maxWidth:650).frame(maxWidth:.infinity).animation(Motion.move,value:list.map(\.id))
        }.background(Color.surface.ignoresSafeArea()).navigationTitle("Saved places")
    }
}
