import SwiftUI

// The promotion stays dark over its photo in both themes.
private let promoGround = Color(hex:0x523700)
private let promoInk = Color(hex:0xFFEFC7)
private let tabs = ["Explore","Orders","Profile"]
private let destinations = [0,3,4]
private let icons = ["house.fill","list.bullet.rectangle","person.fill"]

@main struct Foodify: App {
    var body: some Scene {
        WindowGroup { Content() }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}

extension View {
    @ViewBuilder func floating(_ interactive: Bool = false) -> some View {
        if #available(iOS 26.0, macOS 26.0, *) {
            background(Color.surface.opacity(0.87), in: Capsule()).glassEffect(interactive ? .regular.interactive() : .regular, in: .capsule)
        } else {
            background(.regularMaterial, in: Capsule())
        }
    }
}
struct Content: View {
    @StateObject var m: Store
    init(store: Store? = nil) {
        _m = StateObject(wrappedValue:store ?? Store())
    }
    @State private var query = ""
    @State private var category = "All"
    @State private var free = false
    @State private var fast = false
    @State private var clear = false
    @State private var reorder: Order?
    @State private var settled = false
    @Namespace private var photos
    @Environment(\.scenePhase) var phase
    @Environment(\.accessibilityReduceMotion) var calm
    var glide: Animation { calm ? .easeOut(duration:0.2) : Motion.settle }
    var count: Int { m.bag.qty.values.reduce(0,+) }
    var body: some View {
        VStack(spacing:0) {
            if m.offline {
                Button("Offline · Showing saved data · Retry") { Task { await m.refresh() } }
                    .padding(10).foregroundStyle(Color.sambal)
            }
            let shop = m.shops.first { $0.id == m.selected }
            let order = shop == nil ? m.local.orders.first { $0.id == m.tracking } : nil
            ZStack {
                ScrollView {
                    LazyVStack(alignment:.leading, spacing:16) {
                        switch m.page {
                        case 0,1: explore
                        case 2: checkout
                        case 3: history
                        default:
                            title("Your profile")
                            Text("Contact & delivery").font(.headline)
                            contact
                            Label("Saved on this device",systemImage:"checkmark.circle.fill").foregroundStyle(Color.ink)
                            Button { go(1) } label: {
                                HStack {
                                    Label("Saved places",systemImage:"heart.fill")
                                    Spacer()
                                    Text("\(m.local.saved.count)  ›")
                                }.panel().foregroundStyle(Color.ink)
                            }
                            VStack(spacing:10) {
                                Wordmark().frame(width:190,height:74)
                            }.frame(maxWidth:.infinity).padding(22)
                                .background(Color.cream,in:RoundedRectangle(cornerRadius:26))
                        }
                    }.padding(18).frame(maxWidth:650).frame(maxWidth:.infinity)
                }.id(m.page).refreshable { await m.refresh() }
                .accessibilityHidden(shop != nil || order != nil)
                if let shop {
                    ShopPage(shop:shop,photos:photos) { withAnimation(glide) { m.selected=nil } } heart: { heart(shop) } rows: { menu(shop) }
                        .transition(.asymmetric(insertion:calm ? .opacity : .identity,removal:.opacity)).zIndex(1)
                }
                if let order { tracking(order).transition(calm ? .opacity : .move(edge:.trailing)).zIndex(2) }
            }
            .safeAreaInset(edge:.bottom,spacing:0) {
                VStack(spacing:8) {
                    if count > 0 && (m.page != 2 || m.selected != nil) && order == nil {
                        Button { go(2) } label: {
                            HStack {
                                Label("View bag  ·  \(count)",systemImage:"bag.fill")
                                Spacer()
                                Text(rm(m.total)).monospacedDigit()
                            }.contentTransition(.numericText()).action()
                        }
                        .buttonStyle(Press())
                        .keyframeAnimator(initialValue:1.0,trigger:count) { [calm] bar,size in bar.scaleEffect(calm ? 1 : size) } keyframes: { _ in
                            CubicKeyframe(1.05,duration:0.1)
                            SpringKeyframe(1,duration:0.4,spring:.init(response:0.3,dampingRatio:0.5))
                        }
                        .transition(calm ? .opacity : .move(edge:.bottom).combined(with:.opacity))
                    }
                    HStack(spacing:3) {
                        ForEach(tabs.indices,id:\.self) { n in
                            let active = (m.page < 3 ? 0 : m.page) == destinations[n]
                            Button { go(destinations[n]) } label: {
                                VStack(spacing:3) {
                                    Image(systemName:icons[n]).symbolRenderingMode(.monochrome).font(.title3).foregroundStyle(active ? Color.onMango : Color.ink)
                                    Text(tabs[n]).font(.caption.weight(.semibold))
                                }.frame(maxWidth:.infinity,minHeight:52)
                                    .foregroundStyle(active ? Color.onMango : Color.ink)
                                    .background(active ? Color.mango : .clear,in:Capsule())
                                    .contentShape(Capsule())
                            }.accessibilityAddTraits(active ? .isSelected : [])
                        }
                    }.padding(5).floating().shadow(color:Color.ink.opacity(0.16),radius:9,y:3)
                }.padding(.horizontal,18).padding(.bottom,8).frame(maxWidth:650)
            }
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .sensoryFeedback(trigger:count) { old,new in new > old ? .impact(weight:.light) : nil }
        .task(id:phase) {
            guard phase == .active else { return }
            await m.watch()
        }
        .alert("Foodify",isPresented:Binding(get:{m.error != nil},set:{_ in m.error=nil})) {
            Button("OK") { m.error=nil }
        } message: { Text(m.error ?? "") }
        .confirmationDialog("Replace current bag?",isPresented:$clear,titleVisibility:.visible) {
            Button(reorder == nil ? "Clear bag" : "Replace bag",role:.destructive) { m.replace(reorder) }
        }
    }
    func go(_ n:Int) {
        withAnimation(glide) { m.selected=nil; m.tracking=nil; m.page=n }
        if n == 3 { Task { await m.refresh() } }
    }
    func title(_ s:String) -> some View { Text(s).font(.largeTitle.bold()).foregroundStyle(Color.ink) }
    func chip(_ s:String,_ on:Bool,_ fn:@escaping ()->Void) -> some View {
        Button(action:fn) {
            Text(s).font(.subheadline.bold()).padding(.horizontal,15).frame(minHeight:42)
                .foregroundStyle(on ? Color.onMango : Color.ink).background(on ? Color.mango : Color.cream,in:Capsule())
        }
    }
    /// A category, shown by one of its dishes.
    func kind(_ name:String,_ photo:String) -> some View {
        let on = category == name
        return Button { withAnimation(glide) { category=name } } label: {
            VStack(spacing:6) {
                Photo(id:photo).frame(width:62,height:62).clipShape(Circle()).padding(4)
                    .overlay { Circle().stroke(on ? Color.mango : .clear,lineWidth:4) }
                Text(name).font(.caption.weight(on ? .heavy : .medium))
            }
        }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : [])
    }
    func heart(_ s:Shop) -> some View {
        let saved = m.local.saved.contains(s.id)
        return Button {
            if saved { m.local.saved.remove(s.id) } else { m.local.saved.insert(s.id) }
        } label: {
            Image(systemName:saved ? "heart.fill" : "heart").foregroundStyle(Color.sambal).contentTransition(.symbolEffect(.replace))
                .frame(width:44,height:44).background(Color.surface,in:Circle())
        }.accessibilityLabel(saved ? "Unsave restaurant" : "Save restaurant")
    }
    var results: [Shop] {
        var a = m.shops.filter { s in
            if m.page == 1 { return m.local.saved.contains(s.id) }
            let terms = [s.name,s.category,s.area] + s.items.map(\.name)
            return (!free || s.fee == 0) && (category == "All" || category == s.category)
                && (query.isEmpty || terms.joined(separator:" ").localizedCaseInsensitiveContains(query))
        }
        if fast && m.page == 0 { a.sort { $0.mins < $1.mins } }
        return a
    }
    @ViewBuilder var explore: some View {
        if m.page == 0 {
            HStack {
                Button { go(4) } label: {
                    VStack(alignment:.leading) {
                        Text("DELIVER TO").font(.caption.bold()).foregroundStyle(Color.sambal)
                        Label(m.bag.address.isEmpty ? "Kuala Lumpur" : m.bag.address, systemImage:"location.fill")
                            .font(.headline).lineLimit(1)
                    }
                }
                Spacer()
                Wordmark().frame(width:116,height:45)
            }
            HStack {
                Image(systemName:"magnifyingglass")
                TextField("Search dishes or restaurants",text:$query).textFieldStyle(.plain)
                if !query.isEmpty { Button("Clear") { query="" } }
            }.panel()
            if query.isEmpty {
                Button { m.local.bag.promo="FEAST5"; m.error="FEAST5 applied. Spend RM 25 on food to save RM 5." } label: {
                    ZStack(alignment:.leading) {
                        Photo(id:"sushi")
                        LinearGradient(colors:[promoGround,promoGround.opacity(0.96),.clear],startPoint:.leading,endPoint:.trailing)
                        VStack(alignment:.leading,spacing:6) {
                            Photo(id:"foodify_light",logo:true).frame(width:85,height:32)
                            Text("RM 5 off").font(.largeTitle.bold())
                            Text("On food from RM 25").font(.subheadline)
                            Text("Use FEAST5  →").font(.caption.bold()).padding(10).background(promoInk,in:Capsule()).foregroundStyle(promoGround)
                        }.padding(20).foregroundStyle(promoInk)
                    }.frame(height:188).clipShape(RoundedRectangle(cornerRadius:22))
                }
            }
            ScrollView(.horizontal,showsIndicators:false) {
                HStack(spacing:14) {
                    kind("All","rice")
                    ForEach(m.shops) { kind($0.category,$0.id) }
                }.padding(.vertical,4)
            }
            HStack {
                Text("Around you").font(.title2.bold())
                Spacer()
                Button { go(1) } label: {
                    Label("Saved",systemImage:"heart.fill").font(.subheadline.bold()).foregroundStyle(Color.ink)
                        .padding(.horizontal,15).frame(minHeight:44).floating(true)
                }
            }
            HStack { chip("Free delivery",free) { withAnimation(glide) { free.toggle() } }; chip("Fastest",fast) { withAnimation(glide) { fast.toggle() } } }
        } else { Button("‹ Explore") { go(0) }; title("Saved places") }
        if m.shops.isEmpty {
            Notice(art:"something-wrong",title:"Something went wrong",detail:"We couldn’t load any restaurants.")
            Button { Task { await m.refresh() } } label: { Text("Try again").action() }
        } else if results.isEmpty {
            if m.page == 1 { Notice(art:"saved-empty",title:"No saved places yet",detail:"Tap a heart to save a place.") }
            else { Notice(art:"empty-bag",title:"No matches",detail:"Try another search or filter.") }
        }
        ForEach(Array(results.enumerated()),id:\.element.id) { n,s in
            Button { withAnimation(glide) { m.selected=s.id } } label: {
                VStack(alignment:.leading,spacing:0) {
                    Group {
                        // The shop page takes the photo while it is open.
                        if m.selected == s.id && !calm { Color.clear } else { Photo(id:s.id).matchedGeometryEffect(id:s.id,in:photos) }
                    }.frame(height:180)
                    details(s).padding(15)
                }.background(Color.cream).clipShape(RoundedRectangle(cornerRadius:22))
            }.buttonStyle(Press()).overlay(alignment:.topTrailing) { heart(s).padding(10) }
            .modifier(Settle(order:n,shown:settled))
        }
        // Rows arrive once per launch, not on every visit.
        Color.clear.frame(height:0).task { try? await Task.sleep(for:.seconds(1)); settled=true }
    }
    func details(_ s:Shop) -> some View {
        VStack(alignment:.leading,spacing:6) {
            HStack {
                Text(s.name).font(.title3.bold())
                Spacer()
                Text("★ " + s.rating).foregroundStyle(Color.sambal).bold()
            }
            Text("\(s.category) · \(s.area)").foregroundStyle(Color.muted)
            Text(s.closed == true ? "Paused" : "\(s.mins)–\(s.mins+10) min  ·  " + (s.fee == 0 ? "Free delivery" : rm(s.fee)+" delivery")).font(.subheadline.bold()).foregroundStyle(Color.ink)
        }
    }
    @ViewBuilder func menu(_ s:Shop) -> some View {
        details(s)
        if s.closed == true { Notice(art:"shop-closed",title:"Paused for now",detail:"This restaurant isn’t taking orders. Check back soon.") }
        Text("Menu").font(.title2.bold())
        if s.items.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"This restaurant is still setting up its menu.") }
        ForEach(s.items) { dish($0,s) }
    }
    func dish(_ i:Dish,_ s:Shop) -> some View {
        let n = m.bag.qty[i.id] ?? 0
        return VStack(alignment:.leading) {
            HStack {
                VStack(alignment:.leading,spacing:5) {
                    Text(i.name).font(.headline)
                    Text(i.detail).foregroundStyle(Color.muted).font(.subheadline)
                }
                Spacer()
                Photo(id:i.id).frame(width:96,height:96).clipShape(RoundedRectangle(cornerRadius:16))
            }
            HStack {
                Text(rm(i.price)).bold()
                Spacer()
                if n > 0 {
                    chip("−",false) { withAnimation(glide) { m.change(s,i.id,-1) } }.accessibilityLabel("Remove one")
                    Text("\(n)").monospacedDigit().contentTransition(.numericText())
                }
                if i.sold == true || s.closed == true { Text("Unavailable").foregroundStyle(Color.sambal) }
                else { chip("+",true) { withAnimation(glide) { m.change(s,i.id,1) } }.disabled(n >= 20).accessibilityLabel("Add one") }
            }
        }.panel()
    }
    var contact: some View {
        VStack(spacing:14) {
            TextField("Full name",text:$m.local.bag.name)
            TextField("Phone number",text:$m.local.bag.phone)
            TextField("Street, unit and city",text:$m.local.bag.address)
        }.textFieldStyle(.roundedBorder).panel()
    }
    func cost(_ key:String,_ value:Int) -> some View { HStack { Text(key); Spacer(); Text(rm(value)) } }
    @ViewBuilder var checkout: some View {
        Button("‹ Explore") { go(0) }
        title("Your bag")
        if let pending = m.local.pending {
            if m.offline { Notice(art:"no-connection",title:"No connection",detail:"Your order isn’t confirmed yet. Reconnect and retry.") }
            Text("Waiting for confirmation · " + rm(pending.total))
            Button("Retry same order") { Task { await m.send() } }.disabled(m.busy)
        } else if let s = m.shop, count > 0 {
            HStack {
                Text(s.name).font(.headline); Spacer()
                Button("Clear") { reorder=nil; clear=true }.foregroundStyle(Color.sambal)
            }
            ForEach(m.lines) { dish($0,s) }
            Button("＋ Add more") { withAnimation(glide) { m.selected=s.id } }
            Picker("Method",selection:$m.local.bag.pickup) {
                Text("Delivery").tag(false); Text("Pickup").tag(true)
            }.pickerStyle(.segmented)
            if m.bag.pickup { Text("Collect at " + s.area) }
            contact
            TextField("Instructions for the kitchen",text:$m.local.bag.note).textFieldStyle(.roundedBorder)
            TextField("Promo code (FEAST5)",text:$m.local.bag.promo).textFieldStyle(.roundedBorder)
                .onChange(of:m.bag.promo) { _,v in m.local.bag.promo=v.uppercased() }
            if !m.bag.promo.isEmpty && m.discount == 0 { Text("Use FEAST5 with RM 25 or more, or clear the code.").foregroundStyle(Color.sambal) }
            VStack(spacing:10) {
                cost("Food",m.subtotal); cost("Delivery",m.fee); cost("Savings",-m.discount)
                Divider(); cost("Cash at handoff",m.total).bold()
            }.panel()
            Button { Task { await m.send() } } label: { Text("Place order · "+rm(m.total)).action() }
                .disabled(m.busy || s.closed == true || m.lines.contains { $0.sold == true })
        } else {
            Notice(art:"empty-bag",title:"Your bag is empty",detail:"Add a dish to get started.")
            Button { go(0) } label: { Text("Find food").action() }
        }
    }
    @ViewBuilder var history: some View {
        title("Orders")
        if m.local.orders.isEmpty {
            if m.offline { Notice(art:"no-connection",title:"No connection",detail:"Reconnect to see your orders.") }
            else { Notice(art:"orders-empty",title:"No orders yet",detail:"Your orders will appear here.") }
        }
        ForEach(m.local.orders) { o in
            VStack(alignment:.leading,spacing:12) {
                HStack(spacing:12) {
                    Photo(id:o.shop).frame(width:68,height:60).clipShape(RoundedRectangle(cornerRadius:15))
                    VStack(alignment:.leading,spacing:6) {
                        Text(m.shops.first { $0.id == o.shop }?.name ?? o.shop).font(.headline)
                        Text("#\(o.id.prefix(8)) · \(o.created.prefix(10))").font(.caption)
                    }
                }
                Text(o.status).font(.title3.bold()).foregroundStyle(Color.ink)
                if o.status == "Cancelled" { Art(name:"order-cancelled").frame(maxWidth:.infinity,maxHeight:130) }
                if let why = o.reason { Text("The shop declined it: \(why).") }
                Text(o.summary)
                Text((o.pickup ? "Pickup" : "Delivery")+" · "+rm(o.total))
                if o.active {
                    Button { withAnimation(glide) { m.tracking=o.id } } label: { Text("Track order").action() }.buttonStyle(Press())
                }
                actions(o)
            }.frame(maxWidth:.infinity,alignment:.leading).panel().disabled(m.busy)
        }
    }
    /// What the customer can still do with an order.
    @ViewBuilder func actions(_ o:Order) -> some View {
        if o.status == "Received" {
            Button("Cancel order",role:.destructive) { Task { await m.send(["id":o.id,"status":"Cancelled"]) } }
                .foregroundStyle(Color.sambal).frame(minHeight:44)
        }
        if o.status == "Completed" {
            HStack { ForEach(1...5,id:\.self) { n in
                Button(n <= o.rating ? "★" : "☆") { Task { await m.send(["id":o.id,"rating":n]) } }
                    .font(.title).foregroundStyle(Color.sambal).buttonStyle(Press()).accessibilityLabel("\(n) stars")
            } }
        }
        if !o.active || m.tracking == nil {
            Button("Order again") {
                if count > 0 { reorder=o; clear=true } else { withAnimation(glide) { m.replace(o) } }
            }.bold().padding(.horizontal,16).frame(minHeight:44).background(Color.surface,in:Capsule())
        }
    }
}
