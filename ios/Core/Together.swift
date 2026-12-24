import SwiftUI
import MapKit
import ImageIO

/// Someone else on an order: buyer, staff or rider. The phone is empty once the order ends.
struct Person: Identifiable, Equatable {
    let who, name, phone: String
    var id: String { who }
}
struct Said: Codable, Identifiable, Equatable { let id, who, text: String; let at: Double }

private extension API {
    /// Runs one request and gives back what went wrong, or nil.
    func attempt(_ path: String,_ fields: [String:Any]) async -> String? {
        do { _ = try await send(path,try JSONSerialization.data(withJSONObject:fields)); return nil }
        catch let no as Rejected { return no.error }
        catch { return "Couldn’t reach Foodify. Check your signal and try again." }
    }
}

/// Chat and calls while an order is live, then stars. Reports work at any time.
struct Together: View {
    let api: API
    let id, me, status: String
    let people: [Person]
    let rated: [String:Int]
    let messages: Int
    @State private var chat = false
    @State private var report = false
    @State private var read = 0
    @State private var given: [String:Int] = [:]
    @State private var problem: String?
    @Environment(\.openURL) private var open
    private var live: Bool { status != "Completed" && status != "Cancelled" }
    var body: some View {
        VStack(alignment:.leading,spacing:10) {
            if live {
                Quiet(label:messages > read ? "Chat · \(messages-read) new" : "Chat") { chat = true }
                ForEach(people.filter { !$0.phone.isEmpty }) { p in
                    Quiet(label:"Call "+p.name) {
                        guard let url = URL(string:"tel:"+p.phone) else { return }
                        open(url) { if !$0 { problem = "This device can’t make calls." } }
                    }
                }
            }
            if status == "Completed" {
                ForEach(people) { p in
                    VStack(alignment:.leading,spacing:2) {
                        Text("Rate "+p.name).bold()
                        HStack { ForEach(1...5,id:\.self) { n in
                            Button(n <= stars(p) ? "★" : "☆") { rate(p,n) }
                                .font(.title).foregroundStyle(Color.sambal).buttonStyle(Press()).frame(minWidth:44,minHeight:44)
                                .accessibilityLabel("\(n) stars for \(p.name)").accessibilityAddTraits(n == stars(p) ? .isSelected : [])
                        } }
                    }
                }
            }
            if let problem { Text(problem).bold().foregroundStyle(Color.sambal) }
            Button("Report a problem") { report = true }.foregroundStyle(Color.muted).frame(minHeight:48)
        }
        .frame(maxWidth:.infinity,alignment:.leading)
        .onChange(of:live) { _,on in if !on { chat = false } }
        .onChange(of:[chat ? 1 : 0,messages]) { if chat { read = messages } }
        .sheet(isPresented:$chat) { Chat(api:api,id:id,me:me,people:people) }
        .sheet(isPresented:$report) { Report(api:api,id:id,people:people) }
    }
    private func stars(_ p: Person) -> Int { given[p.who] ?? rated[p.who] ?? 0 }
    private func rate(_ p: Person,_ n: Int) {
        given[p.who] = n
        Task {
            problem = await api.attempt("rate",["id":id,"who":p.who,"stars":n])
            if problem != nil { given[p.who] = nil }
        }
    }
}

private struct Chat: View {
    let api: API
    let id, me: String
    let people: [Person]
    @State private var said: [Said]?
    @State private var text = ""
    /// Kept until it is sent, so trying again cannot send it twice.
    @State private var message = UUID().uuidString
    @State private var busy = false
    @State private var problem: String?
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            HStack {
                Text("Chat").font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                Spacer()
                Button("Close") { dismiss() }.frame(minHeight:44)
            }
            Text("Everyone on this order sees these messages. The chat closes when the order ends.").foregroundStyle(Color.muted)
            ScrollView {
                VStack(spacing:8) {
                    if said?.isEmpty == true { Text("No messages yet.").foregroundStyle(Color.muted) }
                    ForEach(said ?? []) { bubble($0) }
                }.frame(maxWidth:.infinity)
            }.defaultScrollAnchor(.bottom)
            if let problem { Text(problem).bold().foregroundStyle(Color.sambal) }
            HStack(spacing:8) {
                TextField("Message",text:$text,axis:.vertical).lineLimit(1...4).modifier(Entry())
                    .onChange(of:text) { if text.count > 500 { text = String(text.prefix(500)) } }
                Button("Send",action:post).bold().foregroundStyle(Color.onMango).padding(.horizontal,18).frame(minHeight:52)
                    .background(Color.mango,in:Capsule()).buttonStyle(Press()).disabled(blank || busy).opacity(blank || busy ? 0.45 : 1)
            }
        }
        .padding(18).frame(minWidth:320,minHeight:420).foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain)
        .task {
            var seen = ""
            while !Task.isCancelled {
                do {
                    let next = try await api.send("chat/"+id,seen:seen)
                    said = try JSONDecoder().decode([Said].self,from:next.data); seen = next.tag
                    try await Task.sleep(for:.milliseconds(300))
                } catch {
                    if said == nil { problem = (error as? Rejected)?.error ?? "No connection. Trying again…" }
                    try? await Task.sleep(for:.seconds(4))
                }
            }
        }
    }
    private var blank: Bool { text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty }
    private func post() {
        busy = true
        Task {
            problem = await api.attempt("chat",["id":id,"message":message,"text":text])
            if problem == nil { text = ""; message = UUID().uuidString }
            busy = false
        }
    }
    private func bubble(_ s: Said) -> some View {
        let mine = s.who == me
        return VStack(alignment:.leading,spacing:2) {
            Text((mine ? "You" : people.first { $0.who == s.who }?.name ?? "Earlier rider")+" · "+clock(s.at)).font(.caption.bold())
            Text(s.text)
        }
        .foregroundStyle(mine ? Color.onMango : Color.ink).padding(.horizontal,14).padding(.vertical,10)
        .background(mine ? Color.mango : Color.cream,in:RoundedRectangle(cornerRadius:18))
        .frame(maxWidth:300,alignment:mine ? .trailing : .leading).frame(maxWidth:.infinity,alignment:mine ? .trailing : .leading)
        .accessibilityElement(children:.combine)
    }
}

private struct Report: View {
    let api: API
    let id: String
    let people: [Person]
    @State private var who = ""
    @State private var text = ""
    @State private var busy = false
    @State private var sent = false
    @State private var problem: String?
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        VStack(alignment:.leading,spacing:14) {
            Title(title:sent ? "Report sent" : "Report a problem",
                  detail:sent ? "Foodify will look into it. In danger, call 999." : "Only Foodify sees this. In danger, call 999.")
            if !sent {
                Picker("Who is it about?",selection:$who) { ForEach(people) { Text($0.name).tag($0.who) } }.pickerStyle(.segmented)
                TextField("What happened?",text:$text,axis:.vertical).lineLimit(3...6).modifier(Entry())
                if let problem { Text(problem).bold().foregroundStyle(Color.sambal) }
                Big(label:"Send report",enabled:!busy && !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty) {
                    busy = true
                    Task {
                        problem = await api.attempt("report",["id":id,"who":who,"text":String(text.prefix(500))])
                        sent = problem == nil; busy = false
                    }
                }
            }
            Quiet(label:sent ? "Done" : "Cancel") { dismiss() }
            Spacer(minLength:0)
        }
        .padding(18).frame(minWidth:320).foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain)
        .onAppear { if who.isEmpty { who = people.first?.who ?? "" } }
        .presentationDetents([.medium,.large])
    }
}

func spot(_ at: [Double]?) -> CLLocationCoordinate2D? { at.flatMap { $0.count == 2 ? .init(latitude:$0[0],longitude:$0[1]) : nil } }
/// The shop, the customer's door and the rider, all in view.
struct RouteMap: View {
    let shop, home: [Double]?
    var rider: [Double]? = nil
    /// Shows this phone's own position, for the rider.
    var own = false
    @State private var camera = MapCameraPosition.automatic
    var body: some View {
        Map(position:$camera) {
            if let shop = spot(shop) { Marker("Shop",systemImage:"fork.knife",coordinate:shop).tint(Color.mango) }
            if let home = spot(home) { Marker("Customer",systemImage:"house.fill",coordinate:home).tint(Color.pandan) }
            if let rider = spot(rider) { Marker("Rider",systemImage:"bicycle",coordinate:rider).tint(Color.sambal) }
            if own { UserAnnotation() }
        }
        .mapStyle(.standard(pointsOfInterest:.excludingAll)).frame(height:240).clipShape(RoundedRectangle(cornerRadius:22))
        .accessibilityLabel("Map of this delivery")
    }
}

/// Small enough to load fast. Saving it again also drops the place the photo was taken.
func shrink(_ photo: Data) -> Data? {
    let size = [kCGImageSourceCreateThumbnailFromImageAlways:true,kCGImageSourceCreateThumbnailWithTransform:true,
                kCGImageSourceThumbnailMaxPixelSize:1000] as CFDictionary
    let out = NSMutableData()
    guard let source = CGImageSourceCreateWithData(photo as CFData,nil),
          let image = CGImageSourceCreateThumbnailAtIndex(source,0,size),
          let file = CGImageDestinationCreateWithData(out,"public.jpeg" as CFString,1,nil) else { return nil }
    CGImageDestinationAddImage(file,image,[kCGImageDestinationLossyCompressionQuality:0.8] as CFDictionary)
    return CGImageDestinationFinalize(file) ? out as Data : nil
}
