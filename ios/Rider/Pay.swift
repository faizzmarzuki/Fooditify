import SwiftUI

/// What this rider earned: today, this week, then each trip.
struct Pay: View {
    @ObservedObject var m: Store
    let weeks: () -> Void
    var body: some View {
        Page {
            Text("What you earned from deliveries.").foregroundStyle(Color.muted)
            Takings(week:m.week?.map { DayTotal(orders:$0.orders,total:$0.pay ?? 0) },offline:m.offline,unit:"trip",art:"trips-empty",hint:"A trip counts once you deliver it.")
            if let week = m.week {
                if week.contains(where:{ $0.total > 0 }), let today = week.last {
                    VStack(alignment:.leading,spacing:12) {
                        Text("Cash you collected").font(.strong)
                        Ends("Today",rm(today.total))
                        Ends("This week",rm(week.map(\.total).reduce(0,+)))
                        Text("This is separate from your pay.").font(.small).foregroundStyle(Color.muted)
                    }.panel()
                }
                Item(icon:"doc.text",title:"Weekly statements",detail:"Your pay, less the cash you kept",tap:weeks)
                if !m.past.isEmpty {
                    VStack(alignment:.leading,spacing:0) {
                        Subhead("Your trips")
                        ForEach(m.past) { t in
                            if t.id != m.past.first?.id { Divider() }
                            row(t)
                        }
                        Older(more:m.older,tap:m.more)
                    }
                }
            } else if m.offline { Quiet(label:"Try again") { Task { await m.count() } } }
        }
        .navigationTitle("Trips and pay")
        .task { while !Task.isCancelled { await m.count(); try? await Task.sleep(for:.seconds(m.offline ? 5 : 60)) } }
    }
    private func row(_ t: Trip) -> some View {
        let done = t.status == "Completed"
        return Ends {
            VStack(alignment:.leading,spacing:2) {
                Text(m.shop(t.shop)?.name ?? t.shop).font(.strong)
                Text([t.placed,t.km.map { "\($0.formatted()) km" }].compactMap { $0 }.joined(separator:"  ·  ")).foregroundStyle(Color.muted)
                if done { Text(t.collect > 0 ? "Collected \(rm(t.collect)) in cash" : "Paid online").foregroundStyle(Color.muted) }
            }
        } end: { Text(done ? rm(t.pay ?? 0) : "Cancelled").font(done ? .strong : .body).foregroundStyle(done ? Color.ink : .muted) }.padding(.vertical,14)
    }
}
