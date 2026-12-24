import SwiftUI

// sRGB inks from the Foodify wordmark and supporting warm surfaces.
private let cocoa = Color(.sRGB, red:82/255, green:55/255, blue:0)
private let cream = Color(.sRGB, red:1, green:239/255, blue:199/255)
private let ivory = Color(.sRGB, red:1, green:252/255, blue:245/255)
private let caramel = Color(.sRGB, red:134/255, green:71/255, blue:17/255)
private let muted = Color(.sRGB, red:112/255, green:86/255, blue:57/255)
private let toast = Color(.sRGB, red:234/255, green:214/255, blue:172/255)
private let tabs = ["Explore","Orders","Profile"]
private let destinations = [0,3,4]
private let icons = ["house.fill","list.bullet.rectangle","person.fill"]

@main struct Foodify: App {
    var body: some Scene {
        WindowGroup { Content().preferredColorScheme(.light) }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}

private struct Photo: View {
    let id: String
    var logo = false
    @MainActor private static let cache = NSCache<NSString, NativeImage>()
    #if os(macOS)
    typealias NativeImage = NSImage
    #else
    typealias NativeImage = UIImage
    #endif

    private var photo: NativeImage? {
        if let cached = Self.cache.object(forKey:id as NSString) { return cached }
        guard let path = Bundle.main.path(forResource:id, ofType:logo ? "png" : "jpg"),
              let loaded = NativeImage(contentsOfFile:path) else { return nil }
        Self.cache.setObject(loaded, forKey:id as NSString)
        return loaded
    }

    var body: some View {
        GeometryReader { g in
            if let photo {
                #if os(macOS)
                let image = Image(nsImage: photo)
                #else
                let image = Image(uiImage: photo)
                #endif
                image
                .resizable().aspectRatio(contentMode:logo ? .fit : .fill)
                .frame(width:g.size.width,height:g.size.height).clipped()
                .accessibilityHidden(true)
            }
        }
    }
}
private extension View {
    @ViewBuilder func floating(_ interactive: Bool = false) -> some View {
        if #available(iOS 26.0, macOS 26.0, *) {
            background(ivory.opacity(0.87), in: Capsule()).glassEffect(interactive ? .regular.interactive() : .regular, in: .capsule)
        } else {
            background(.regularMaterial, in: Capsule())
        }
    }
    func panel() -> some View {
        padding(16).background(ivory,in:RoundedRectangle(cornerRadius:20))
    }
    func action() -> some View {
        font(.headline).foregroundStyle(cream).frame(maxWidth:.infinity).padding(14)
            .background(cocoa,in:Capsule())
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
    @Environment(\.scenePhase) var phase
    var count: Int { m.bag.qty.values.reduce(0,+) }
    var body: some View {
        VStack(spacing:0) {
            if m.offline {
                Button("Offline · Showing saved data · Retry") { Task { await m.refresh() } }
                    .padding(10).foregroundStyle(caramel)
            }
            ScrollView {
                LazyVStack(alignment:.leading, spacing:16) {
                    if let shop = m.shops.first(where: { $0.id == m.selected }) {
                        menu(shop)
                    } else {
                        switch m.page {
                        case 0,1: explore
                        case 2: checkout
                        case 3: history
                        default:
                            title("Your profile")
                            Text("Contact & delivery").font(.headline)
                            contact
                            Label("Saved on this device",systemImage:"checkmark.circle.fill").foregroundStyle(cocoa)
                            Button { go(1) } label: {
                                HStack {
                                    Label("Saved places",systemImage:"heart.fill")
                                    Spacer()
                                    Text("\(m.local.saved.count)  ›")
                                }.panel().foregroundStyle(cocoa)
                            }
                            VStack(spacing:10) {
                                Photo(id:"foodify",logo:true).frame(width:190,height:74)
                                    .accessibilityElement(children:.ignore).accessibilityLabel("Foodify")
                            }.frame(maxWidth:.infinity).padding(22)
                                .background(ivory,in:RoundedRectangle(cornerRadius:26))
                        }
                    }
                }.padding(18).frame(maxWidth:650)
            }.id(m.selected ?? String(m.page)).refreshable { await m.refresh() }
            .safeAreaInset(edge:.bottom,spacing:0) {
                VStack(spacing:8) {
                    if count > 0 && (m.page != 2 || m.selected != nil) {
                        Button { go(2) } label: {
                            HStack {
                                Label("View bag  ·  \(count)",systemImage:"bag.fill")
                                Spacer()
                                Text(rm(m.total))
                            }.action()
                        }
                    }
                    HStack(spacing:3) {
                        ForEach(tabs.indices,id:\.self) { n in
                            let active = (m.page < 3 ? 0 : m.page) == destinations[n]
                            Button { go(destinations[n]) } label: {
                                VStack(spacing:3) {
                                    Image(systemName:icons[n]).symbolRenderingMode(.monochrome).font(.title3).foregroundStyle(active ? cream : cocoa)
                                    Text(tabs[n]).font(.caption.weight(.semibold))
                                }.frame(maxWidth:.infinity,minHeight:52)
                                    .foregroundStyle(active ? cream : cocoa)
                                    .background(active ? cocoa : .clear,in:Capsule())
                                    .contentShape(Capsule())
                            }.accessibilityAddTraits(active ? .isSelected : [])
                        }
                    }.padding(5).floating().shadow(color:cocoa.opacity(0.16),radius:9,y:3)
                }.padding(.horizontal,18).padding(.bottom,8).frame(maxWidth:650)
            }
        }
        .foregroundStyle(cocoa).background(cream.ignoresSafeArea()).buttonStyle(.plain).tint(cocoa)
        .task(id:phase) {
            guard phase == .active else { return }
            await m.refresh()
            while !Task.isCancelled {
                do { try await Task.sleep(for:.seconds(8)) } catch { break }
                if m.page == 3 || m.local.pending != nil { await m.refresh() }
            }
        }
        .alert("Foodify",isPresented:Binding(get:{m.error != nil},set:{_ in m.error=nil})) {
            Button("OK") { m.error=nil }
        } message: { Text(m.error ?? "") }
        .confirmationDialog("Replace current bag?",isPresented:$clear,titleVisibility:.visible) {
            Button(reorder == nil ? "Clear bag" : "Replace bag",role:.destructive) { m.replace(reorder) }
        }
    }
    func go(_ n:Int) {
        m.selected=nil; m.page=n
        if n == 3 { Task { await m.refresh() } }
    }
    func title(_ s:String) -> some View { Text(s).font(.largeTitle.bold()).foregroundStyle(cocoa) }
    func chip(_ s:String,_ on:Bool,_ fn:@escaping ()->Void) -> some View {
        Button(action:fn) {
            Text(s).font(.subheadline.bold()).padding(.horizontal,15).frame(minHeight:42)
                .foregroundStyle(on ? cream : cocoa).background(on ? cocoa : ivory,in:Capsule())
        }
    }
    func heart(_ s:Shop) -> some View {
        let saved = m.local.saved.contains(s.id)
        return Button {
            if saved { m.local.saved.remove(s.id) } else { m.local.saved.insert(s.id) }
        } label: {
            Image(systemName:saved ? "heart.fill" : "heart").foregroundStyle(caramel)
                .frame(width:44,height:44).background(ivory,in:Circle())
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
                        Text("DELIVER TO").font(.caption.bold()).foregroundStyle(caramel)
                        Label(m.bag.address.isEmpty ? "Kuala Lumpur" : m.bag.address, systemImage:"location.fill")
                            .font(.headline).lineLimit(1)
                    }
                }
                Spacer()
                Photo(id:"foodify",logo:true).frame(width:116,height:45)
                    .accessibilityElement(children:.ignore).accessibilityLabel("Foodify")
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
                        LinearGradient(colors:[cocoa,cocoa.opacity(0.96),.clear],startPoint:.leading,endPoint:.trailing)
                        VStack(alignment:.leading,spacing:6) {
                            Photo(id:"foodify_light",logo:true).frame(width:85,height:32)
                            Text("RM 5 off").font(.largeTitle.bold())
                            Text("On food from RM 25").font(.subheadline)
                            Text("Use FEAST5  →").font(.caption.bold()).padding(10).background(cream,in:Capsule()).foregroundStyle(cocoa)
                        }.padding(20).foregroundStyle(cream)
                    }.frame(height:188).clipShape(RoundedRectangle(cornerRadius:22))
                }
            }
            ScrollView(.horizontal,showsIndicators:false) {
                HStack {
                    ForEach(["All"] + m.shops.map(\.category),id:\.self) { c in
                        chip(c,category==c) { category=c }
                    }
                }
            }
            HStack {
                Text("Around you").font(.title2.bold())
                Spacer()
                Button { go(1) } label: {
                    Label("Saved",systemImage:"heart.fill").font(.subheadline.bold()).foregroundStyle(cocoa)
                        .padding(.horizontal,15).frame(minHeight:44).floating(true)
                }
            }
            HStack { chip("Free delivery",free) { free.toggle() }; chip("Fastest",fast) { fast.toggle() } }
        } else { Button("‹ Explore") { go(0) }; title("Saved places") }
        if results.isEmpty { Text(m.page == 1 ? "Tap a heart to save a place." : "No matches. Try another search or filter.") }
        ForEach(results) { s in
            Button { m.selected=s.id } label: {
                VStack(alignment:.leading,spacing:0) {
                    Photo(id:s.id).frame(height:180)
                    details(s).padding(15)
                }.background(ivory).clipShape(RoundedRectangle(cornerRadius:22))
            }.overlay(alignment:.topTrailing) { heart(s).padding(10) }
        }
    }
    func details(_ s:Shop) -> some View {
        VStack(alignment:.leading,spacing:6) {
            HStack {
                Text(s.name).font(.title3.bold())
                Spacer()
                Text("★ " + s.rating).foregroundStyle(caramel).bold()
            }
            Text("\(s.category) · \(s.area)").foregroundStyle(muted)
            Text(s.closed == true ? "Paused" : "\(s.mins)–\(s.mins+10) min  ·  " + (s.fee == 0 ? "Free delivery" : rm(s.fee)+" delivery")).font(.subheadline.bold()).foregroundStyle(cocoa)
        }
    }
    @ViewBuilder func menu(_ s:Shop) -> some View {
        Photo(id:s.id).frame(height:200).clipShape(RoundedRectangle(cornerRadius:22))
            .overlay(alignment:.top) {
                HStack {
                    Button { m.selected=nil } label: {
                        Image(systemName:"chevron.left").foregroundStyle(cocoa).bold().frame(width:44,height:44).floating(true)
                    }.accessibilityLabel("Back")
                    Spacer()
                    heart(s)
                }.padding(12)
            }
        details(s)
        Text("Menu").font(.title2.bold())
        ForEach(s.items) { dish($0,s) }
    }
    func dish(_ i:Dish,_ s:Shop) -> some View {
        let n = m.bag.qty[i.id] ?? 0
        return VStack(alignment:.leading) {
            HStack {
                VStack(alignment:.leading,spacing:5) {
                    Text(i.name).font(.headline)
                    Text(i.detail).foregroundStyle(muted).font(.subheadline)
                }
                Spacer()
                Photo(id:i.id).frame(width:96,height:96).clipShape(RoundedRectangle(cornerRadius:16))
            }
            HStack {
                Text(rm(i.price)).bold()
                Spacer()
                if n > 0 {
                    chip("−",false) { m.change(s,i.id,-1) }.accessibilityLabel("Remove one")
                    Text("\(n)")
                }
                if i.sold == true || s.closed == true { Text("Unavailable").foregroundStyle(caramel) }
                else { chip("+",true) { m.change(s,i.id,1) }.disabled(n >= 20).accessibilityLabel("Add one") }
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
            Text("Waiting for confirmation · " + rm(pending.total))
            Button("Retry same order") { Task { await m.send() } }.disabled(m.busy)
        } else if let s = m.shop, count > 0 {
            HStack {
                Text(s.name).font(.headline); Spacer()
                Button("Clear") { reorder=nil; clear=true }.foregroundStyle(caramel)
            }
            ForEach(m.lines) { dish($0,s) }
            Button("＋ Add more") { m.selected=s.id }
            Picker("Method",selection:$m.local.bag.pickup) {
                Text("Delivery").tag(false); Text("Pickup").tag(true)
            }.pickerStyle(.segmented)
            if m.bag.pickup { Text("Collect at " + s.area) }
            contact
            TextField("Instructions for the kitchen",text:$m.local.bag.note).textFieldStyle(.roundedBorder)
            TextField("Promo code (FEAST5)",text:$m.local.bag.promo).textFieldStyle(.roundedBorder)
                .onChange(of:m.bag.promo) { _,v in m.local.bag.promo=v.uppercased() }
            if !m.bag.promo.isEmpty && m.discount == 0 { Text("Use FEAST5 with RM 25 or more, or clear the code.").foregroundStyle(caramel) }
            VStack(spacing:10) {
                cost("Food",m.subtotal); cost("Delivery",m.fee); cost("Savings",-m.discount)
                Divider(); cost("Cash at handoff",m.total).bold()
            }.panel()
            Button { Task { await m.send() } } label: { Text("Place order · "+rm(m.total)).action() }
                .disabled(m.busy || s.closed == true || m.lines.contains { $0.sold == true })
        } else { Text("Your bag is empty."); Button("Find food") { go(0) } }
    }
    @ViewBuilder var history: some View {
        title("Orders")
        if m.local.orders.isEmpty { Text("Your orders will appear here.") }
        ForEach(m.local.orders) { o in
            VStack(alignment:.leading,spacing:12) {
                HStack(spacing:12) {
                    Photo(id:o.shop).frame(width:68,height:60).clipShape(RoundedRectangle(cornerRadius:15))
                    VStack(alignment:.leading,spacing:6) {
                        Text(m.shops.first { $0.id == o.shop }?.name ?? o.shop).font(.headline)
                        Text("#\(o.id.prefix(8)) · \(o.created.prefix(10))").font(.caption)
                    }
                }
                Text(o.status).font(.title3.bold()).foregroundStyle(cocoa)
                if o.status != "Cancelled" {
                    let stages = o.pickup ? ["Received","Preparing","Ready","Completed"] : ["Received","Preparing","Ready","On the way","Completed"]
                    HStack(spacing:4) {
                        ForEach(stages.indices,id:\.self) { k in
                            Capsule().fill(k <= (stages.firstIndex(of:o.status) ?? 0) ? cocoa : toast).frame(height:6)
                        }
                    }
                }
                Text(o.summary)
                Text((o.pickup ? "Pickup" : "Delivery")+" · "+rm(o.total))
                if o.status == "Received" {
                    Button("Cancel order",role:.destructive) { Task { await m.send(["id":o.id,"status":"Cancelled"]) } }
                }
                if o.status == "Completed" {
                    HStack { ForEach(1...5,id:\.self) { n in
                        Button(n <= o.rating ? "★" : "☆") { Task { await m.send(["id":o.id,"rating":n]) } }.font(.title).foregroundStyle(caramel)
                    } }
                }
                Button("Order again") {
                    if count > 0 { reorder=o; clear=true } else { m.replace(o) }
                }.bold().foregroundStyle(cocoa).padding(.horizontal,16).frame(minHeight:44).background(cream,in:Capsule())
            }.frame(maxWidth:.infinity,alignment:.leading).panel().disabled(m.busy)
        }
    }
}
