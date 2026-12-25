import SwiftUI
import AVFoundation

/// The new order sound.
@MainActor enum Bell {
    private static let player = Bundle.main.url(forResource:"ring",withExtension:"wav").flatMap { try? AVAudioPlayer(contentsOf:$0) }
    static func ring() {
        // Playback still sounds when the phone is on silent.
        try? AVAudioSession.sharedInstance().setCategory(.playback,options:.duckOthers)
        try? AVAudioSession.sharedInstance().setActive(true)
        player?.currentTime = 0
        player?.play()
    }
    static func stop() {
        player?.stop()
        try? AVAudioSession.sharedInstance().setActive(false,options:.notifyOthersOnDeactivation)
    }
    /// Too low to hear across a kitchen.
    static var faint: Bool { AVAudioSession.sharedInstance().outputVolume < 0.5 }
}

/// The time left to answer an order, each second. In the last two minutes it says so in words too.
struct Left<V: View>: View {
    let until: Double
    @ViewBuilder let content: (_ left: Double,_ time: String,_ last: Bool) -> V
    var body: some View {
        TimelineView(.periodic(from:.now,by:1)) { now in
            let left = max(0,until-now.date.timeIntervalSince1970), s = Int(left)
            content(left,"\(s/60):"+String(format:"%02d",s%60),s < 120)
                .accessibilityElement(children:.ignore).accessibilityLabel(s < 60 ? "Less than a minute left to answer" : s < 120 ? "1 minute left to answer" : "\(s/60) minutes left to answer")
        }
    }
}
/// The time left on a ticket.
struct TimeLeft: View {
    let until: Double
    var body: some View {
        Left(until:until) { _,time,last in
            VStack(spacing:0) {
                Text(last ? "Answer now" : "Answer in").font(.label)
                Text(time).font(.heading).monospacedDigit()
            }
            .foregroundStyle(last ? Color.surface : .ink).padding(.horizontal,12).padding(.vertical,8)
            .background(last ? Color.danger : .fill,in:soft).animation(Motion.fade,value:last)
        }
    }
}

/// A new order fills the screen until someone answers it or puts it aside.
struct Call: View {
    @ObservedObject var m: Store
    let t: Ticket
    let more: Int
    let aside: () -> Void
    @State private var mins: Int
    @State private var ask = false
    @ScaledMetric(relativeTo:.largeTitle) private var wide = 176.0
    init(m: Store,t: Ticket,more: Int,aside: @escaping () -> Void) { self.m = m; self.t = t; self.more = more; self.aside = aside; _mins = State(initialValue:m.usual) }
    var body: some View {
        Page {
            VStack(spacing:16) {
                VStack(spacing:0) {
                    Heading("New order")
                    if more > 0 { Text("\(more) more waiting").foregroundStyle(Color.muted) }
                }
                if let until = t.until { ring(until) }
            }.frame(maxWidth:.infinity)
            VStack(alignment:.leading,spacing:12) {
                Named(t:t)
                Divider()
                Plates(t:t)
                Owed(t:t)
            }.panel()
        } controls: {
            Problem(error:m.error)
            Minutes(mins:$mins)
            Big(label:"Accept, ready in \(mins) minutes",busy:m.busy) { m.accept(t,mins) }
            // One above the other when the text is large.
            ViewThatFits(in:.horizontal) {
                HStack(spacing:8) { others }
                VStack(spacing:0) { others }
            }
        }
        .declines(t,m,$ask).accessibilityAddTraits(.isModal)
        .onAppear {
            // A dish may be half written underneath.
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder),to:nil,from:nil,for:nil)
            AccessibilityNotification.ScreenChanged().post()
        }
    }
    @ViewBuilder private var others: some View {
        Plain(label:"Decline",danger:true,enabled:!m.busy) { ask = true }
        Plain(label:"See all orders",tap:aside)
    }
    private func ring(_ until: Double) -> some View {
        Left(until:until) { left,time,last in
            ZStack {
                Circle().stroke(Color.line,lineWidth:12)
                Circle().trim(from:0,to:min(1,left/max(1,until-t.placed))).rotation(.degrees(-90))
                    .stroke(last ? Color.danger : .ink,style:.init(lineWidth:12,lineCap:.round)).animation(Motion.calm ? nil : .linear(duration:1),value:left)
                VStack(spacing:0) {
                    Text(time).font(.display).monospacedDigit()
                    Text(last ? "Answer now" : "left to answer").font(last ? .strong : .body)
                }.foregroundStyle(last ? Color.danger : .ink).lineLimit(1).minimumScaleFactor(0.5).padding(24)
            }.padding(6).frame(width:min(wide,280),height:min(wide,280))
        }
    }
}
/// How long the kitchen needs.
struct Minutes: View {
    @Binding var mins: Int
    @ScaledMetric(relativeTo:.subheadline) private var least = 56.0
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text("Minutes until ready").font(.strong)
            // Wraps to a second row when the text is large.
            LazyVGrid(columns:[GridItem(.adaptive(minimum:least),spacing:8)],alignment:.leading,spacing:0) {
                ForEach([10,15,20,30,45],id:\.self) { n in Chip(label:"\(n)",on:mins == n) { mins = n }.accessibilityLabel("\(n) minutes") }
            }
        }
    }
}
extension View {
    func declines(_ t: Ticket,_ m: Store,_ ask: Binding<Bool>) -> some View {
        alert("Decline \(t.number)?",isPresented:ask) {
            ForEach(Ticket.reasons,id:\.self) { why in Button(why,role:.destructive) { m.decline(t,why) } }
            Button("Keep order",role:.cancel) {}
        } message: { Text("The customer sees the reason you choose.") }
    }
}

// MARK: Parts of a ticket
struct Named: View {
    let t: Ticket
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            Text(t.number).font(.head)
            Text((t.pickup ? "Pickup" : "Delivery")+"  ·  "+t.name).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine)
    }
}
/// Read from across a kitchen, so the dishes are the largest text on the ticket.
struct Plates: View {
    let t: Ticket
    var body: some View {
        if let lines = t.lines {
            ForEach(Array(lines.enumerated()),id:\.offset) { _,l in
                VStack(alignment:.leading,spacing:2) {
                    Text("\(l.qty) × \(l.name)").font(.head)
                    Group {
                        ForEach(l.chosen,id:\.self) { Text("+ "+$0) }
                        if !l.note.isEmpty { Text("“\(l.note)”").font(.strong).foregroundStyle(Color.danger) }
                    }.padding(.leading,28)
                }
            }
        } else {
            // Orders from before sizes and extras have no lines.
            ForEach(t.summary.split(separator:#/, (?=\d+ × )/#),id:\.self) { Text($0).font(.head) }
        }
        if !t.note.isEmpty { Text("Note: "+t.note).font(.strong).padding(12).frame(maxWidth:.infinity,alignment:.leading).background(Color.fill,in:soft) }
    }
}
/// One thing the kitchen has to notice.
struct News: View {
    let icon, text: String
    var back = Color.fill, front = Color.ink
    var body: some View {
        HStack(spacing:12) {
            Image(systemName:icon).font(.title3).accessibilityHidden(true)
            Text(text).font(.strong).multilineTextAlignment(.leading)
        }.foregroundStyle(front).padding(12).frame(maxWidth:.infinity,alignment:.leading).background(back,in:soft).accessibilityElement(children:.combine)
    }
}
/// Whether there is cash to take, and who takes it.
struct Owed: View {
    let t: Ticket
    var body: some View {
        if t.owed == 0 { Mark(text:"Paid online",good:true) }
        else if t.own && ["Ready","On the way"].contains(t.status) { News(icon:"banknote",text:"Collect \(rm(t.owed)) in cash") }
        else { Text(t.own ? "Collect \(rm(t.owed)) in cash" : "Cash. The rider collects \(rm(t.owed)).").font(.strong) }
    }
}
