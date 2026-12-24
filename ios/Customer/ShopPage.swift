import SwiftUI

/// A shop's page. The tapped photo grows into it, and gives way to a title bar on scroll.
struct ShopPage: View {
    @ObservedObject var m: Store
    let shop: Shop
    @Binding var veg: Bool
    private let tall = 300.0
    /// 0 with the photo open, 1 once the title bar has replaced it.
    @State private var folded = 0.0
    var body: some View {
        let some = shop.items.filter { $0.veg == true }
        let dishes = veg && !some.isEmpty ? some : shop.items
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
                    if let c = shop.halal { Text("Certificate \(c.number), valid until \(c.day)").font(.small).foregroundStyle(Color.muted) }
                    if shop.closed == true { Notice(art:"shop-closed",title:"Paused for now",detail:"This restaurant isn’t taking orders. Check back soon.") }
                    else if let shut = shop.shut { Notice(art:"shop-closed",title:"Closed now",detail:shut+". You can still look at the menu.") }
                    if !some.isEmpty && some.count < shop.items.count { Chip(label:"Vegetarian only",on:veg) { withAnimation(Motion.move) { veg.toggle() } } }
                    Heading("Menu").padding(.top,12)
                    if shop.items.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"This restaurant is still setting up its menu.") }
                    VStack(spacing:0) {
                        ForEach(dishes) { i in
                            if i.id != dishes.first?.id { Divider() }
                            DishRow(m:m,s:shop,i:i)
                        }
                    }
                    if let hours = shop.hours { Subhead("Opening hours").padding(.top,12); Daily(hours:hours) }
                }
                .padding(.horizontal,16).padding(.top,20).padding(.bottom,24).frame(maxWidth:650,alignment:.leading).frame(maxWidth:.infinity)
                .background(Color.surface,in:UnevenRoundedRectangle(topLeadingRadius:24,topTrailingRadius:24)).padding(.top,-24)
            }
        }
        .ignoresSafeArea(edges:.top)
        // Keeps the clock and the buttons readable over a dark or busy photo.
        .overlay(alignment:.top) {
            LinearGradient(colors:[Color.surface.opacity(0.75),.clear],startPoint:.top,endPoint:.bottom).frame(height:100).opacity(1-folded).ignoresSafeArea(edges:.top).allowsHitTesting(false)
        }
        .background(Color.surface.ignoresSafeArea()).clearTop(folded < 0.5)
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(folded > 0.5 ? .visible : .hidden,for:.navigationBar)
        .toolbar {
            ToolbarItem(placement:.principal) { Text(shop.name).font(.strong).lineLimit(1).opacity(folded).accessibilityHidden(true) }
            ToolbarItem(placement:.topBarTrailing) { Heart(m:m,id:shop.id) }
        }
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
func delivery(_ fee: Int) -> String { fee == 0 ? "Free delivery" : rm(fee)+" delivery" }
extension Shop { var wait: String { "\(mins)–\(mins+10) min" } }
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
                let fee = Text(delivery(s.fee)).fontWeight(.semibold).foregroundStyle(s.fee == 0 ? Color.good : .ink)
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
                    if out { Mark(text:"Unavailable",good:false) }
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
