import SwiftUI

/// One order, live. A delivery is a map for as long as there is something to follow.
struct Tracking: View {
    @ObservedObject var m: Store
    let o: Order
    let reorder: () -> Void
    @State private var ask = false
    private var unpaid: Bool { o.status == "Unpaid" }
    private var live: Bool { o.active && !unpaid && !o.pickup && o.from != nil }
    var body: some View {
        page
        .background(Color.surface.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(live ? .hidden : .automatic,for:.navigationBar)
        .sensoryFeedback(trigger:o.status) { old,new in good(old,new) ? .success : .impact }
        .sensoryFeedback(.warning,trigger:o.problem) { $1 != nil }
        // Right after the first order, when it is clear what they are for.
        .task(id:o.status) { if o.active && !unpaid { await m.invite() } }
        .alert("Cancel this order?",isPresented:$ask) {
            Button("Cancel order",role:.destructive) { Task { await m.send(["id":o.id,"status":"Cancelled"]) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("The shop hasn’t accepted it yet"+(o.paid == true ? ". \(rm(o.total)) goes back the way you paid." : ", so there is nothing to pay.")) }
    }
    /// Paid or delivered.
    private func good(_ old: String,_ new: String) -> Bool { new == "Completed" || old == "Unpaid" && new == "Received" }
    private var page: some View {
        Swap(key:unpaid ? "pay" : live ? "map" : "page",alignment:.top) {
            if unpaid { Unpaid(m:m,o:o) }
            else if live {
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
    }
    @ViewBuilder private var sheet: some View {
        let shop = m.shops.first { $0.id == o.shop }
        let name = shop?.name ?? o.shop
        // Shown before anything else, because someone is waiting at the door.
        if let trouble {
            Mark(text:trouble,good:false).panel().transition(.opacity)
                .onChange(of:trouble,initial:true) { AccessibilityNotification.Announcement(trouble).post() }
        }
        standing(name,shop?.area ?? "")
        if o.active {
            let now = o.stages.firstIndex(of:o.status) ?? 0
            VStack(alignment:.leading,spacing:8) {
                Steps(count:o.stages.count,now:now)
                Text("Step \(now+1) of \(o.stages.count)").font(.small).foregroundStyle(Color.muted)
            }
        }
        Together(api:m.api,id:o.id,me:"buyer",status:o.status,people:people(name),rated:o.rated ?? [:],messages:o.messages ?? 0)
        Divider()
        Summary(o:o,art:shop?.art ?? o.shop)
        if o.status != "Cancelled" || o.paid == true { money }
        if o.proof == true { Proof(api:m.api,id:o.id) }
        if o.status == "Received" { Item(icon:"xmark",title:"Cancel order",danger:true) { if !m.busy { ask = true } } }
        if !o.active { Quiet(label:"Order again",enabled:!m.busy,tap:reorder) }
    }
    private func standing(_ shop: String,_ area: String) -> some View {
        let (title,detail) = headline(shop,area)
        let key: String = o.near == true ? "near" : o.status
        return Swap(key:key) {
            VStack(alignment:.leading,spacing:4) {
                // The time is what people look for, so it is the largest thing on the page.
                if let arrive = o.arrive, o.near != true {
                    Text(title).font(.strong)
                    Text("About "+clock(arrive)).font(.display).contentTransition(.numericText()).animation(Motion.quick,value:arrive)
                } else { Text(title).font(.heading) }
                Text(detail).foregroundStyle(Color.muted)
                if o.status == "Received", let until = o.until {
                    answer(until)
                        .font(.subheadline).foregroundStyle(Color.muted).padding(.top,4)
                }
            }.frame(maxWidth:.infinity,alignment:.leading).accessibilityElement(children:.combine)
        }
    }
    private func answer(_ until: Double) -> Text {
        let left = Text(timerInterval:Left.range(until),countsDown:true).monospacedDigit()
        return Text("The shop has \(left) left to answer. Without an answer the order cancels itself.")
    }
    private func people(_ shop: String) -> [Person] {
        let staff = Person(who:"staff",name:shop,phone:o.shopPhone ?? "")
        guard let rider = o.riderName else { return [staff] }
        return [Person(who:"rider",name:rider,phone:o.riderPhone ?? "",walks:o.riderKind == "walker"),staff]
    }
    private var money: some View {
        let done = o.status == "Completed"
        let how = done || o.online ? o.paidBy : o.pickup ? "Cash at pickup" : "Cash at the door"
        return VStack(spacing:8) {
            if done, let food = o.food, let fee = o.fee {
                Ends("Food",rm(food))
                if !o.pickup { Ends("Delivery",rm(fee)) }
                if let off = o.discount, off > 0 { Ends("Discount",rm(-off)) }
            }
            Ends { Text(how).font(done ? .strong : .body) } end: { Text(rm(o.total)).font(.strong) }
            if let back = o.refund {
                VStack(alignment:.leading,spacing:4) {
                    Ends("Refund",rm(back.sen))
                    Mark(text:back.done ? "Sent. "+o.showing : "On its way to you",good:back.done ? true : nil)
                }.frame(maxWidth:.infinity,alignment:.leading)
            }
        }.monospacedDigit()
    }
    /// Something the customer has to know or do now.
    private var trouble: String? {
        switch o.problem {
        case nil: nil
        case "unreachable": "Your rider can’t reach you. Pick up the phone."
        default: "Your rider has a problem on the way. Foodify is sorting it out."
        }
    }
    private func headline(_ shop: String,_ area: String) -> (String,String) {
        switch o.status {
        case "Received": (o.paid == true ? "Paid, and sent to the shop" : "Order sent","Waiting for \(shop) to accept it.")
        case "Preparing": ("Cooking now","\(shop) is making your food."+(o.due.flatMap { $0 > Date.now.timeIntervalSince1970 ? " Ready around \(clock($0))." : nil } ?? ""))
        case "Ready": o.pickup ? ("Ready to collect","Show order #\(o.id.prefix(8)) at \(shop), \(area).")
            : ("Packed and ready",o.riderName.map { "\($0) is collecting your food." } ?? "Waiting for a rider.")
        case "On the way":
            (o.near == true ? "Your rider is almost there" : "On the way",
             o.leave == true ? "\(o.riderName ?? shop) will leave your food at your door\(o.riderName == nil ? "" : " and send you a photo")." : o.near == true ? "Meet \(o.riderName ?? shop) at your door." : "\(o.riderName ?? shop) is bringing your food.")
        case "Completed": ("Enjoy your food",o.pickup ? "Your order was collected." : "Your order was delivered.")
        default: ("Order cancelled",o.why(shop)+(o.paid == true ? "What you paid goes back to you." : "There is nothing to pay."))
        }
    }
}
extension Order {
    /// Why it was cancelled, ready to put before another sentence. The server cancels some by itself.
    func why(_ shop: String) -> String {
        guard let reason else { return "" }
        return (reason.hasSuffix("in time") ? reason : "\(shop) declined it: \(reason)")+". "
    }
}
extension Order {
    /// How long after we send a refund it can be seen. Online banking is the slow one.
    var showing: String { method == "fpx" ? "Your bank can take 14 days or longer to show it." : "Your bank or wallet can take a few working days to show it." }
}
