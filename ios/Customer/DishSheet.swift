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
    @Environment(\.accessibilityReduceMotion) private var calm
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
        let unit = i.unit(pick), out = i.sold == true || s.closed == true
        ScrollView {
            VStack(alignment:.leading,spacing:8) {
                Photo(id:i.art).frame(height:200).clipShape(RoundedRectangle(cornerRadius:20)).padding(.top,20)
                Text(i.name).font(.title.bold()).accessibilityAddTraits(.isHeader)
                if !i.detail.isEmpty { Text(i.detail).foregroundStyle(Color.muted) }
                if i.veg == true { Text("Vegetarian").font(.subheadline.bold()).foregroundStyle(Color.pandan) }
                if let sizes = i.sizes, !sizes.isEmpty {
                    group("Size","Required")
                    ForEach(sizes,id:\.name) { o in
                        option(o.name,rm(i.price+o.price),size == o.name,"largecircle.fill.circle","circle") { size = o.name }
                    }
                }
                if !offered.isEmpty {
                    group("Extras","Optional")
                    ForEach(offered,id:\.name) { o in
                        option(o.name,o.price == 0 ? "Free" : "+"+rm(o.price),extras.contains(o.name),"checkmark.square.fill","square") {
                            extras.formSymmetricDifference([o.name])
                        }
                    }
                }
                group("Note for the kitchen","Optional")
                TextField("For example, no onions",text:$note).modifier(Entry())
                    .onChange(of:note) { _,text in if text.count > 140 { note = String(text.prefix(140)) } }
            }.padding(.horizontal,18).padding(.bottom,18)
        }
        .safeAreaInset(edge:.bottom,spacing:0) {
            HStack(spacing:12) {
                Stepper(name:i.name,n:n,less:{ if n > 1 { n -= 1 } },more:{ if n < 20 { n += 1 } })
                Button {
                    if let old { m.edit(s,old.id,pick,n) } else { m.change(s,pick,n) }
                    dismiss()
                } label: {
                    Text(out ? "Unavailable" : unit.map { (old == nil ? "Add" : "Update")+" · "+rm($0*n) } ?? "Choose a size")
                        .monospacedDigit().contentTransition(.numericText()).action()
                }.buttonStyle(Press()).disabled(unit == nil || out).opacity(unit == nil || out ? 0.45 : 1)
            }.padding(.horizontal,18).padding(.vertical,12).background(Color.surface)
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.snap,value:n)
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .presentationDetents([.large]).presentationDragIndicator(.visible)
    }
    private func group(_ name: String,_ need: String) -> some View {
        HStack {
            Text(name).font(.title3.bold())
            Spacer()
            Text(need).font(.footnote).foregroundStyle(Color.muted)
        }.padding(.top,10).accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
    }
    private func option(_ name: String,_ price: String,_ on: Bool,_ marked: String,_ empty: String,_ tap: @escaping () -> Void) -> some View {
        Button(action:tap) {
            HStack(spacing:12) {
                Image(systemName:on ? marked : empty).font(.title3)
                Text(name).multilineTextAlignment(.leading)
                Spacer()
                Text(price)
            }.frame(minHeight:48).contentShape(Rectangle())
        }.accessibilityAddTraits(on ? .isSelected : [])
    }
}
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
                    Text("\(n)").font(.system(size:16,weight:.bold)).monospacedDigit().contentTransition(.numericText())
                        .frame(minWidth:22).padding(.leading,less == nil ? 14 : 0)
                }
                if let more { step("plus",more).disabled(n >= 20).accessibilityLabel("Add one \(name)") }
            }.background(Color.surface,in:Capsule()).shadow(color:.black.opacity(0.2),radius:3,y:1)
        }
    }
    private func step(_ icon: String,_ tap: @escaping () -> Void) -> some View {
        Button(action:tap) { Image(systemName:icon).font(.system(size:17,weight:.semibold)).frame(width:44,height:44).contentShape(Circle()) }
    }
}
