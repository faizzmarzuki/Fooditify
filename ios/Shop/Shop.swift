import SwiftUI
import AVFoundation
import PhotosUI

@main struct ShopApp: App {
    var body: some Scene {
        WindowGroup { Front() }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}

struct Front: View {
    @StateObject var m: Store
    init(store: Store? = nil) { _m = StateObject(wrappedValue:store ?? Store()) }
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var calm
    private var ringing: Bool { !m.fresh.isEmpty && phase != .background }
    @State private var beats = 0
    var body: some View {
        VStack(spacing:0) {
            if m.offline {
                Text("No connection. New orders can’t ring. Trying again…").bold().foregroundStyle(Color.sambal)
                    .multilineTextAlignment(.center).frame(maxWidth:.infinity).padding(12).background(Color.cream)
            }
            ZStack {
                Group {
                    if m.key.isEmpty { SignIn(m:m).frame(maxWidth:650) } else { Board(m:m) }
                }
                .transition(calm ? .opacity : .asymmetric(insertion:.move(edge:.trailing).combined(with:.opacity),removal:.opacity))
            }.frame(maxWidth:.infinity,maxHeight:.infinity)
            .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:m.key.isEmpty)
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .task(id:"\(phase == .background)"+m.key) {
            guard phase != .background, !m.key.isEmpty else { return }
            await m.watch()
        }
        .task(id:ringing) { if ringing { await ring() } }
        .sensoryFeedback(.warning,trigger:beats)
        #if os(iOS)
        // Orders only ring while the app is open, so the screen stays on.
        .onChange(of:m.key.isEmpty,initial:true) { _,out in UIApplication.shared.isIdleTimerDisabled = !out }
        #endif
    }
    /// Rings and buzzes until every new order is answered.
    // shortcut: silent when the app is closed or the phone is locked, needs push notifications before a pilot
    private func ring() async {
        #if os(iOS)
        // Playback still sounds when the phone is on silent.
        try? AVAudioSession.sharedInstance().setCategory(.playback,options:.duckOthers)
        try? AVAudioSession.sharedInstance().setActive(true)
        defer { try? AVAudioSession.sharedInstance().setActive(false,options:.notifyOthersOnDeactivation) }
        #endif
        let bell = Bundle.main.url(forResource:"ring",withExtension:"wav").flatMap { try? AVAudioPlayer(contentsOf:$0) }
        defer { bell?.stop() }
        while !Task.isCancelled {
            bell?.currentTime = 0
            bell?.play()
            beats += 1
            try? await Task.sleep(for:.seconds(3))
        }
    }
}

private struct SignIn: View {
    @ObservedObject var m: Store
    @State private var key = ""
    var body: some View {
        Page {
            Wordmark().frame(width:150,height:58)
            Drift { Art(name:"shop-kitchen") }.frame(maxWidth:.infinity).frame(height:230)
            Title(title:"Welcome, shop",detail:"Paste the shop key your Foodify admin gave you.")
            TextField("Shop key",text:$key).autocorrectionDisabled()
            #if os(iOS)
                .textInputAutocapitalization(.never)
            #endif
                .modifier(Entry())
        } controls: {
            Problem(error:m.error,fails:m.fails)
            Big(label:m.busy ? "Checking…" : "Sign in",enabled:!key.isEmpty && !m.busy) { m.signIn(key) }
        }
    }
}

private struct Board: View {
    @ObservedObject var m: Store
    @State private var stage: Int? = 0
    @State private var menu = false
    @Namespace private var kitchen
    @Environment(\.accessibilityReduceMotion) private var calm
    private let names = ["New","Cooking","Ready"]
    var body: some View {
        let lists = [m.fresh,m.cooking,m.ready]
        VStack(spacing:0) {
            Header(m:m,menu:$menu)
            GeometryReader { g in
                if menu { Menu(m:m).transition(.opacity) }
                else if g.size.width >= 700 {
                    HStack(alignment:.top,spacing:0) {
                        ForEach(0..<3,id:\.self) { k in
                            VStack(alignment:.leading,spacing:0) {
                                Text("\(names[k]) · \(lists[k].count)").font(.title3.bold()).padding(.horizontal,14).padding(.vertical,8)
                                    .accessibilityAddTraits(.isHeader)
                                Lane(m:m,stage:k,list:lists[k],kitchen:kitchen)
                            }
                        }
                    }.padding(.horizontal,10)
                } else {
                    VStack(spacing:0) {
                        HStack(spacing:8) {
                            ForEach(0..<3,id:\.self) { k in
                                Tab(name:names[k],count:lists[k].count,on:(stage ?? 0) == k,ringing:k == 0 && !lists[0].isEmpty) {
                                    withAnimation(calm ? nil : Motion.settle) { stage = k }
                                }
                            }
                        }.padding(.horizontal,14).padding(.vertical,4)
                        ScrollView(.horizontal) {
                            HStack(spacing:0) {
                                ForEach(0..<3,id:\.self) { k in
                                    Lane(m:m,stage:k,list:lists[k],kitchen:nil).frame(width:g.size.width)
                                }
                            }.scrollTargetLayout()
                        }
                        .scrollTargetBehavior(.paging).scrollPosition(id:$stage).scrollIndicators(.hidden)
                    }
                }
            }
            if m.error != nil { Problem(error:m.error,fails:m.fails).padding(.horizontal,18).padding(.vertical,10) }
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:lists)
        .animation(.easeOut(duration:0.2),value:menu)
        .task(id:m.fails) {
            guard m.error != nil, (try? await Task.sleep(for:.seconds(6))) != nil else { return }
            m.error = nil
        }
    }
}

private struct Header: View {
    @ObservedObject var m: Store
    @Binding var menu: Bool
    @State private var ask = false
    var body: some View {
        if let shop = m.shop {
            let closed = shop.closed == true
            let name = VStack(alignment:.leading,spacing:2) {
                Text(shop.name).font(.title2.weight(.heavy)).accessibilityAddTraits(.isHeader)
                Text(closed ? "○ Paused" : shop.shut != nil ? "○ Closed" : "● Open").bold().foregroundStyle(shop.away != nil ? Color.sambal : Color.pandan)
            }
            let buttons = HStack(spacing:8) {
                Quiet(label:!menu ? "Menu" : m.fresh.isEmpty ? "Orders" : "Orders · \(m.fresh.count)") { menu.toggle() }.fixedSize()
                Quiet(label:closed ? "Open shop" : "Pause") { if closed { m.open(true) } else { ask = true } }.fixedSize()
            }
            // The buttons drop to a second line when the text is large.
            ViewThatFits(in:.horizontal) {
                HStack { name.fixedSize(); Spacer(); buttons }
                VStack(alignment:.leading) { name; buttons }.frame(maxWidth:.infinity,alignment:.leading)
            }
            .padding(.horizontal,18).padding(.vertical,8)
            .alert("Pause new orders?",isPresented:$ask) {
                Button("Pause",role:.destructive) { m.open(false) }
                Button("Stay open",role:.cancel) {}
            } message: { Text("Customers can’t order until you open again. Orders you already have stay on the board.") }
        }
    }
}
private struct Tab: View {
    let name: String
    let count: Int
    let on, ringing: Bool
    let tap: () -> Void
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        Button(action:tap) {
            Text(count > 0 ? "\(name) \(count)" : name).bold().lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal,6)
                .foregroundStyle(on ? Color.onMango : Color.ink)
                .frame(maxWidth:.infinity,minHeight:52).background(on ? Color.mango : Color.cream,in:Capsule()).contentShape(Capsule())
        }
        .buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : [])
        .phaseAnimator(ringing && !calm ? [1,1.05] : [1]) { tab,size in tab.scaleEffect(size) } animation: { _ in .easeInOut(duration:0.5) }
    }
}

private struct Menu: View {
    @ObservedObject var m: Store
    @State private var sales = false
    @State private var past = false
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let dishes = m.shop?.items ?? []
        Group {
            if m.draft != nil { NewDish(m:m).frame(maxWidth:650).frame(maxWidth:.infinity).transition(.opacity) }
            else if let o = m.options, let d = dishes.first(where:{ $0.id == o.dish }) { Choices(m:m,d:d).frame(maxWidth:650).frame(maxWidth:.infinity).transition(.opacity) }
            else if m.hours != nil { Week(m:m).frame(maxWidth:650).frame(maxWidth:.infinity).transition(.opacity) }
            else if sales { Sales(m:m) { sales = false }.frame(maxWidth:650).frame(maxWidth:.infinity).transition(.opacity) }
            else if past { Past(m:m) { past = false }.frame(maxWidth:650).frame(maxWidth:.infinity).transition(.opacity) }
            else {
                ScrollViewReader { page in
                    ScrollView {
                        VStack(spacing:12) {
                            HStack(spacing:8) {
                                Quiet(label:"Sales") { sales = true }
                                Quiet(label:"Past orders") { past = true }
                            }
                            Quiet(label:"Add a dish") { m.draft = Draft() }
                            Cover(m:m)
                            Hours(m:m)
                            Halal(m:m)
                            if dishes.isEmpty { Notice(art:"menu-empty",title:"No dishes yet",detail:"Customers see each dish as soon as you add it.") }
                            LazyVGrid(columns:[GridItem(.adaptive(minimum:300),spacing:12)],spacing:12) {
                                ForEach(dishes) { Item(m:m,d:$0).transition(.opacity) }
                            }
                        }.padding(.horizontal,10).padding(.top,8).padding(.bottom,24)
                    }
                    // Bring a new dish into view.
                    .onChange(of:m.saved,initial:true) { _,id in if let id { withAnimation(calm ? nil : Motion.settle) { page.scrollTo(id) } } }
                }.transition(.opacity)
            }
        }
        .animation(.easeOut(duration:0.2),value:m.draft != nil || m.options != nil || m.hours != nil || sales || past)
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:dishes.map(\.id))
        .task(id:m.saved) {
            guard m.saved != nil, (try? await Task.sleep(for:.seconds(2.5))) != nil else { return }
            m.saved = nil
        }
        .sensoryFeedback(trigger:m.saved) { _,now in now == nil ? nil : .success }
    }
}
private struct Past: View {
    @ObservedObject var m: Store
    let back: () -> Void
    private func name(_ d: Date) -> String {
        let c = Calendar.current
        if c.isDateInToday(d) { return "Today" }
        if c.isDateInYesterday(d) { return "Yesterday" }
        let plain = Date.FormatStyle(locale:Locale(identifier:"en_MY")).weekday(.wide).day().month(.abbreviated)
        return d.formatted(c.isDate(d,equalTo:Date(),toGranularity:.year) ? plain : plain.year())
    }
    var body: some View {
        let list = Dictionary(grouping:m.past) { Calendar.current.startOfDay(for:Date(timeIntervalSince1970:$0.placed)) }
        ScrollView {
            LazyVStack(alignment:.leading,spacing:12) {
                Title(title:"Past orders",detail:"Finished, declined and cancelled orders, newest first.")
                if list.isEmpty {
                    if m.loaded { Notice(art:"orders-empty",title:"No past orders yet",detail:"Orders move here once they’re handed over or declined.") }
                    else if m.offline { Notice(art:"no-connection",title:"No connection",detail:"Past orders will show when you’re back online.") }
                    else { Text("Getting your orders…").foregroundStyle(Color.muted) }
                }
                ForEach(list.keys.sorted(by:>),id:\.self) { d in
                    Text(name(d)).font(.title3.bold()).padding(.top,8).accessibilityAddTraits(.isHeader)
                    ForEach(list[d] ?? []) { t in
                        Slip(t:t) { Text(Date(timeIntervalSince1970:t.placed),format:.dateTime.hour().minute()).foregroundStyle(Color.muted) } content: {
                            if t.status == "Completed" { Text("✓ Completed  ·  "+rm(t.total)).bold().foregroundStyle(Color.pandan) }
                            else { Text(t.reason.map { "✕ Declined  ·  "+$0 } ?? "✕ Cancelled").bold().foregroundStyle(Color.sambal) }
                            if let rider = t.riderName { Text("Delivered by "+rider).foregroundStyle(Color.muted) }
                            if let stars = t.rating, stars > 0 { Text("★ \(stars) from the customer").accessibilityLabel("\(stars) out of 5 stars from the customer") }
                        }
                    }
                }
            }.padding(18)
        }
        .safeAreaInset(edge:.bottom,spacing:0) {
            Quiet(label:"Back to menu",tap:back).padding(.horizontal,18).padding(.vertical,12).background(Color.surface)
        }
    }
}
private struct Sales: View {
    @ObservedObject var m: Store
    let back: () -> Void
    @State private var grown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    private func orders(_ n: Int) -> String { n == 1 ? "1 order" : "\(n) orders" }
    var body: some View {
        Page {
            Title(title:"Sales",detail:"What customers paid for completed orders, including delivery.")
            if let week = m.sales, let today = week.last {
                VStack(alignment:.leading,spacing:4) {
                    Text("Today").font(.title3.bold())
                    Text(rm(today.total)).font(.system(.largeTitle,weight:.heavy)).contentTransition(.numericText())
                    Text(orders(today.orders)).foregroundStyle(Color.muted)
                }.frame(maxWidth:.infinity,alignment:.leading).accessibilityElement(children:.combine).panel()
                if week.allSatisfy({ $0.orders == 0 }) {
                    Notice(art:"sales-empty",title:"No sales yet this week",detail:"An order counts once it’s handed over.")
                } else { chart(week) }
            } else if m.offline {
                Notice(art:"no-connection",title:"No connection",detail:"Your sales will show when you’re back online.")
            } else { Text("Adding up your sales…").foregroundStyle(Color.muted) }
        } controls: { Quiet(label:"Back to menu",tap:back) }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:m.sales)
        // A finished order leaves the board, so count again then, and each minute so the day can change.
        .task(id:m.tickets) {
            while !Task.isCancelled { await m.count(); try? await Task.sleep(for:.seconds(60)) }
        }
    }
    private func chart(_ week: [Day]) -> some View {
        let most = max(week.map(\.total).max() ?? 1,1)
        return VStack(alignment:.leading,spacing:14) {
            VStack(alignment:.leading,spacing:4) {
                Text("This week").font(.title3.bold())
                Text(rm(week.map(\.total).reduce(0,+))+"  ·  "+orders(week.map(\.orders).reduce(0,+)))
            }.accessibilityElement(children:.combine)
            ForEach(Array(week.enumerated()),id:\.offset) { n,day in
                let today = n == week.count-1
                let name = Text(today ? days[n]+", today" : days[n]).fontWeight(today ? .bold : .regular)
                let sold = Text(day.orders == 0 ? "No orders" : rm(day.total)+"  ·  "+orders(day.orders)).foregroundStyle(day.orders == 0 ? Color.muted : Color.ink)
                VStack(alignment:.leading,spacing:6) {
                    // The amount drops to a second line when the text is large.
                    ViewThatFits(in:.horizontal) {
                        HStack { name; Spacer(); sold }
                        VStack(alignment:.leading) { name; sold }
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
/// The photo just chosen, else the one in use.
private struct Chosen: View {
    let new: Data?, old: String?
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        ZStack {
            Color.cream
            if let photo = new.flatMap({ NativeImage(data:$0) }) {
                GeometryReader { g in
                    #if os(macOS)
                    let image = Image(nsImage:photo)
                    #else
                    let image = Image(uiImage:photo)
                    #endif
                    image.resizable().scaledToFill().frame(width:g.size.width,height:g.size.height).clipped()
                }.transition(calm ? .opacity : .scale(scale:0.9).combined(with:.opacity))
            } else if let old { Photo(id:old) }
            else { Art(name:"menu-empty").padding(12) }
        }.frame(height:200).clipShape(RoundedRectangle(cornerRadius:20)).accessibilityHidden(true)
    }
}
/// The big photo customers see. A new one is shown here first, and only goes out when the shop says so.
private struct Cover: View {
    @ObservedObject var m: Store
    @State private var pick: PhotosPickerItem?
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            VStack(alignment:.leading,spacing:4) {
                Text("Shop photo").font(.title3.bold()).accessibilityAddTraits(.isHeader)
                Text(m.cover == nil ? "The big picture on the home screen and your page." : "Customers don’t see this one yet.").foregroundStyle(Color.muted)
            }
            Chosen(new:m.cover,old:m.shop?.art)
            if let new = m.cover {
                Big(label:m.busy ? "Saving…" : "Use this photo",enabled:!m.busy) { m.cover(new) }
                Quiet(label:"Cancel") { m.cover = nil }
            } else {
                PhotosPicker(selection:$pick,matching:.images) {
                    Text("Change photo").fontWeight(.semibold).frame(maxWidth:.infinity,minHeight:52)
                        .overlay { Capsule().stroke(Color.muted,lineWidth:1) }.contentShape(Rectangle())
                }.buttonStyle(Press())
                if m.saved == "cover" { Text("✓ Saved").bold().foregroundStyle(Color.pandan).transition(calm ? .opacity : .scale.combined(with:.opacity)) }
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:m.cover)
        .animation(calm ? .easeOut(duration:0.2) : Motion.pop,value:m.saved)
        .task(id:pick) {
            guard let chosen = pick else { return }
            await m.choose(try? await chosen.loadTransferable(type:Data.self)) { m.cover = $0 }
            pick = nil // So the same photo can be chosen again.
        }
    }
}
private struct Hours: View {
    @ObservedObject var m: Store
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let hours = m.shop?.hours
        VStack(alignment:.leading,spacing:8) {
            Text("Opening hours").font(.title3.bold()).accessibilityAddTraits(.isHeader)
            if let hours {
                ForEach(Array(zip(days,hours)),id:\.0) { name,day in
                    HStack { Text(name); Spacer(); Text(span(day)).foregroundStyle(day == nil ? Color.muted : Color.ink) }.accessibilityElement(children:.combine)
                }
            } else { Text("Not set. Customers can order whenever your shop isn’t paused.").foregroundStyle(Color.muted) }
            Quiet(label:hours == nil ? "Set hours" : "Change hours") { m.hours = hours ?? Array(repeating:["10:00","22:00"],count:7) }.padding(.top,4)
            HStack(spacing:12) {
                if hours != nil {
                    Button { m.hours(nil) } label: { Text("Clear hours").foregroundStyle(Color.sambal).frame(minHeight:48).contentShape(Rectangle()) }.disabled(m.busy)
                }
                if m.saved == "hours" { Text("✓ Saved").bold().foregroundStyle(Color.pandan).transition(calm ? .opacity : .scale.combined(with:.opacity)) }
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .animation(calm ? .easeOut(duration:0.2) : Motion.pop,value:m.saved)
    }
}
private struct Week: View {
    @ObservedObject var m: Store
    /// The time as a date, which is what the picker works with.
    private func time(_ n: Int,_ k: Int) -> Binding<Date> {
        .init(get:{
            let t = m.hours?[n]?[k] ?? "00:00"
            return Calendar.current.date(bySettingHour:Int(t.prefix(2)) ?? 0,minute:Int(t.suffix(2)) ?? 0,second:0,of:Date()) ?? Date()
        },set:{
            let c = Calendar.current.dateComponents([.hour,.minute],from:$0)
            m.hours?[n]?[k] = String(format:"%02d:%02d",c.hour ?? 0,c.minute ?? 0)
        })
    }
    var body: some View {
        let hours = m.hours ?? []
        Page {
            Title(title:"Opening hours",detail:"Customers can only order in these hours. Pause still closes your shop at any time.")
            ForEach(Array(hours.enumerated()),id:\.offset) { n,day in
                VStack(alignment:.leading,spacing:10) {
                    Toggle(isOn:.init(get:{ day != nil },set:{ m.hours?[n] = $0 ? ["10:00","22:00"] : nil })) {
                        Text(days[n]).font(.title3.bold()).frame(maxWidth:.infinity,alignment:.leading)
                    }.toggleStyle(.switch).tint(Color.pandan).frame(minHeight:48)
                    if let day {
                        DatePicker("Opens",selection:time(n,0),displayedComponents:.hourAndMinute)
                        DatePicker("Closes",selection:time(n,1),displayedComponents:.hourAndMinute)
                        if day[1] <= day[0] { Text(day[0] == day[1] ? "Open 24 hours" : "Closes the next day").foregroundStyle(Color.muted) }
                        if n == 0 {
                            Button { m.hours = Array(repeating:day,count:7) } label: { Text("Copy Monday to every day").bold().underline().frame(minHeight:48).contentShape(Rectangle()) }
                        }
                    } else { Text("Closed").foregroundStyle(Color.muted) }
                }.panel()
            }
        } controls: {
            Big(label:m.busy ? "Saving…" : "Save",enabled:!m.busy && hours.contains { $0 != nil }) { m.hours(hours) }
            Quiet(label:"Cancel") { m.hours = nil }
        }
    }
}
/// The shop's halal certificate, and where checking it has got to.
private struct Halal: View {
    @ObservedObject var m: Store
    @State private var edit = false
    @State private var ask = false
    // Kept after sending, so a refused number can be corrected.
    @State private var number = ""
    @State private var until = Date()
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let old = m.shop?.halal, claim = m.shop?.claim
        VStack(alignment:.leading,spacing:8) {
            Text("Halal certificate").font(.title3.bold()).accessibilityAddTraits(.isHeader)
            if let old {
                let ended = old.until < Date().formatted(Certificate.plain)
                Text(ended ? "Expired on \(old.day)" : "✓ Halal certified until \(old.day)").bold().foregroundStyle(ended ? Color.sambal : Color.pandan)
                Text(old.number).foregroundStyle(Color.muted)
            }
            if let claim {
                let no = claim.refused == true
                Text(no ? "We couldn’t confirm this one. Check the details and send it again." : "Being checked by Foodify").bold().foregroundStyle(no ? Color.sambal : Color.ink)
                Text("\(claim.number) · until \(claim.day)").foregroundStyle(Color.muted)
            }
            if old == nil && claim == nil {
                Text("In Malaysia, only certified restaurants can be called halal. Customers see it once we’ve checked your certificate.").foregroundStyle(Color.muted)
            }
            Quiet(label:claim != nil ? "Change details" : old != nil ? "Renew" : "Add certificate") {
                if let claim { number = claim.number; until = (try? Date(claim.until,strategy:Certificate.plain)) ?? until }
                edit = true
            }.padding(.top,4)
            HStack(spacing:12) {
                if old != nil || claim != nil {
                    Button { ask = true } label: { Text("Remove").foregroundStyle(Color.sambal).frame(minHeight:48).contentShape(Rectangle()) }.disabled(m.busy)
                }
                if m.saved == "halal" { Text("✓ Saved").bold().foregroundStyle(Color.pandan).transition(calm ? .opacity : .scale.combined(with:.opacity)) }
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .animation(calm ? .easeOut(duration:0.2) : Motion.pop,value:m.saved)
        .sheet(isPresented:$edit) { HalalForm(number:$number,until:$until) { m.halal(.init(number:number,until:until.formatted(Certificate.plain))) } }
        .alert("Remove your halal certificate?",isPresented:$ask) {
            Button("Remove",role:.destructive) { m.halal(nil) }
            Button("Keep it",role:.cancel) {}
        } message: { Text("Customers stop seeing your shop as halal certified. To show it again, you’ll need another check.") }
    }
}
struct HalalForm: View {
    @Binding var number: String
    @Binding var until: Date
    let send: () -> Void
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Title(title:"Halal certificate",detail:"Copy these from your JAKIM or state certificate.")
            TextField("Certificate number",text:$number).autocorrectionDisabled()
            #if os(iOS)
                .textInputAutocapitalization(.characters)
            #endif
                .modifier(Entry())
            DatePicker("Expiry date",selection:$until,in:Date()...Date().addingTimeInterval(3*365*86400),displayedComponents:.date).bold()
        } controls: {
            // Today is only the starting value, so sending needs a later date.
            let ready = number.trimmingCharacters(in:.whitespaces).count > 2 && !Calendar.current.isDateInToday(until)
            Big(label:"Send to check",enabled:ready) { send(); dismiss() }
            Quiet(label:"Cancel") { dismiss() }
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .presentationDetents([.medium,.large])
    }
}
private struct Item: View {
    @ObservedObject var m: Store
    let d: Dish
    @State private var edit = false
    @State private var ask = false
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let sold = d.sold == true
        VStack(alignment:.leading,spacing:12) {
            HStack(spacing:12) {
                Photo(id:d.art).frame(width:72,height:64).clipShape(RoundedRectangle(cornerRadius:15))
                VStack(alignment:.leading,spacing:3) {
                    Text(d.name).font(.title3.bold())
                    Text(rm(d.price))
                    if d.custom { Text([some(d.sizes,"size"),some(d.extras,"extra")].compactMap { $0 }.joined(separator:" · ")).foregroundStyle(Color.muted) }
                }
            }.opacity(sold ? 0.45 : 1)
            Toggle(isOn:.init(get:{ !sold },set:{ m.sold(d,!$0) })) {
                Text(sold ? "Sold out" : "Available").bold().foregroundStyle(sold ? Color.sambal : Color.pandan)
                    .frame(maxWidth:.infinity,alignment:.leading)
            }.toggleStyle(.switch).tint(Color.pandan).frame(minHeight:48).disabled(m.busy)
            Toggle(isOn:.init(get:{ d.veg == true },set:{ m.veg(d,$0) })) {
                VStack(alignment:.leading) {
                    Text("Vegetarian").bold()
                    Text("No meat, poultry or seafood").font(.subheadline).foregroundStyle(Color.muted)
                }.frame(maxWidth:.infinity,alignment:.leading)
            }.toggleStyle(.switch).tint(Color.pandan).frame(minHeight:48).disabled(m.busy)
            HStack(spacing:12) {
                Quiet(label:"Edit details") { m.draft = Draft(d) }
                Quiet(label:"Change price") { edit = true }
            }
            Quiet(label:"Sizes & extras") { m.options = Options(d) }
            HStack(spacing:12) {
                Button { ask = true } label: { Text("Remove").foregroundStyle(Color.sambal).frame(minHeight:48).contentShape(Rectangle()) }.disabled(m.busy)
                if m.saved == d.id { Text("✓ Saved").bold().foregroundStyle(Color.pandan).transition(calm ? .opacity : .scale.combined(with:.opacity)) }
            }
        }
        .frame(maxWidth:.infinity,alignment:.leading).panel()
        .animation(calm ? .easeOut(duration:0.2) : Motion.pop,value:m.saved)
        .animation(Motion.settle,value:sold)
        .sheet(isPresented:$edit) { Price(d:d) { m.price(d,$0) } }
        .alert("Remove \(d.name)?",isPresented:$ask) {
            Button("Remove",role:.destructive) { m.remove(d) }
            Button("Keep it",role:.cancel) {}
        } message: { Text("It leaves your menu for good, with its photo. Orders you already have keep it. If it’s only run out, mark it sold out.") }
    }
}
private func some(_ list: [Choice]?,_ word: String) -> String? {
    guard let n = list?.count, n > 0 else { return nil }
    return "\(n) \(word)"+(n == 1 ? "" : "s")
}
private struct Choices: View {
    @ObservedObject var m: Store
    let d: Dish
    /// Reads and writes the open form, which is gone once it is saved.
    private func rows(_ key: WritableKeyPath<Options,[Options.Row]>) -> Binding<[Options.Row]> {
        .init(get:{ m.options?[keyPath:key] ?? [] },set:{ m.options?[keyPath:key] = $0 })
    }
    var body: some View {
        Page {
            Title(title:d.name,detail:"The dish is \(rm(d.price)). Each size or extra can add to that.")
            list("Sizes","Customers must pick one","Add a size",rows(\.sizes),6,true)
            list("Extras","Customers can pick any","Add an extra",rows(\.extras),20,false)
        } controls: {
            let all = (m.options?.sizes ?? []) + (m.options?.extras ?? [])
            Big(label:m.busy ? "Saving…" : "Save",enabled:!m.busy && !all.contains { $0.choice.name.trimmingCharacters(in:.whitespaces).isEmpty }) {
                if let o = m.options { m.options(o) }
            }
            Quiet(label:"Cancel") { m.options = nil }
        }
    }
    @ViewBuilder private func list(_ title: String,_ rule: String,_ more: String,_ rows: Binding<[Options.Row]>,_ most: Int,_ size: Bool) -> some View {
        VStack(alignment:.leading,spacing:2) {
            Text(title).font(.title2.bold())
            Text(rule).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine).accessibilityAddTraits(.isHeader)
        ForEach(rows) { $row in
            VStack(alignment:.leading,spacing:10) {
                TextField("Name",text:$row.choice.name).modifier(Entry())
                Text("Adds, for example 250 for RM 2.50").font(.subheadline).foregroundStyle(Color.muted)
                Sen(label:"Adds to the price",sen:$row.choice.price)
                HStack {
                    Text(size ? "Customers pay "+rm(d.price+row.choice.price) : row.choice.price == 0 ? "Free" : "").foregroundStyle(Color.muted)
                    Spacer()
                    Button { rows.wrappedValue.removeAll { $0.id == row.id } } label: {
                        Text("Remove").foregroundStyle(Color.sambal).frame(minHeight:48).contentShape(Rectangle())
                    }
                }
            }.panel()
        }
        if rows.wrappedValue.count < most { Quiet(label:more) { rows.wrappedValue.append(.init()) } }
    }
}
private struct NewDish: View {
    @ObservedObject var m: Store
    @State private var pick: PhotosPickerItem?
    @Environment(\.accessibilityReduceMotion) private var calm
    /// Reads and writes the draft, which is gone once the dish is saved.
    private func part<T>(_ key: WritableKeyPath<Draft,T>,_ none: T) -> Binding<T> {
        .init(get:{ m.draft?[keyPath:key] ?? none },set:{ m.draft?[keyPath:key] = $0 })
    }
    var body: some View {
        let photo = m.draft?.photo, old = m.draft?.old
        Page {
            Text(old == nil ? "New dish" : "Edit dish").font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
            PhotosPicker(selection:$pick,matching:.images) {
                VStack(spacing:12) {
                    Chosen(new:photo,old:old?.art)
                    Text(photo == nil && old == nil ? "Choose a photo" : "Change photo").fontWeight(.semibold).frame(maxWidth:.infinity,minHeight:52)
                        .overlay { Capsule().stroke(Color.muted,lineWidth:1) }
                }.contentShape(Rectangle())
            }.buttonStyle(Press())
            Group {
                TextField("Name",text:part(\.name,""))
                TextField("Description (optional)",text:part(\.detail,""),axis:.vertical)
            }.modifier(Entry())
            if old == nil {
                Text("Price, for example 1250 for RM 12.50").foregroundStyle(Color.muted)
                Sen(label:"Price",sen:part(\.sen,0))
            }
        } controls: {
            let d = m.draft
            if let d, let old = d.old {
                Big(label:m.busy ? "Saving…" : "Save",enabled:!m.busy && !d.name.trimmingCharacters(in:.whitespaces).isEmpty
                    && (d.photo != nil || d.name != old.name || d.detail != old.detail)) { m.edit(d) }
            } else { Big(label:m.busy ? "Adding…" : "Add to menu",enabled:!m.busy && d?.photo != nil && d?.name.isEmpty == false && (d?.sen ?? 0) > 0) { if let d { m.add(d) } } }
            Quiet(label:"Cancel") { m.draft = nil }
        }
        .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:m.draft?.photo)
        .task(id:pick) { if let pick { await m.choose(try? await pick.loadTransferable(type:Data.self)) { m.draft?.photo = $0 } } }
    }
}
/// Digits fill in from the right, as on a card machine, so there is no decimal point to get wrong.
private struct Sen: View {
    let label: String
    @Binding var sen: Int
    @State private var typed: String
    init(label: String,sen: Binding<Int>) { self.label = label; _sen = sen; _typed = State(initialValue:rm(sen.wrappedValue)) }
    var body: some View {
        TextField(label,text:$typed).font(.system(size:34,weight:.bold)).monospacedDigit().multilineTextAlignment(.center)
        #if os(iOS)
            .keyboardType(.numberPad)
        #endif
            .modifier(Entry()).accessibilityLabel(label)
            .onChange(of:typed) { _,text in
                if let n = Int(text.filter { ("0"..."9").contains($0) }), n <= 100000 { sen = n }
                typed = rm(sen)
            }
    }
}
private struct Price: View {
    let d: Dish
    let save: (Int) -> Void
    @State private var sen = 0
    @FocusState private var focus: Bool
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Title(title:d.name,detail:"Now \(rm(d.price)). Type the new price, for example 1250 for RM 12.50.")
            Sen(label:"New price",sen:$sen).focused($focus)
        } controls: {
            Big(label:sen > 0 ? "Save "+rm(sen) : "Save",enabled:sen > 0 && sen != d.price) { save(sen); dismiss() }
            Quiet(label:"Cancel") { dismiss() }
        }
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
        .presentationDetents([.medium,.large]).onAppear { focus = true }
    }
}

/// One stage of the kitchen.
private struct Lane: View {
    @ObservedObject var m: Store
    let stage: Int
    let list: [Ticket]
    /// Set where all stages are on screen, so a ticket travels to its next one.
    let kitchen: Namespace.ID?
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        ScrollView {
            VStack(spacing:12) {
                if list.isEmpty { if m.loaded { empty.padding(8).transition(.opacity) } }
                else if stage == 1 {
                    Art(name:"shop-kitchen").overlay { Steam() }.frame(maxWidth:.infinity).frame(height:150).transition(.opacity)
                }
                ForEach(list) { t in
                    Group {
                        switch stage {
                        case 0: Fresh(m:m,t:t)
                        case 1: Cooking(m:m,t:t)
                        default: Ready(m:m,t:t)
                        }
                    }
                    .modifier(Travel(id:t.id,kitchen:calm ? nil : kitchen))
                    .transition(calm ? .opacity : .asymmetric(insertion:.move(edge:.top).combined(with:.opacity),removal:.move(edge:.trailing).combined(with:.opacity)))
                }
            }.padding(.horizontal,10).padding(.top,8).padding(.bottom,24)
        }
    }
    @ViewBuilder private var empty: some View {
        let closed = m.shop?.away != nil, shut = m.shop?.closed == true ? nil : m.shop?.shut
        switch stage {
        case 1: Notice(art:"shop-kitchen",title:"Nothing cooking",detail:"Orders you accept appear here.")
        case 2: Notice(art:"rider-pickup",title:"Nothing to hand over",detail:"Packed orders wait here to be collected.")
        default:
            VStack(spacing:12) {
                Drift { Art(name:closed ? "shop-closed" : "shop-open") }.frame(height:230)
                Text(shut != nil ? "Closed now" : closed ? "Orders are paused" : "Open and waiting").font(.title3.bold())
                Text(shut.map { $0+". Change your hours in Menu." } ?? (closed ? "Customers can’t order until you open." : "New orders ring here. Keep Foodify open on this screen."))
                    .foregroundStyle(Color.muted)
                Button("Sign out") { m.signOut() }.foregroundStyle(Color.muted).frame(minHeight:48).disabled(m.busy)
            }.multilineTextAlignment(.center).frame(maxWidth:.infinity)
        }
    }
}
private struct Travel: ViewModifier {
    let id: String
    let kitchen: Namespace.ID?
    func body(content: Self.Content) -> some View {
        if let kitchen { content.matchedGeometryEffect(id:id,in:kitchen) } else { content }
    }
}

private struct Slip<S: View, V: View>: View {
    let t: Ticket
    @ViewBuilder let side: S
    @ViewBuilder let content: V
    var body: some View {
        VStack(alignment:.leading,spacing:10) {
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:2) {
                    Text(t.number).font(.title3.weight(.heavy))
                    Text((t.pickup ? "Pickup" : "Delivery")+" · "+t.name).foregroundStyle(Color.muted)
                }
                Spacer(minLength:0)
                side
            }
            if let lines = t.lines {
                ForEach(Array(lines.enumerated()),id:\.offset) { _,l in
                    VStack(alignment:.leading,spacing:2) {
                        Text("\(l.qty) × \(l.name)").font(.title3.weight(.semibold))
                        Group {
                            ForEach(l.chosen,id:\.self) { Text("+ "+$0) }
                            if !l.note.isEmpty { Text("“\(l.note)”").bold().foregroundStyle(Color.sambal) }
                        }.font(.body).padding(.leading,28)
                    }
                }
            } else {
                // Orders from before sizes and extras have no lines.
                ForEach(t.summary.split(separator:#/, (?=\d+ × )/#),id:\.self) { Text($0).font(.title3.weight(.semibold)) }
            }
            if !t.note.isEmpty {
                Text("Note: "+t.note).bold().padding(12).frame(maxWidth:.infinity,alignment:.leading)
                    .overlay { RoundedRectangle(cornerRadius:20).stroke(Color.sambal,lineWidth:1.5) }
            }
            content
        }.frame(maxWidth:.infinity,alignment:.leading).panel()
    }
}
private struct Fresh: View {
    @ObservedObject var m: Store
    let t: Ticket
    @State private var mins: Int
    @State private var ask = false
    init(m: Store,t: Ticket) { self.m = m; self.t = t; _mins = State(initialValue:m.usual) }
    var body: some View {
        Slip(t:t) {
            TimelineView(.periodic(from:.now,by:1)) { now in
                let s = max(0,Int(now.date.timeIntervalSince1970-t.placed))
                Text("Waiting \(s/60):"+String(format:"%02d",s%60)).bold().monospacedDigit().foregroundStyle(Color.sambal)
            }
        } content: {
            Text(rm(t.total)+" in cash").foregroundStyle(Color.muted)
            Text("Minutes until ready").bold().padding(.top,4)
            // Wraps to a second row when the text is large.
            LazyVGrid(columns:[GridItem(.adaptive(minimum:50),spacing:8)],alignment:.leading,spacing:8) {
                ForEach([10,15,20,30,45],id:\.self) { n in
                    Button { mins = n } label: {
                        Text("\(n)").font(.headline).lineLimit(1).minimumScaleFactor(0.7).foregroundStyle(mins == n ? Color.onMango : Color.ink)
                            .frame(maxWidth:.infinity,minHeight:48)
                            .background(mins == n ? Color.mango : Color.surface,in:Capsule())
                            .overlay { Capsule().stroke(Color.muted,lineWidth:mins == n ? 0 : 1) }.contentShape(Capsule())
                    }.buttonStyle(Press()).accessibilityLabel("\(n) minutes").accessibilityAddTraits(mins == n ? .isSelected : [])
                }
            }
            Big(label:"Accept",enabled:!m.busy) { m.accept(t,mins) }
            Button { ask = true } label: {
                Text("Decline").foregroundStyle(Color.sambal).frame(maxWidth:.infinity,minHeight:48).contentShape(Rectangle())
            }.disabled(m.busy)
        }
        .confirmationDialog("Decline \(t.number)?",isPresented:$ask,titleVisibility:.visible) {
            ForEach(["Too busy right now","Something is sold out","Closing soon"],id:\.self) { why in
                Button(why,role:.destructive) { m.decline(t,why) }
            }
            Button("Keep order",role:.cancel) {}
        } message: { Text("The customer sees the reason you choose.") }
    }
}
private struct Cooking: View {
    @ObservedObject var m: Store
    let t: Ticket
    var body: some View {
        Slip(t:t) {
            if let due = t.due {
                TimelineView(.periodic(from:.now,by:1)) { now in
                    Ring(left:Int(due-now.date.timeIntervalSince1970),whole:max(1,t.mins ?? 15)*60)
                }
            }
        } content: {
            if let rider = t.riderName { Text(rider+" is coming to collect.").bold().foregroundStyle(Color.pandan) }
            Big(label:"Packed and ready",enabled:!m.busy) { m.advance(t,"Ready") }
        }
    }
}
/// Fills as the prep time runs out, then counts how late the order is.
private struct Ring: View {
    let left, whole: Int
    var body: some View {
        let late = left < 0
        let minutes = late ? -left/60 : (left+59)/60
        ZStack {
            Circle().stroke(Color.line,lineWidth:7)
            Circle().trim(from:0,to:min(1,max(0,1-Double(left)/Double(whole)))).rotation(.degrees(-90))
                .stroke(late ? Color.sambal : Color.mango,style:.init(lineWidth:7,lineCap:.round)).animation(.linear(duration:1),value:left)
            VStack(spacing:0) {
                Text("\(minutes)").font(.system(size:19,weight:.heavy))
                Text(late ? "late" : "min").font(.system(size:12))
            }.foregroundStyle(late ? Color.sambal : Color.ink)
        }
        .padding(3.5).frame(width:68,height:68)
        .accessibilityElement(children:.ignore).accessibilityLabel(late ? "\(minutes) minutes late" : "\(minutes) minutes left")
    }
}
private struct Ready: View {
    @ObservedObject var m: Store
    let t: Ticket
    @State private var ask = false
    @Environment(\.openURL) private var open
    var body: some View {
        Slip(t:t) {} content: {
            if t.pickup {
                Text("Check the order number on the customer’s phone.")
                Big(label:"Collected · take "+rm(t.total),enabled:!m.busy) { m.advance(t,"Completed") }
            } else if t.status == "On the way" {
                Text("You’re delivering this one").bold().foregroundStyle(Color.pandan)
                Text(t.address)
                Quiet(label:"Call "+t.name) { open(URL(string:"tel:"+t.phone)!) { if !$0 { m.error="This device can’t make calls." } } }
                Big(label:"Delivered · take "+rm(t.total),enabled:!m.busy) { m.advance(t,"Completed") }
            } else if let code = t.code {
                Text("Give this code to "+(t.riderName ?? "the rider")).bold()
                Code(code:code).id(code)
            } else {
                Text("Waiting for a rider").bold().foregroundStyle(Color.muted)
                Quiet(label:"Deliver it yourself") { ask = true }
            }
        }
        .alert("Deliver \(t.number) yourself?",isPresented:$ask) {
            Button("Deliver it") { m.advance(t,"On the way") }
            Button("Wait for a rider",role:.cancel) {}
        } message: { Text("Riders will no longer be offered this order.") }
    }
}
/// Flips in when a rider takes the order.
private struct Code: View {
    let code: String
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        Text(code).font(.system(size:44,weight:.heavy)).monospacedDigit().tracking(12).foregroundStyle(Color.onMango)
            .frame(maxWidth:.infinity).padding(12).background(Color.mango,in:RoundedRectangle(cornerRadius:20))
            .rotation3DEffect(.degrees(shown || calm ? 0 : -90),axis:(1,0,0))
            .onAppear { withAnimation(Motion.pop) { shown = true } }
            .accessibilityLabel("Pickup code "+code.map(String.init).joined(separator:" "))
    }
}
