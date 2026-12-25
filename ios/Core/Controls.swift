import SwiftUI

/// Scrolls its content above controls that stay within reach of a thumb.
struct Page<V: View, C: View>: View {
    @ViewBuilder let content: V
    @ViewBuilder let controls: C
    var body: some View {
        ScrollView {
            VStack(alignment:.leading,spacing:16) { content }.padding(.horizontal,16).padding(.top,8).padding(.bottom,24)
                .frame(maxWidth:650,alignment:.leading).frame(maxWidth:.infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge:.bottom,spacing:0) { if C.self != EmptyView.self { Dock { controls } } }
        .background(Color.surface.ignoresSafeArea())
    }
}
extension Page where C == EmptyView {
    init(@ViewBuilder content: () -> V) { self.init(content:content) { EmptyView() } }
}
/// The controls at the foot of a page.
struct Dock<C: View>: View {
    @ViewBuilder let controls: C
    var body: some View {
        VStack(spacing:8) { controls }.bar().padding(.horizontal,16).padding(.vertical,12).frame(maxWidth:650).frame(maxWidth:.infinity)
            .background(Color.surface.ignoresSafeArea(edges:.bottom)).overlay(alignment:.top) { Color.line.frame(height:1) }
    }
}
extension View {
    /// Like the system's own bars, one at the foot of a page stops growing before it covers the page.
    func bar() -> some View { dynamicTypeSize(...DynamicTypeSize.accessibility1) }
}
struct Heading: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).font(.heading).accessibilityAddTraits(.isHeader) }
}
struct Subhead: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).font(.head).accessibilityAddTraits(.isHeader) }
}
struct Title: View {
    let title, detail: String
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(title).font(.heading)
            Text(detail).foregroundStyle(Color.muted)
        }.fixedSize(horizontal:false,vertical:true).accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
    }
}

/// Gives a little under the finger.
struct Press: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(Rectangle()).scaleEffect(configuration.isPressed && !Motion.calm ? 0.98 : 1)
            .opacity(configuration.isPressed ? 0.85 : 1).animation(Motion.quick,value:configuration.isPressed)
    }
}
/// The last failure, next to the control that caused it.
struct Problem: View {
    let error: String?
    var body: some View {
        ZStack {
            if let error {
                Mark(text:error,good:false).frame(maxWidth:.infinity,alignment:.leading).padding(.vertical,4).transition(.opacity)
                    .onChange(of:error,initial:true) { AccessibilityNotification.Announcement(error).post() }
            }
        }.animation(Motion.move,value:error).sensoryFeedback(trigger:error) { _,now in now == nil ? nil : .error }
    }
}
/// How something stands, in an icon and words so it never depends on colour. Nil is neither good nor bad.
struct Mark: View {
    let text: String
    let good: Bool?
    var body: some View {
        HStack(alignment:.firstTextBaseline,spacing:6) {
            Image(systemName:good == nil ? "clock" : good! ? "checkmark.circle.fill" : "exclamationmark.circle.fill").accessibilityHidden(true)
            Text(text).multilineTextAlignment(.leading)
        }.font(.label).foregroundStyle(good == nil ? Color.muted : good! ? .good : .danger)
    }
}
/// Shown while there is no connection.
struct Offline: View {
    let text: String
    var tap: (() -> Void)? = nil
    var body: some View {
        Button { tap?() } label: {
            Text(text).font(.label).multilineTextAlignment(.center).foregroundStyle(Color.surface)
                .padding(.horizontal,16).padding(.vertical,10).frame(maxWidth:.infinity).background(Color.ink.ignoresSafeArea(edges:.top))
        }.buttonStyle(.plain).allowsHitTesting(tap != nil).accessibilityRemoveTraits(tap == nil ? .isButton : [])
            .onAppear { AccessibilityNotification.Announcement(text).post() }.transition(Motion.calm ? .opacity : .move(edge:.top))
    }
}
/// The one main thing to do. The amount rolls when it changes.
struct Big: View {
    let label: String
    var enabled = true, busy = false
    var amount: String? = nil
    let tap: () -> Void
    var body: some View {
        Button { if !busy { tap() } } label: {
            ZStack {
                HStack {
                    if amount == nil { Spacer(minLength:0) }
                    Text(label).multilineTextAlignment(.center)
                    Spacer(minLength:0)
                    if let amount { Text(amount).monospacedDigit().contentTransition(.numericText()).animation(Motion.quick,value:amount) }
                }.opacity(busy ? 0 : 1)
                if busy { ProgressView().tint(Color.onMango).transition(.opacity) }
            }
            .animation(Motion.fade,value:busy)
            .font(.strong).foregroundStyle(enabled ? Color.onMango : .muted).padding(.horizontal,20).padding(.vertical,8)
            .frame(maxWidth:.infinity,minHeight:56).background(enabled ? Color.mango : .fill,in:round)
        }.buttonStyle(Press()).disabled(!enabled).accessibilityValue(busy ? "Working" : "")
    }
}
/// Ends a list of past orders. More is nil while older ones are on their way.
struct Older: View {
    let more: Bool?
    let tap: () -> Void
    var body: some View {
        if more == nil { Text("Getting older orders…").foregroundStyle(Color.muted) }
        else if more == true { Quiet(label:"Show older orders",tap:tap) }
    }
}
struct Quiet: View {
    let label: String
    var icon: String? = nil
    var enabled = true, wide = true
    let tap: () -> Void
    var body: some View {
        Button(action:tap) { Self.face(label,icon,wide).foregroundStyle(enabled ? Color.ink : .muted) }.buttonStyle(Press()).disabled(!enabled)
    }
    /// Also worn by controls that only look like a button, such as the photo picker.
    static func face(_ label: String,_ icon: String? = nil,_ wide: Bool = true) -> some View {
        HStack(spacing:8) {
            if let icon { Image(systemName:icon) }
            Text(label).multilineTextAlignment(.center)
        }.font(.strong).padding(.horizontal,16).padding(.vertical,8).frame(maxWidth:wide ? .infinity : nil,minHeight:52).background(Color.fill,in:round).contentShape(round)
    }
}
struct Plain: View {
    let label: String
    var danger = false, enabled = true
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            Text(label).font(.strong).multilineTextAlignment(.center).foregroundStyle(!enabled ? Color.muted : danger ? .danger : .ink)
                .padding(.horizontal,12).frame(maxWidth:.infinity,minHeight:48)
        }.buttonStyle(Press()).disabled(!enabled)
    }
}
/// A round icon button. Over a photo or a map it floats.
struct Tool: View {
    let icon, label: String
    var floats = false
    var tint = Color.ink
    let tap: () -> Void
    @ScaledMetric private var scaled = 48.0
    var body: some View {
        // Grows with the text, until it would crowd what is beside it.
        let side = min(max(scaled,48),72)
        Button(action:tap) {
            disc(Image(systemName:icon).font(.system(size:side*0.375,weight:.semibold)).contentTransition(.symbolEffect(.replace)).foregroundStyle(tint)
                .frame(width:side,height:side))
        }.buttonStyle(Press()).accessibilityLabel(label)
    }
    @ViewBuilder private func disc<V: View>(_ mark: V) -> some View {
        if !floats { mark.background(Color.fill,in:Circle()) }
        // Tinted, because the icon keeps its colour over a dark photo or map.
        else if #available(iOS 26.0,*) { mark.glassEffect(.regular.tint(Color.surface.opacity(0.7)),in:.circle) }
        else { mark.background(Color.surface,in:Circle()).shadow(color:.black.opacity(0.18),radius:4,y:2) }
    }
}
/// One line of a list, with somewhere to go.
struct Item: View {
    let icon, title: String
    var detail: String? = nil
    var danger = false
    var end: String? = nil
    let tap: () -> Void
    @ScaledMetric(relativeTo:.title3) private var wide = 26.0
    var body: some View {
        Button(action:tap) {
            HStack(spacing:16) {
                Image(systemName:icon).font(.title3).frame(width:wide).accessibilityHidden(true)
                VStack(alignment:.leading,spacing:2) {
                    Text(title).font(.strong)
                    if let detail { Text(detail).font(.subheadline).foregroundStyle(Color.muted) }
                }.multilineTextAlignment(.leading)
                Spacer(minLength:0)
                if let end { Text(end).foregroundStyle(Color.muted) }
                if !danger { Image(systemName:"chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Color.muted).accessibilityHidden(true) }
            }.foregroundStyle(danger ? Color.danger : .ink).padding(.vertical,10).frame(minHeight:60).contentShape(Rectangle())
        }.buttonStyle(Press())
    }
}
struct Chip: View {
    let label: String
    let on: Bool
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            Text(label).font(.label).lineLimit(1).foregroundStyle(on ? Color.surface : .ink).padding(.horizontal,16).frame(minHeight:40)
                .background(on ? Color.ink : .fill,in:Capsule()).padding(.vertical,4).contentShape(Rectangle())
        }.buttonStyle(Press()).animation(Motion.fade,value:on).accessibilityAddTraits(on ? .isSelected : [])
    }
}
/// A field that keeps its label once it is filled in.
struct Entry: View {
    let label: String
    @Binding var text: String
    var font = Font.body
    var keys = UIKeyboardType.default
    var lines = 1, most = 0
    var center = false
    /// Stays in front of what is typed, such as +60.
    var before = ""
    /// What the phone may fill in by itself.
    var content: UITextContentType? = nil
    @FocusState private var focus: Bool
    var body: some View {
        VStack(alignment:center ? .center : .leading,spacing:2) {
            if !text.isEmpty { Text(label).font(.caption).foregroundStyle(Color.muted).accessibilityHidden(true).transition(.opacity) }
            HStack(spacing:8) {
                if !before.isEmpty { Text(before).accessibilityHidden(true) }
                TextField("",text:$text,prompt:Text(label).foregroundStyle(Color.muted),axis:lines > 1 ? .vertical : .horizontal).lineLimit(1...lines)
                    .multilineTextAlignment(center ? .center : .leading).keyboardType(keys).textContentType(content).focused($focus)
                    .accessibilityLabel(before.isEmpty ? label : label+", after "+before)
            }.font(font)
        }
        .padding(.horizontal,16).padding(.vertical,8).frame(maxWidth:.infinity,minHeight:58).background(Color.fill,in:soft)
        .overlay { soft.stroke(Color.ink,lineWidth:focus ? 2 : 0) }
        .contentShape(Rectangle()).onTapGesture { focus = true }
        .animation(Motion.quick,value:text.isEmpty).animation(Motion.fade,value:focus)
        .onChange(of:text) { if most > 0 && text.count > most { text = String(text.prefix(most)) } }
    }
}
struct Stars: View {
    let given: Int
    let label: (Int) -> String
    let tap: (Int) -> Void
    var body: some View {
        HStack(spacing:0) {
            ForEach(1...5,id:\.self) { n in
                Button { tap(n) } label: {
                    Image(systemName:n <= given ? "star.fill" : "star").font(.title2).foregroundStyle(n <= given ? Color.mango : .muted).frame(width:48,height:44)
                }.buttonStyle(Press()).accessibilityLabel(label(n)).accessibilityAddTraits(n == given ? .isSelected : [])
            }
        }
        // Five have to fit across the screen.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2).animation(Motion.fade,value:given).sensoryFeedback(.selection,trigger:given)
    }
}
/// Where an order has got to. Each part fills once, when it is reached.
struct Steps: View {
    let count, now: Int
    var body: some View {
        HStack(spacing:4) {
            ForEach(0..<count,id:\.self) { k in
                Capsule().fill(Color.line).overlay { Rectangle().fill(Color.ink).scaleEffect(x:k <= now ? 1 : 0,anchor:.leading) }.clipShape(Capsule()).frame(height:4)
            }
        }.animation(Motion.move,value:now).accessibilityHidden(true)
    }
}
/// Done. The mark is drawn once.
struct Tick: View {
    @State private var part = 0.0
    var body: some View {
        Circle().fill(Color.good).frame(width:56,height:56).overlay {
            Path { p in p.move(to:.init(x:16.2,y:29.1)); p.addLine(to:.init(x:24.6,y:37)); p.addLine(to:.init(x:40.3,y:20.2)) }
                .trim(from:0,to:part).stroke(Color.surface,style:.init(lineWidth:4.5,lineCap:.round,lineJoin:.round))
        }
        .onAppear { withAnimation(Motion.calm ? nil : .easeInOut(duration:0.45).delay(0.25)) { part = 1 } }.accessibilityHidden(true)
    }
}
/// Fills an empty or failed screen.
struct Notice: View {
    let art, title, detail: String
    var body: some View {
        VStack(spacing:4) {
            Art(name:art).frame(maxWidth:220).padding(.bottom,12)
            Text(title).font(.head)
            Text(detail).foregroundStyle(Color.muted).frame(maxWidth:300)
        }.multilineTextAlignment(.center).padding(.vertical,24).frame(maxWidth:.infinity).accessibilityElement(children:.combine)
    }
}
/// Fills a page that could not load.
struct Failed: View {
    let error: Error
    let again: () -> Void
    var body: some View {
        VStack(spacing:16) {
            if error is URLError { Notice(art:"no-connection",title:"No connection",detail:"Check your signal and try again.") }
            else { Notice(art:"something-wrong",title:"Something went wrong",detail:(error as? Rejected)?.error ?? "Try again in a moment.") }
            Big(label:"Try again",tap:again)
        }
    }
}
/// Stands in for a list that is on its way, in the shape of its rows.
struct Loading: View {
    var rows = 5
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            ForEach(0..<rows,id:\.self) { n in
                if n > 0 { Divider() }
                VStack(alignment:.leading,spacing:6) {
                    Text(n % 2 == 0 ? "The name of a row" : "A row with a longer name").font(.strong)
                    Text("And a detail").font(.subheadline)
                }.foregroundStyle(Color.muted).redacted(reason:.placeholder).padding(.vertical,12)
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading)
        // A slow breath says it is still working. With reduced motion it stays still.
        .phaseAnimator(Motion.calm ? [1] : [1,0.5]) { $0.opacity($1) } animation: { _ in .easeInOut(duration:1) }
        .accessibilityElement(children:.ignore).accessibilityLabel("Loading")
    }
}
/// Two ends of a line, which stack when the text is large.
struct Ends<A: View, B: View>: View {
    @ViewBuilder let start: A
    @ViewBuilder let end: B
    var body: some View {
        ViewThatFits(in:.horizontal) {
            HStack { start; Spacer(minLength:12); end }
            VStack(alignment:.leading,spacing:2) { start; end }.frame(maxWidth:.infinity,alignment:.leading)
        }.accessibilityElement(children:.combine)
    }
}
extension Ends where A == Text, B == Text {
    init(_ start: String,_ end: String) { self.init { Text(start) } end: { Text(end) } }
}
/// Today and this week so far, from Monday. Nil until the first answer.
struct Takings: View {
    let week: [DayTotal]?
    let offline: Bool
    let unit, art, hint: String
    @State private var grown = false
    private func count(_ n: Int) -> String { n == 1 ? "1 \(unit)" : "\(n) \(unit)s" }
    var body: some View {
        VStack(alignment:.leading,spacing:16) {
            if let week, let today = week.last {
                VStack(alignment:.leading,spacing:2) {
                    Text("Today").foregroundStyle(Color.muted)
                    Text(rm(today.total)).font(.display).contentTransition(.numericText())
                    Text(count(today.orders)).foregroundStyle(Color.muted)
                }.accessibilityElement(children:.combine)
                if week.allSatisfy({ $0.orders == 0 }) { Notice(art:art,title:"No \(unit)s yet this week",detail:hint) } else { chart(week) }
            } else if offline { Notice(art:"no-connection",title:"No connection",detail:"Your totals will show when you’re back online.") }
            else { Loading() }
        }.animation(Motion.move,value:week)
    }
    @ViewBuilder private func chart(_ week: [DayTotal]) -> some View {
        let most = max(week.map(\.total).max() ?? 1,1)
        Divider()
        Ends("This week",rm(week.map(\.total).reduce(0,+))).font(.head)
        ForEach(Array(week.enumerated()),id:\.offset) { n,day in
            let today = n == week.count-1
            VStack(alignment:.leading,spacing:6) {
                Ends { Text(today ? "Today" : days[n]).font(today ? .strong : .body) } end: {
                    Text(day.orders == 0 ? "No \(unit)s" : count(day.orders)+"  ·  "+rm(day.total)).foregroundStyle(day.orders == 0 ? Color.muted : .ink)
                }
                if day.total > 0 {
                    RoundedRectangle(cornerRadius:4).fill(today ? Color.mango : .line).frame(height:8)
                        .scaleEffect(x:grown ? max(CGFloat(day.total)/CGFloat(most),0.01) : 0.01,anchor:.leading)
                }
            }.accessibilityElement(children:.combine)
        }.onAppear { withAnimation(Motion.move) { grown = true } }
    }
}
/// Each day and its times.
struct Daily: View {
    let hours: [[String]?]
    var body: some View {
        ForEach(Array(zip(days,hours)),id:\.0) { name,day in
            Ends { Text(name) } end: { Text(span(day)).foregroundStyle(day == nil ? Color.muted : .ink) }
        }
    }
}
