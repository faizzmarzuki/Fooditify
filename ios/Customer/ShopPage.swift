import SwiftUI

/// A part of a menu. Dishes without one come last.
private struct Part: Identifiable {
    let id: String
    let dishes: [Dish]
    static func of(_ dishes: [Dish]) -> [Part] {
        var names: [String] = []
        for d in dishes { if let s = d.section, !s.isEmpty, !names.contains(s) { names.append(s) } }
        let rest = dishes.filter { ($0.section ?? "").isEmpty }
        return names.map { n in Part(id:n,dishes:dishes.filter { $0.section == n }) }+(rest.isEmpty ? [] : [Part(id:"More",dishes:rest)])
    }
}
/// A shop's page. The tapped photo grows into it, and gives way to a title bar on scroll.
struct ShopPage: View {
    @ObservedObject var m: Store
    let shop: Shop
    @Binding var veg: Bool
    private let tall = 300.0
    /// 0 with the photo open, 1 once the title bar has replaced it.
    @State private var folded = 0.0
    @State private var query = ""
    @State private var about = false
    /// How far down the title bar reaches, and how tall the tabs under it are.
    @State private var bar = 100.0
    @State private var tabs = 56.0
    /// The parts whose title has reached the tabs.
    @State private var passed = Set<String>()
    /// The tab they tapped. It stays chosen when its part is too short to reach the top, until they scroll on.
    @State private var tapped: (id: String,until: Date)?
    var body: some View {
        let some = shop.items.filter { $0.veg == true }
        let dishes = veg && !some.isEmpty ? some : shop.items
        let words = query.tidy
        let found = words.isEmpty ? dishes : dishes.filter { ($0.name+" "+$0.detail+" "+($0.section ?? "")).localizedCaseInsensitiveContains(words) }
        let parts = words.isEmpty ? Part.of(found) : []
        ScrollViewReader { scroll in
            ScrollView {
                VStack(spacing:0) {
                    Photo(id:shop.art).frame(height:tall)
                        .visualEffect { photo, g in
                            let y = UIAccessibility.isReduceMotionEnabled ? 0 : g.frame(in:.scrollView).minY
                            return photo.scaleEffect(max(1,1+y/g.size.height),anchor:.bottom).offset(y:max(0,-y)/2)
                        }
                        .onGeometryChange(for:Double.self) { [tall] g in min(1,max(0,(-g.frame(in:.scrollView).minY-tall+190)/60)) } action: { folded = $0 }
                    VStack(alignment:.leading,spacing:12) {
                        Details(s:shop,large:true)
                        Item(icon:"info.circle",title:"About this restaurant",detail:hours) { about = true }
                        if shop.closed == true {
                            Notice(art:"shop-closed",title:"Paused for now",detail:"This restaurant isn’t taking orders. Check back soon.")
                            other
                        } else if let shut = shop.shut {
                            Notice(art:"shop-closed",title:"Closed now",detail:shut+". You can still look at the menu.")
                            other
                        } else if !shop.items.isEmpty && shop.items.allSatisfy({ $0.sold == true }) {
                            Notice(art:"sold-out",title:"Sold out for now",detail:"Every dish is sold out. Check back later.")
                            other
                        }
                        Heading("Menu").padding(.top,12)
                        if shop.items.count > 5 { Search(label:"Search this menu",text:$query) }
                        if !some.isEmpty && some.count < shop.items.count { Chip(label:"Vegetarian only",on:veg) { withAnimation(Motion.move) { veg.toggle() } } }
                        if shop.items.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"This restaurant is still setting up its menu.") }
                        else if found.isEmpty {
                            Notice(art:"search-empty",title:"Nothing found",detail:"No dish here matches “\(words)”.")
                            Quiet(label:"Show the whole menu") { query = ""; veg = false }
                        }
                        if parts.count > 1 {
                            strip(parts,scroll)
                            ForEach(parts) { p in
                                VStack(alignment:.leading,spacing:0) {
                                    Subhead(p.id).padding(.top,12)
                                        .onGeometryChange(for:Bool.self) { [bar,tabs] g in g.frame(in:.scrollView).minY < bar+tabs+24 } action: { on in
                                            if on { passed.insert(p.id) } else { passed.remove(p.id) }
                                            if let t = tapped, t.until < .now { tapped = nil }
                                        }
                                        // Where a jump lands: high enough to clear the title bar and the tabs.
                                        .background(alignment:.top) { Color.clear.frame(height:bar+tabs).alignmentGuide(.top) { $0[.bottom] }.id(p.id) }
                                    list(p.dishes)
                                }
                            }
                        } else { list(found) }
                    }
                    .padding(.horizontal,16).padding(.top,20).padding(.bottom,24).frame(maxWidth:650,alignment:.leading).frame(maxWidth:.infinity)
                    .background(Color.surface,in:UnevenRoundedRectangle(topLeadingRadius:24,topTrailingRadius:24)).padding(.top,-24)
                }
            }.scrollDismissesKeyboard(.immediately)
        }
        .ignoresSafeArea(edges:.top)
        // Keeps the clock and the buttons readable over a dark or busy photo.
        .overlay(alignment:.top) {
            LinearGradient(colors:[Color.surface.opacity(0.75),.clear],startPoint:.top,endPoint:.bottom).frame(height:100).opacity(1-folded).ignoresSafeArea(edges:.top).allowsHitTesting(false)
        }
        .background { Color.surface.ignoresSafeArea().onGeometryChange(for:Double.self) { $0.safeAreaInsets.top } action: { bar = $0 } }
        .clearTop(folded < 0.5)
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(folded > 0.5 ? .visible : .hidden,for:.navigationBar)
        .toolbar {
            ToolbarItem(placement:.principal) { Text(shop.name).font(.strong).lineLimit(1).opacity(folded).accessibilityHidden(true) }
            ToolbarItem(placement:.topBarTrailing) { Heart(m:m,id:shop.id) }
        }
        .sheet(isPresented:$about) { About(s:shop) }
    }
    private var hours: String {
        guard let week = shop.hours else { return "Address and contact" }
        return "Today: "+span(week[(Calendar.current.component(.weekday,from:.now)+5)%7])
    }
    private var other: some View { Quiet(label:"Find another restaurant") { m.explore = [] } }
    private func list(_ dishes: [Dish]) -> some View {
        VStack(spacing:0) {
            ForEach(dishes) { i in
                if i.id != dishes.first?.id { Divider() }
                DishRow(m:m,s:shop,i:i)
            }
        }
    }
    /// The parts of the menu. It stops under the title bar while the dishes scroll on below it.
    private func strip(_ parts: [Part],_ scroll: ScrollViewProxy) -> some View {
        let now = tapped?.id ?? parts.last { passed.contains($0.id) }?.id ?? parts[0].id
        return ScrollViewReader { row in
            ScrollView(.horizontal,showsIndicators:false) {
                HStack(spacing:8) {
                    ForEach(parts) { p in
                        Chip(label:p.id,on:p.id == now) {
                            tapped = (p.id,.now+0.6)
                            withAnimation(Motion.move) { scroll.scrollTo(p.id,anchor:.top) }
                        }.id(p.id)
                    }
                }.padding(.horizontal,16)
            }
            .onChange(of:now) { withAnimation(Motion.move) { row.scrollTo(now,anchor:.center) } }
        }
        .padding(.vertical,4).background(Color.surface).onGeometryChange(for:Double.self) { $0.size.height } action: { tabs = $0 }
        .padding(.horizontal,-16)
        .visualEffect { [bar] strip, g in strip.offset(y:max(0,bar-g.frame(in:.scrollView).minY)) }
        .zIndex(1).sensoryFeedback(.selection,trigger:tapped?.id) { $1 != nil }
    }
}
/// When a shop is open, where it is, its halal certificate and how to reach it.
private struct About: View {
    let s: Shop
    @State private var problem: String?
    @Environment(\.openURL) private var open
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Page {
                if let lat = s.lat, let lng = s.lng { LiveMap(from:[lat,lng],to:nil,still:true).frame(height:160).clipShape(round) }
                VStack(alignment:.leading,spacing:2) {
                    Text(s.area).font(.strong)
                    Text(s.category).foregroundStyle(Color.muted)
                }.accessibilityElement(children:.combine)
                if let phone = s.phone, !phone.isEmpty {
                    Item(icon:"phone",title:"Call the restaurant",detail:phone) {
                        guard let url = URL(string:"tel:"+phone) else { return }
                        open(url) { if !$0 { problem = "This device can’t make calls." } }
                    }
                    Problem(error:problem)
                }
                Subhead("Opening hours").padding(.top,8)
                if let hours = s.hours { Daily(hours:hours) } else { Text("Open every day, unless the restaurant pauses its orders.").foregroundStyle(Color.muted) }
                if let c = s.halal {
                    Subhead("Halal certificate").padding(.top,8)
                    Ends("Number",c.number); Ends("Valid until",c.day)
                    Text("Foodify checked this certificate.").font(.small).foregroundStyle(Color.muted)
                }
            }
            .navigationTitle(s.name).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement:.cancellationAction) { Button("Close") { dismiss() } } }
        }.app().presentationDetents([.medium,.large]).presentationDragIndicator(.visible)
    }
}
private extension View {
    /// Newer systems blur whatever scrolls under the title bar, which cuts a hard line across the photo.
    @ViewBuilder func clearTop(_ on: Bool) -> some View {
        if #available(iOS 26,*) { scrollEdgeEffectHidden(on,for:.top) } else { self }
    }
}
struct Heart: View {
    @ObservedObject var m: Store
    let id: String
    /// Over a photo in a list. In a title bar the system draws the button.
    var floats = false
    var body: some View {
        let saved = m.local.saved.contains(id)
        let icon = saved ? "heart.fill" : "heart", label = saved ? "Unsave restaurant" : "Save restaurant"
        let tap = { if saved { m.local.saved.remove(id) } else { m.local.saved.insert(id) } }
        Group {
            if floats { Tool(icon:icon,label:label,floats:true,tint:saved ? .danger : .ink,tap:tap) }
            else { Button(action:tap) { Image(systemName:icon).contentTransition(.symbolEffect(.replace)) }.tint(saved ? Color.danger : .ink).accessibilityLabel(label) }
        }.sensoryFeedback(.selection,trigger:saved)
    }
}
extension Shop {
    var wait: String { "\(mins)–\(mins+10) min" }
    var delivery: String {
        km == nil ? "Delivery from "+rm(fee) : tooFar ? "Too far to deliver" : rm(fee)+" delivery"
    }
}
struct Details: View {
    let s: Shop
    var large = false
    var body: some View {
        VStack(alignment:.leading,spacing:2) {
            HStack(alignment:.firstTextBaseline,spacing:4) {
                Text(s.name).font(large ? .heading : .head).accessibilityAddTraits(large ? .isHeader : [])
                Spacer(minLength:8)
                Image(systemName:"star.fill").font(.footnote).accessibilityHidden(true)
                Text(s.rating).font(.strong).accessibilityLabel("Rated "+s.rating)
            }
            // The fee is on every card, so it is never a surprise at checkout.
            if let away = s.away { Text(away) } else {
                let fee = Text(s.delivery).fontWeight(.semibold)
                Text("\(fee)  ·  \(s.wait)")
            }
            Text(s.category+"  ·  "+s.area).foregroundStyle(Color.muted)
            if s.halal != nil { Badge(icon:"checkmark.seal.fill",text:"Halal certified") }
        }.multilineTextAlignment(.leading)
    }
}
/// A dish on the menu, or one line of the bag.
struct DishRow: View {
    @ObservedObject var m: Store
    let s: Shop, i: Dish
    var line: Line? = nil
    var body: some View {
        let out = i.sold == true || s.away != nil
        // On the menu one dish can be several lines, which only the bag can tell apart.
        let mine = line.map { [$0] } ?? (m.bag.shop == s.id ? m.lines.filter { $0.dish.id == i.id } : [])
        let pick = line?.pick ?? Pick(dish:i.id)
        let choose = { m.choosing = Choosing(shop:s.id,dish:i.id,line:line?.id) }
        HStack(alignment:.top,spacing:16) {
            Button(action:choose) {
                VStack(alignment:.leading,spacing:4) {
                    Text(i.name).font(.strong)
                    Text(line.map { rm($0.unit) } ?? (i.sizes?.isEmpty == false ? "From "+rm(i.from) : rm(i.price)))
                    if let line {
                        ForEach(line.pick.chosen,id:\.self) { Text($0).font(.small).foregroundStyle(Color.muted) }
                        if !line.pick.note.isEmpty { Text("“\(line.pick.note)”").font(.small).foregroundStyle(Color.muted) }
                        if !out { Text("Change").font(.label).underline() }
                    } else {
                        Text(i.detail).font(.subheadline).foregroundStyle(Color.muted).lineLimit(3)
                        if i.veg == true { Veg() }
                    }
                    if out { Mark(text:i.sold == true ? "Sold out" : "Unavailable",good:false) }
                }.multilineTextAlignment(.leading).frame(maxWidth:.infinity,minHeight:112,alignment:.topLeading).contentShape(Rectangle())
            }.buttonStyle(Press())
            Photo(id:i.art).frame(width:112,height:112).clipShape(round).opacity(out ? 0.45 : 1).onTapGesture(perform:choose)
                .overlay(alignment:.bottomTrailing) {
                    Stepper(name:i.name,n:mine.reduce(0) { $0+$1.n },
                            less:mine.count == 1 && mine[0].id == pick.key ? { withAnimation(Motion.move) { m.change(s,pick,-1) } } : nil,
                            more:out ? nil : line == nil && i.custom ? choose : { withAnimation(Motion.move) { m.change(s,pick,1) } }).padding(4)
                }
        }.padding(.vertical,16)
    }
}
