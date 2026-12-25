import SwiftUI

/// What Foodify and a shop or rider owe each other, week by week, and how each sum is made.
struct Statement: View {
    let api: API
    let rider: Bool
    @State private var weeks: [Week]?
    @State private var error: Error?
    @State private var tries = 0
    var body: some View {
        Page {
            if let weeks, let now = weeks.first {
                if error != nil { Problem(error:error?.words) }
                // The oldest weeks are left out until their first order.
                let past = Array(weeks[...(weeks.lastIndex { $0.orders > 0 } ?? 0)].dropFirst())
                if now.orders == 0 && past.isEmpty {
                    Notice(art:rider ? "trips-empty" : "sales-empty",title:"No statements yet",detail:"Your first one starts with your first finished \(rider ? "trip" : "order").")
                } else {
                    VStack(alignment:.leading,spacing:2) {
                        Text("This week so far").foregroundStyle(Color.muted)
                        Text(rm(abs(now.due))).font(.display).contentTransition(.numericText())
                        Text(owed(now)).font(.strong)
                    }.accessibilityElement(children:.combine)
                    Mark(text:"Still counting until Sunday night",good:nil)
                    if now.orders > 0 { sum(now) }
                    if !past.isEmpty {
                        VStack(alignment:.leading,spacing:0) {
                            Subhead("Earlier weeks").padding(.bottom,4)
                            ForEach(past) { w in
                                if w.id != past.first?.id { Divider() }
                                if w.orders == 0 { head(w).padding(.vertical,14) }
                                else { DisclosureGroup { sum(w).padding(.top,4).padding(.bottom,16) } label: { head(w).padding(.vertical,14).contentShape(Rectangle()) } }
                            }
                        }.padding(.top,16)
                    }
                }
            } else if let error { Failed(error:error) { self.error = nil; tries += 1 } } else { Loading() }
        }
        .animation(Motion.move,value:weeks?.first?.due)
        .navigationTitle("Weekly statements")
        .refreshable { await load() }
        .task(id:tries) { await load() }
    }
    private func load() async {
        do { weeks = try await api.request("weeks"); error = nil } catch { if !Task.isCancelled { self.error = error } }
    }
    /// Which way the money goes, in words, so it never depends on a minus sign.
    private func owed(_ w: Week) -> String {
        w.due == 0 ? "Nothing to pay" : w.due > 0 ? w.settled ? "Foodify paid you" : "Foodify owes you" : w.settled ? "You paid Foodify" : "You owe Foodify"
    }
    private func count(_ n: Int) -> String { "\(n) \(rider ? "trip" : "order")\(n == 1 ? "" : "s")" }
    private func dates(_ w: Week) -> String {
        guard let from = try? Date(w.week,strategy:Certificate.plain), let to = Calendar.current.date(byAdding:.day,value:6,to:from) else { return w.week }
        return (from..<to).formatted(Date.IntervalFormatStyle(locale:Locale(identifier:"en_MY")).day().month(.abbreviated))
    }
    private func head(_ w: Week) -> some View {
        Ends {
            VStack(alignment:.leading,spacing:2) {
                Text(dates(w)).font(.strong)
                if w.orders == 0 { Text("No \(rider ? "trips" : "orders")").font(.label).foregroundStyle(Color.muted) }
                else if w.due != 0 { Mark(text:w.settled ? "Paid" : "Not paid yet",good:w.settled ? true : nil) }
            }
        } end: {
            if w.orders > 0 {
                VStack(alignment:.trailing,spacing:2) {
                    Text(rm(abs(w.due))).font(.strong).monospacedDigit()
                    Text(owed(w)).font(.small).foregroundStyle(Color.muted)
                }
            }
        }
    }
    private func line(_ name: String,_ sen: Int) -> some View { Ends { Text(name) } end: { Text(rm(sen)).monospacedDigit() } }
    private func sum(_ w: Week) -> some View {
        VStack(alignment:.leading,spacing:8) {
            if rider {
                line("Pay for \(count(w.orders))",w.pay)
                line("Cash you collected",-w.cash)
            } else {
                line("Food sold, \(count(w.orders))",w.food)
                line("Foodify’s commission",-w.commission)
                if w.fee != 0 { line("Delivery fees you earned",w.fee) }
                if w.cash != 0 { line("Cash you already have",-w.cash) }
            }
            Divider()
            line(owed(w),abs(w.due)).font(.strong)
            if w.due < 0 {
                Text(rider ? "You collected more cash than you earned. The difference is Foodify’s." : "You took more cash than this week’s payout. The difference is Foodify’s.")
                    .font(.small).foregroundStyle(Color.muted)
            }
        }
    }
}
