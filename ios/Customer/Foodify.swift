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
    @State private var halal = false
    @State private var veg = false
    @State private var fast = false
    @State private var top = false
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
                                Image(systemName:"bag.fill")
                                VStack(alignment:.leading,spacing:1) {
                                    Text("View bag  ·  \(count)")
                                    if !m.bag.pickup { Text(m.fee == 0 ? "Free delivery" : "Includes "+delivery(m.fee)).font(.caption) }
                                }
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
                    // The total and the button stay in sight for the whole page.
                    if m.page == 2 && m.selected == nil && order == nil && count > 0 && m.local.pending == nil, let s = m.shop {
                        let off = m.busy || s.away != nil || m.lines.contains { $0.dish.sold == true }
                        Button { Task { await m.send() } } label: {
                            HStack { Text("Place order"); Spacer(); Text(rm(m.total)).monospacedDigit() }.contentTransition(.numericText()).action()
                        }.buttonStyle(Press()).disabled(off).opacity(off ? 0.5 : 1)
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
        .sheet(item:$m.choosing) { c in
            if let s = m.shops.first(where:{ $0.id == c.shop }), let i = s.items.first(where:{ $0.id == c.dish }) {
                DishSheet(m:m,s:s,i:i,old:m.lines.first { $0.id == c.line })
            }
        }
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
            return (!free || s.fee == 0) && (!halal || s.halal != nil)
                && (!veg || s.items.contains { $0.veg == true && $0.sold != true }) && (category == "All" || category == s.category)
                && (query.isEmpty || terms.joined(separator:" ").localizedCaseInsensitiveContains(query))
        }
        if fast && m.page == 0 { a.sort { $0.mins < $1.mins } }
        if top && m.page == 0 { a.sort { $0.rating > $1.rating } }
        // Closed ones last.
        if m.page == 0 { a = a.filter { $0.away == nil } + a.filter { $0.away != nil } }
        return a
    }
    /// The latest finished order from each open shop.
    var again: [(Shop,Order)] {
        var seen = Set<String>()
        return m.local.orders.filter { $0.status == "Completed" && seen.insert($0.shop).inserted }
            .compactMap { o in m.shops.first { $0.id == o.shop && $0.away == nil }.map { ($0,o) } }
    }
    func section(_ s:String) -> some View { Text(s).font(.title2.bold()).accessibilityAddTraits(.isHeader) }
    func delivery(_ fee:Int) -> String { fee == 0 ? "Free delivery" : rm(fee)+" delivery" }
    func wait(_ s:Shop) -> String { "\(s.mins)–\(s.mins+10) min" }
    /// Something the customer finished before, ready to go back in the bag.
    func reorderCard(_ s:Shop,_ o:Order) -> some View {
        Button { again(o) } label: {
            VStack(alignment:.leading,spacing:2) {
                Photo(id:s.art).frame(width:230,height:112).clipShape(RoundedRectangle(cornerRadius:20)).padding(.bottom,6)
                Text(s.name).font(.headline).lineLimit(1)
                Text(o.summary).font(.subheadline).foregroundStyle(Color.muted).lineLimit(1)
                Text(wait(s)+"  ·  "+delivery(s.fee)).font(.subheadline)
            }.frame(width:230,alignment:.leading)
        }.buttonStyle(Press())
    }
    func again(_ o:Order) {
        if count > 0 { reorder=o; clear=true } else { withAnimation(glide) { m.replace(o) } }
    }
    var promo: some View {
        let on = m.bag.promo == "FEAST5"
        return Button { m.local.bag.promo="FEAST5" } label: {
            VStack(alignment:.leading,spacing:3) {
                Text("RM 5 off food from RM 25").font(.headline)
                Text(on ? "✓ FEAST5 is in your bag" : "Tap to use FEAST5").font(.subheadline)
            }.padding(16).padding(.trailing,110).frame(maxWidth:.infinity,alignment:.leading).foregroundStyle(promoInk)
                .background(alignment:.trailing) { Photo(id:"sushi").frame(width:110).clipped() }
                .background(promoGround).clipShape(RoundedRectangle(cornerRadius:20))
        }.buttonStyle(Press()).allowsHitTesting(!on)
    }
    @ViewBuilder var explore: some View {
        if m.page == 0 {
            HStack {
                Button { go(4) } label: {
                    VStack(alignment:.leading) {
                        Text("Deliver to").font(.footnote).foregroundStyle(Color.muted)
                        Text((m.bag.address.isEmpty ? "Kuala Lumpur" : m.bag.address)+" ▾").font(.headline).lineLimit(1)
                    }
                }
                Spacer()
                Button { go(1) } label: { Image(systemName:"heart").font(.title3).frame(width:44,height:44).contentShape(Rectangle()) }
                    .accessibilityLabel("Saved places")
            }
            HStack {
                Image(systemName:"magnifyingglass")
                TextField("Search dishes or restaurants",text:$query).textFieldStyle(.plain)
                if !query.isEmpty { Button("Clear") { query="" } }
            }.padding(.horizontal,18).padding(.vertical,14).background(Color.cream,in:Capsule())
            ScrollView(.horizontal,showsIndicators:false) {
                HStack(spacing:14) {
                    kind("All","rice")
                    ForEach(m.shops) { kind($0.category,$0.id) }
                }.padding(.vertical,4)
            }
            ScrollView(.horizontal,showsIndicators:false) {
                HStack {
                    chip("Free delivery",free) { withAnimation(glide) { free.toggle() } }
                    chip("Halal certified",halal) { withAnimation(glide) { halal.toggle() } }
                    chip("Vegetarian",veg) { withAnimation(glide) { veg.toggle() } }
                    chip("Fastest",fast) { withAnimation(glide) { fast.toggle(); top=false } }
                    chip("Top rated",top) { withAnimation(glide) { top.toggle(); fast=false } }
                }
            }
            // Browsing only: a search or filter goes straight to its results.
            if query.isEmpty && category == "All" && !free && !halal && !veg && !fast && !top {
                if !again.isEmpty {
                    section("Order again")
                    ScrollView(.horizontal,showsIndicators:false) {
                        HStack(alignment:.top,spacing:14) { ForEach(again,id:\.1.id) { reorderCard($0,$1) } }
                    }
                }
                promo
            }
            section("Around you")
        } else { Button("‹ Explore") { go(0) }; title("Saved places") }
        if m.shops.isEmpty {
            Notice(art:"something-wrong",title:"Something went wrong",detail:"We couldn’t load any restaurants.")
            Button { Task { await m.refresh() } } label: { Text("Try again").action() }
        } else if results.isEmpty {
            if m.page == 1 { Notice(art:"saved-empty",title:"No saved places yet",detail:"Tap a heart to save a place.") }
            else { Notice(art:"empty-bag",title:"No matches",detail:halal ? "We only show halal restaurants whose certificate we’ve checked." : "Try another search or filter.") }
        }
        ForEach(Array(results.enumerated()),id:\.element.id) { n,s in
            Button { withAnimation(glide) { m.selected=s.id } } label: {
                VStack(alignment:.leading,spacing:0) {
                    Group {
                        // The shop page takes the photo while it is open.
                        if m.selected == s.id && !calm { Color.clear } else { Photo(id:s.art).matchedGeometryEffect(id:s.id,in:photos) }
                    }.frame(height:168).clipShape(RoundedRectangle(cornerRadius:20))
                    details(s).padding(.top,8).padding(.bottom,6)
                }
            }.buttonStyle(Press()).overlay(alignment:.topTrailing) { heart(s).padding(10) }
            .modifier(Settle(order:n,shown:settled))
        }
        // Rows arrive once per launch, not on every visit.
        Color.clear.frame(height:0).task { try? await Task.sleep(for:.seconds(1)); settled=true }
    }
    func details(_ s:Shop) -> some View {
        VStack(alignment:.leading,spacing:3) {
            HStack {
                Text(s.name).font(.title3.bold())
                Spacer()
                Text("★ " + s.rating).bold()
            }
            // The fee is on every card, so it is never a surprise at checkout.
            if let away = s.away { Text(away) } else {
                let fee = Text(delivery(s.fee)).bold().foregroundStyle(s.fee == 0 ? Color.pandan : Color.ink)
                Text("\(fee)  ·  \(wait(s))")
            }
            Text("\(s.category) · \(s.area)").foregroundStyle(Color.muted)
            if s.halal != nil { Text("✓ Halal certified").bold().foregroundStyle(Color.pandan) }
        }.font(.subheadline)
    }
    @ViewBuilder func menu(_ s:Shop) -> some View {
        details(s)
        if let c = s.halal { Text("Certificate \(c.number) · valid until \(c.day)").font(.subheadline).foregroundStyle(Color.muted) }
        if s.closed == true { Notice(art:"shop-closed",title:"Paused for now",detail:"This restaurant isn’t taking orders. Check back soon.") }
        else if let shut = s.shut { Notice(art:"shop-closed",title:"Closed now",detail:shut+". You can still look at the menu.") }
        Text("Menu").font(.title2.bold())
        let some = s.items.filter { $0.veg == true }
        let dishes = veg && !some.isEmpty ? some : s.items
        if !some.isEmpty && some.count < s.items.count { chip("Vegetarian only",veg) { withAnimation(glide) { veg.toggle() } } }
        if s.items.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"This restaurant is still setting up its menu.") }
        VStack(spacing:0) {
            ForEach(dishes) { i in
                if i.id != dishes.first?.id { Divider() }
                dish(i,s)
            }
        }
        if let hours = s.hours {
            section("Opening hours")
            VStack(spacing:8) {
                ForEach(Array(zip(days,hours)),id:\.0) { name,day in
                    HStack { Text(name); Spacer(); Text(span(day)).foregroundStyle(day == nil ? Color.muted : Color.ink) }.accessibilityElement(children:.combine)
                }
            }
        }
    }
    /// A dish on the menu, or one line of the bag.
    func dish(_ i:Dish,_ s:Shop,_ line:Line? = nil) -> some View {
        let out = i.sold == true || s.away != nil
        // On the menu one dish can be several lines, which only the bag can tell apart.
        let mine = line.map { [$0] } ?? (m.bag.shop == s.id ? m.lines.filter { $0.dish.id == i.id } : [])
        let pick = line?.pick ?? Pick(dish:i.id)
        let choose = { m.choosing = Choosing(shop:s.id,dish:i.id,line:line?.id) }
        return HStack(alignment:.top,spacing:16) {
            Button(action:choose) {
                VStack(alignment:.leading,spacing:4) {
                    Text(i.name).font(.headline)
                    Text(line.map { rm($0.unit) } ?? (i.sizes?.isEmpty == false ? "From "+rm(i.from) : rm(i.price)))
                    if let line {
                        ForEach(line.pick.chosen,id:\.self) { Text($0).font(.subheadline).foregroundStyle(Color.muted) }
                        if !line.pick.note.isEmpty { Text("“\(line.pick.note)”").font(.subheadline).foregroundStyle(Color.muted) }
                        if !out { Text("Change").font(.subheadline.bold()).underline() }
                    } else {
                        Text(i.detail).foregroundStyle(Color.muted).font(.subheadline)
                        if i.veg == true { Text("Vegetarian").font(.subheadline.bold()).foregroundStyle(Color.pandan) }
                    }
                    if out { Text("Unavailable").bold().foregroundStyle(Color.sambal) }
                }.multilineTextAlignment(.leading).frame(maxWidth:.infinity,minHeight:120,alignment:.topLeading).contentShape(Rectangle())
            }
            Photo(id:i.art).frame(width:120,height:120).clipShape(RoundedRectangle(cornerRadius:20)).opacity(out ? 0.45 : 1)
                .onTapGesture(perform:choose)
                .overlay(alignment:.bottomTrailing) {
                    Stepper(name:i.name,n:mine.reduce(0) { $0+$1.n },
                            less:mine.count == 1 && mine[0].id == pick.key ? { withAnimation(glide) { m.change(s,pick,-1) } } : nil,
                            more:out ? nil : line == nil && i.custom ? choose : { withAnimation(glide) { m.change(s,pick,1) } }).padding(4)
                }
        }.padding(.vertical,14)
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
            Picker("Method",selection:$m.local.bag.pickup) {
                Text("Delivery").tag(false); Text("Pickup").tag(true)
            }.pickerStyle(.segmented)
            if let away = s.away { Text(away).bold().foregroundStyle(Color.sambal) }
            else { Text(m.bag.pickup ? "Collect at "+s.area : "Arrives in about "+wait(s)).font(.headline) }
            VStack(spacing:0) {
                ForEach(m.lines) { l in
                    if l.id != m.lines.first?.id { Divider() }
                    dish(l.dish,s,l)
                }
            }
            Button("＋ Add more") { withAnimation(glide) { m.selected=s.id } }
            contact
            TextField("Instructions for the kitchen",text:$m.local.bag.note).textFieldStyle(.roundedBorder)
            TextField("Promo code (FEAST5)",text:$m.local.bag.promo).textFieldStyle(.roundedBorder)
                .onChange(of:m.bag.promo) { _,v in m.local.bag.promo=v.uppercased() }
            if !m.bag.promo.isEmpty && m.discount == 0 { Text("Use FEAST5 with RM 25 or more, or clear the code.").foregroundStyle(Color.sambal) }
            VStack(spacing:10) {
                cost("Food",m.subtotal); cost("Delivery",m.fee)
                if m.discount > 0 { cost("Savings",-m.discount) }
                Divider(); cost("Cash at handoff",m.total).bold()
            }.panel()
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
                    Photo(id:m.shops.first { $0.id == o.shop }?.art ?? o.shop).frame(width:68,height:60).clipShape(RoundedRectangle(cornerRadius:15))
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
        // The order's own page has stars for everyone.
        if o.status == "Completed" && m.tracking == nil {
            HStack { ForEach(1...5,id:\.self) { n in
                Button(n <= o.rating ? "★" : "☆") { Task { await m.send(["id":o.id,"rating":n]) } }
                    .font(.title).foregroundStyle(Color.sambal).buttonStyle(Press()).accessibilityLabel("\(n) stars")
            } }
        }
        if !o.active || m.tracking == nil {
            Button("Order again") {
                again(o)
            }.bold().padding(.horizontal,16).frame(minHeight:44).background(Color.surface,in:Capsule())
        }
    }
}
