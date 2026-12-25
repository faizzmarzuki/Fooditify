import SwiftUI

/// Size, extras, a note and how many, all on one sheet with the price in sight.
struct DishSheet: View {
    @ObservedObject var m: Store
    let s: Shop, i: Dish, old: Line?
    @State private var size: String
    @State private var extras: Set<String>
    @State private var note: String
    @State private var n: Int
    @Environment(\.dismiss) private var dismiss
    init(m: Store,s: Shop,i: Dish,old: Line?) {
        self.m = m; self.s = s; self.i = i; self.old = old
        _size = State(initialValue:old?.pick.size ?? "")
        _extras = State(initialValue:Set(old?.pick.extras ?? []))
        _note = State(initialValue:old?.pick.note ?? "")
        _n = State(initialValue:old?.n ?? 1)
    }
    var body: some View {
        let offered = i.extras ?? []
        let pick = Pick(dish:i.id,size:size,extras:offered.map(\.name).filter(extras.contains),note:note.trimmingCharacters(in:.whitespacesAndNewlines))
        let unit = i.unit(pick), out = i.sold == true || s.away != nil
        Page {
            Photo(id:i.art).frame(height:220).clipShape(round).padding(.top,20)
            VStack(alignment:.leading,spacing:6) {
                Heading(i.name)
                if !i.detail.isEmpty { Text(i.detail).foregroundStyle(Color.muted) }
                if i.veg == true { Veg() }
                if i.sold == true { Mark(text:"Sold out for now",good:false) } else if let away = s.away { Mark(text:away,good:false) }
            }
            if let sizes = i.sizes, !sizes.isEmpty {
                group("Size","Required") { ForEach(sizes,id:\.name) { o in Option(name:o.name,price:rm(i.price+o.price),on:size == o.name,one:true) { size = o.name } } }
            }
            if !offered.isEmpty {
                group("Extras","Optional") {
                    ForEach(offered,id:\.name) { o in Option(name:o.name,price:o.price == 0 ? "Free" : "+"+rm(o.price),on:extras.contains(o.name),one:false) { extras.formSymmetricDifference([o.name]) } }
                }
            }
            group("Note for the kitchen","Optional") { Entry(label:"For example, no onions",text:$note,lines:3,most:140).padding(.top,8) }
        } controls: {
            HStack(spacing:12) {
                if out { Big(label:"Back to the menu") { dismiss() } } else {
                    Stepper(name:i.name,n:n,less:{ if n > 1 { n -= 1 } },more:{ if n < 20 { n += 1 } })
                    Big(label:unit == nil ? "Choose a size" : old == nil ? "Add" : "Update",enabled:unit != nil,amount:unit.map { rm($0*n) }) {
                        if let old { m.edit(s,old.id,pick,n) } else { m.change(s,pick,n) }
                        dismiss()
                    }
                }
            }
        }
        .animation(Motion.quick,value:n).app().presentationDragIndicator(.visible)
    }
    private func group<V: View>(_ name: String,_ need: String,@ViewBuilder _ rows: () -> V) -> some View {
        VStack(alignment:.leading,spacing:0) {
            HStack {
                Text(name).font(.head)
                Spacer()
                Text(need).font(.small).foregroundStyle(Color.muted)
            }.padding(.top,8).accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
            rows()
        }
    }
}
struct Badge: View {
    let icon, text: String
    var body: some View {
        HStack(spacing:4) { Image(systemName:icon).accessibilityHidden(true); Text(text) }.font(.label).foregroundStyle(Color.good)
    }
}
struct Veg: View { var body: some View { Badge(icon:"leaf.fill",text:"Vegetarian") } }
/// A round + on the photo, which opens into − 1 + once the dish is in the bag.
struct Stepper: View {
    let name: String, n: Int
    let less: (() -> Void)?, more: (() -> Void)?
    var body: some View {
        if n > 0 || more != nil {
            HStack(spacing:0) {
                if n > 0 {
                    if let less { step("minus",less).accessibilityLabel("Remove one \(name)") }
                    // Fixed size: large text would not fit on the photo.
                    Text("\(n)").font(.system(size:16,weight:.semibold)).monospacedDigit().contentTransition(.numericText())
                        .frame(minWidth:22).padding(.leading,less == nil ? 14 : 0)
                }
                if let more { step("plus",more).disabled(n >= 20).accessibilityLabel("Add one \(name)") }
            }.background(Color.surface,in:Capsule()).shadow(color:.black.opacity(0.18),radius:3,y:1).animation(Motion.quick,value:n)
        }
    }
    private func step(_ icon: String,_ tap: @escaping () -> Void) -> some View {
        Button(action:tap) { Image(systemName:icon).font(.system(size:16,weight:.semibold)).frame(width:44,height:44).contentShape(Circle()) }.buttonStyle(.plain)
    }
}
