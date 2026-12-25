import SwiftUI

/// One order, live. A delivery is a map for as long as there is something to follow.
struct Tracking: View {
    @ObservedObject var m: Store
    let o: Order
    let reorder: () -> Void
    @State private var ask = false
    var body: some View {
        let live = o.active && !o.pickup && o.from != nil
        Swap(key:live ? "map" : "page",alignment:.top) {
            if live {
                MapSheet(about:o.status) { inset in
                    LiveMap(from:o.from,to:o.to,rider:o.lat.flatMap { lat in o.lng.map { [lat,$0] } },walks:o.riderKind == "walker",path:o.path,road:o.road,step:o.step,going:o.status == "On the way",inset:inset)
                } top: {} controls: { EmptyView() } sheet: { sheet }
            } else {
                Page {
                    Art(name:["Completed":"order-delivered","Cancelled":"order-cancelled","Preparing":"shop-kitchen"][o.status] ?? "shop-open").frame(maxWidth:.infinity).frame(height:200)
                    sheet
                }.refreshable { await m.refresh() }
            }
        }
        .background(Color.surface.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(live ? .hidden : .automatic,for:.navigationBar)
        .sensoryFeedback(trigger:o.status) { _,new in new == "Completed" ? .success : .impact }
        .alert("Cancel this order?",isPresented:$ask) {
            Button("Cancel order",role:.destructive) { Task { await m.send(["id":o.id,"status":"Cancelled"]) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("The shop hasn’t accepted it yet, so there is nothing to pay.") }
    }
    @ViewBuilder private var sheet: some View {
        let shop = m.shops.first { $0.id == o.shop }
        let name = shop?.name ?? o.shop
        let (title,detail) = headline(name,shop?.area ?? "")
        Swap(key:o.status) {
            VStack(alignment:.leading,spacing:4) {
                // The time is what people look for, so it is the largest thing on the page.
                if let arrive = o.arrive {
                    Text(title).font(.strong)
                    Text("About "+clock(arrive)).font(.display).contentTransition(.numericText()).animation(Motion.quick,value:arrive)
                } else { Text(title).font(.heading) }
                Text(detail).foregroundStyle(Color.muted)
            }.frame(maxWidth:.infinity,alignment:.leading).accessibilityElement(children:.combine)
        }
        if o.active {
            let now = o.stages.firstIndex(of:o.status) ?? 0
            VStack(alignment:.leading,spacing:8) {
                Steps(count:o.stages.count,now:now)
                Text("Step \(now+1) of \(o.stages.count)").font(.small).foregroundStyle(Color.muted)
            }
        }
        Together(api:m.api,id:o.id,me:"buyer",status:o.status,people:(o.riderName.map { [Person(who:"rider",name:$0,phone:o.riderPhone ?? "",walks:o.riderKind == "walker")] } ?? [])
            + [Person(who:"staff",name:name,phone:o.shopPhone ?? "")],rated:o.rated ?? [:],messages:o.messages ?? 0)
        Divider()
        HStack(alignment:.top,spacing:12) {
            Photo(id:shop?.art ?? o.shop).frame(width:56,height:56).clipShape(soft)
            VStack(alignment:.leading,spacing:2) {
                Text("Order #\(o.id.prefix(8))").font(.strong)
                Text(o.summary).foregroundStyle(Color.muted)
                Text(o.placed).font(.small).foregroundStyle(Color.muted)
            }
        }.accessibilityElement(children:.combine)
        Ends { Text(o.pickup ? "Cash at pickup" : "Cash at the door") } end: { Text(rm(o.total)).font(.strong) }
        if o.status == "Received" { Item(icon:"xmark",title:"Cancel order",danger:true) { if !m.busy { ask = true } } }
        if !o.active { Quiet(label:"Order again",enabled:!m.busy,tap:reorder) }
    }
    private func headline(_ shop: String,_ area: String) -> (String,String) {
        switch o.status {
        case "Received": ("Order sent","Waiting for \(shop) to accept it.")
        case "Preparing": ("Cooking now","\(shop) is making your food."+(o.due.flatMap { $0 > Date.now.timeIntervalSince1970 ? " Ready around \(clock($0))." : nil } ?? ""))
        case "Ready": o.pickup ? ("Ready to collect","Show order #\(o.id.prefix(8)) at \(shop), \(area).")
            : ("Packed and ready",o.riderName.map { "\($0) is collecting your food." } ?? "Waiting for a rider.")
        case "On the way": ("On the way","\(o.riderName ?? shop) is bringing your food.")
        case "Completed": ("Enjoy your food",o.pickup ? "Your order was collected." : "Your order was delivered.")
        default: ("Order cancelled",(o.reason.map { "\(shop) declined it: \($0). " } ?? "")+"There is nothing to pay.")
        }
    }
}
