import SwiftUI

/// Scrolls its content above controls that stay within reach of a thumb.
struct Page<V: View, C: View>: View {
    @ViewBuilder let content: V
    @ViewBuilder let controls: C
    var body: some View {
        ScrollView {
            VStack(alignment:.leading,spacing:16) { content }.padding(18).frame(maxWidth:.infinity,alignment:.leading)
        }
        .safeAreaInset(edge:.bottom,spacing:0) {
            VStack(spacing:10) { controls }.padding(.horizontal,18).padding(.vertical,12)
                .frame(maxWidth:.infinity).background(Color.surface)
        }
    }
}
struct Title: View {
    let title, detail: String
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(title).font(.largeTitle.bold())
            Text(detail).font(.body).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine)
    }
}
/// The last failure, next to the control that caused it. It shakes once.
struct Problem: View {
    let error: String?
    let fails: Int
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        if let error {
            Text(error).bold().foregroundStyle(Color.sambal).frame(maxWidth:.infinity,alignment:.leading)
                .keyframeAnimator(initialValue:0.0,trigger:fails) { [calm] text,x in text.offset(x:calm ? 0 : x) } keyframes: { _ in
                    LinearKeyframe(-10,duration:0.06); LinearKeyframe(10,duration:0.08)
                    LinearKeyframe(-7,duration:0.08); LinearKeyframe(5,duration:0.08); LinearKeyframe(0,duration:0.08)
                }
                .onChange(of:fails,initial:true) { AccessibilityNotification.Announcement(error).post() }
                .sensoryFeedback(.error,trigger:fails)
        }
    }
}
struct Big: View {
    let label: String
    var enabled = true
    let tap: () -> Void
    var body: some View {
        Button(action:tap) { Text(label).frame(minHeight:32).action() }
            .buttonStyle(Press()).disabled(!enabled).opacity(enabled ? 1 : 0.45)
    }
}
struct Quiet: View {
    let label: String
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            Text(label).fontWeight(.semibold).multilineTextAlignment(.center).padding(.horizontal,16)
                .frame(maxWidth:.infinity,minHeight:52).overlay { Capsule().stroke(Color.muted,lineWidth:1) }.contentShape(Capsule())
        }.buttonStyle(Press())
    }
}
struct Entry: ViewModifier {
    func body(content: Self.Content) -> some View {
        content.textFieldStyle(.plain).padding(16).overlay { RoundedRectangle(cornerRadius:14).stroke(Color.muted,lineWidth:1.5) }
    }
}
/// Today and this week so far, from Monday. Nil until the first answer.
struct Takings: View {
    let week: [DayTotal]?
    let offline: Bool
    let unit, art, hint: String
    @State private var grown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    private func count(_ n: Int) -> String { n == 1 ? "1 \(unit)" : "\(n) \(unit)s" }
    var body: some View {
        VStack(alignment:.leading,spacing:16) {
            if let week, let today = week.last {
                VStack(alignment:.leading,spacing:4) {
                    Text("Today").font(.title3.bold())
                    Text(rm(today.total)).font(.system(.largeTitle,weight:.heavy)).contentTransition(.numericText())
                    Text(count(today.orders)).foregroundStyle(Color.muted)
                }.frame(maxWidth:.infinity,alignment:.leading).accessibilityElement(children:.combine).panel()
                if week.allSatisfy({ $0.orders == 0 }) { Notice(art:art,title:"No \(unit)s yet this week",detail:hint) }
                else { chart(week) }
            } else if offline {
                Notice(art:"no-connection",title:"No connection",detail:"Your totals will show when you’re back online.")
            } else { Text("Adding it up…").foregroundStyle(Color.muted) }
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:week)
    }
    private func chart(_ week: [DayTotal]) -> some View {
        let most = max(week.map(\.total).max() ?? 1,1)
        return VStack(alignment:.leading,spacing:14) {
            VStack(alignment:.leading,spacing:4) {
                Text("This week").font(.title3.bold())
                Text(rm(week.map(\.total).reduce(0,+))+"  ·  "+count(week.map(\.orders).reduce(0,+)))
            }.accessibilityElement(children:.combine)
            ForEach(Array(week.enumerated()),id:\.offset) { n,day in
                let today = n == week.count-1
                let name = Text(today ? days[n]+", today" : days[n]).fontWeight(today ? .bold : .regular)
                let sum = Text(day.orders == 0 ? "No \(unit)s" : rm(day.total)+"  ·  "+count(day.orders)).foregroundStyle(day.orders == 0 ? Color.muted : Color.ink)
                VStack(alignment:.leading,spacing:6) {
                    // The amount drops to a second line when the text is large.
                    ViewThatFits(in:.horizontal) {
                        HStack { name; Spacer(); sum }
                        VStack(alignment:.leading) { name; sum }
                    }
                    if day.total > 0 {
                        GeometryReader { g in
                            UnevenRoundedRectangle(bottomTrailingRadius:4,topTrailingRadius:4).fill(Color.mango)
                                .frame(width:g.size.width*(grown || calm ? max(CGFloat(day.total)/CGFloat(most),0.01) : 0.01))
                        }.frame(height:10)
                    }
                }.accessibilityElement(children:.combine)
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .onAppear { withAnimation(Motion.settle) { grown = true } }
    }
}
