import SwiftUI
import ImageIO

/// A motorbike, as riders here use. Before iOS 18 the closest symbol is a scooter.
let bike = if #available(iOS 18.0,*) { "moped.fill" } else { "scooter" }

/// Someone else on an order: buyer, staff or rider. The phone is empty once the order ends.
struct Person: Identifiable, Equatable {
    let who, name, phone: String
    var walks = false
    var id: String { who }
    var role: String { who == "rider" ? walks ? "Delivers on foot" : "Rider" : who == "staff" ? "Restaurant" : "Customer" }
    var icon: String { who == "rider" ? walks ? "figure.walk" : bike : who == "staff" ? "storefront.fill" : "person.fill" }
}
struct Said: Codable, Identifiable, Equatable { let id, who, text: String; let at: Double }

private extension API {
    /// Runs one request and gives back what went wrong, or nil.
    func attempt(_ path: String,_ fields: [String:Any]) async -> String? {
        do { _ = try await send(path,try JSONSerialization.data(withJSONObject:fields)); return nil }
        catch { return error.words }
    }
}

/// Everyone else on an order: call or chat while it is live, then stars. Reports work at any time.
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
        VStack(alignment:.leading,spacing:16) {
            ForEach(people) { p in
                VStack(alignment:.leading,spacing:4) {
                    HStack(spacing:12) {
                        Image(systemName:p.icon).font(.system(size:18,weight:.semibold)).foregroundStyle(p.who == "rider" ? Color.onMango : .ink)
                            .frame(width:48,height:48).background(p.who == "rider" ? Color.mango : .fill,in:Circle()).accessibilityHidden(true)
                        VStack(alignment:.leading,spacing:0) {
                            Text(p.name).font(.strong)
                            Text(p.name == p.role ? "Name removed" : p.role).font(.small).foregroundStyle(Color.muted)
                        }.accessibilityElement(children:.combine)
                        Spacer(minLength:0)
                        if live && !p.phone.isEmpty {
                            Tool(icon:"phone.fill",label:"Call "+p.name) {
                                guard let url = URL(string:"tel:"+p.phone) else { return }
                                open(url) { if !$0 { problem = "This device can’t make calls." } }
                            }
                        }
                    }
                    if status == "Completed" { Stars(given:stars(p),label:{ "\($0) stars for \(p.name)" }) { rate(p,$0) } }
                }
            }
            // One chat for everyone on the order.
            if live { Quiet(label:messages > read ? "Chat · \(messages-read) new" : "Chat",icon:"bubble.left.fill") { chat = true } }
            if problem != nil { Problem(error:problem) }
            Item(icon:"flag",title:reporting(me)) { report = true }
        }
        .frame(maxWidth:.infinity,alignment:.leading)
        .onChange(of:live) { _,on in if !on { chat = false } }
        .onChange(of:[chat ? 1 : 0,messages]) { if chat { read = messages } }
        .sheet(isPresented:$chat) { Chat(api:api,id:id,me:me,people:people) }
        .sheet(isPresented:$report) { Report(api:api,id:id,title:reporting(me),people:people) }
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

/// The chat of an order. It closes when the order ends.
struct Chat: View {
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
        let ready = !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty && !busy
        VStack(spacing:0) {
            HStack(spacing:12) {
                VStack(alignment:.leading,spacing:2) {
                    Heading("Chat")
                    Text("Everyone on this order can read this. It closes when the order ends.").font(.small).foregroundStyle(Color.muted)
                }
                Spacer(minLength:0)
                Tool(icon:"xmark",label:"Close") { dismiss() }
            }.padding(16)
            Divider()
            ScrollView {
                VStack(spacing:8) {
                    if said?.isEmpty == true { Text("No messages yet.").foregroundStyle(Color.muted) }
                    ForEach(said ?? []) { bubble($0).transition(.opacity) }
                }.padding(16).frame(maxWidth:.infinity).animation(Motion.move,value:said)
            }.defaultScrollAnchor(.bottom).scrollDismissesKeyboard(.interactively)
            Problem(error:problem).padding(.horizontal,16)
            HStack(spacing:8) {
                Entry(label:"Message",text:$text,lines:4,most:500)
                Button(action:post) {
                    Image(systemName:"arrow.up").font(.system(size:20,weight:.bold)).foregroundStyle(ready ? Color.onMango : .muted)
                        .frame(width:56,height:56).background(ready ? Color.mango : .fill,in:Circle())
                }.buttonStyle(Press()).disabled(!ready).accessibilityLabel("Send").animation(Motion.fade,value:ready)
            }.padding(.horizontal,16).padding(.vertical,8)
        }
        .app().presentationDragIndicator(.visible)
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
        return VStack(alignment:mine ? .trailing : .leading,spacing:2) {
            Text((mine ? "You" : people.first { $0.who == s.who }?.name ?? "Earlier rider")+"  ·  "+clock(s.at)).font(.small).foregroundStyle(Color.muted)
            Text(s.text).foregroundStyle(mine ? Color.surface : .ink).padding(.horizontal,14).padding(.vertical,10).background(mine ? Color.ink : .fill,in:round)
                .frame(maxWidth:300,alignment:mine ? .trailing : .leading)
        }.frame(maxWidth:.infinity,alignment:mine ? .trailing : .leading).accessibilityElement(children:.combine)
    }
}

/// A rider has another button for problems with the delivery itself.
private func reporting(_ me: String) -> String { me == "rider" ? "Report someone" : "Report a problem" }
private struct Report: View {
    let api: API
    let id, title: String
    let people: [Person]
    @State private var who = ""
    @State private var text = ""
    @State private var busy = false
    @State private var sent = false
    @State private var problem: String?
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Title(title:sent ? "Report sent" : title,
                  detail:sent ? "Foodify will look into it. In danger, call 999." : "Only Foodify sees this. In danger, call 999.").padding(.top,16)
            if !sent {
                VStack(spacing:0) { ForEach(people) { p in Option(name:p.name,on:who == p.who,one:true) { who = p.who } } }
                Entry(label:"What happened?",text:$text,lines:4,most:500)
            }
        } controls: {
            Problem(error:problem)
            if sent { Big(label:"Done") { dismiss() } } else {
                Big(label:"Send report",enabled:!text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty,busy:busy) {
                    busy = true
                    Task {
                        problem = await api.attempt("report",["id":id,"who":who,"text":text])
                        sent = problem == nil; busy = false
                    }
                }
                Plain(label:"Cancel") { dismiss() }
            }
        }
        .app().onAppear { if who.isEmpty { who = people.first?.who ?? "" } }
        // A swipe doesn't throw away what was written. Cancel does.
        .interactiveDismissDisabled(!text.isEmpty && !sent).presentationDetents([.medium,.large]).presentationDragIndicator(.visible)
    }
}
/// One of a list to pick from: just one of them, or any.
struct Option: View {
    let name: String
    var price = ""
    let on, one: Bool
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            HStack(spacing:12) {
                Image(systemName:one ? on ? "largecircle.fill.circle" : "circle" : on ? "checkmark.square.fill" : "square")
                    .font(.title2).foregroundStyle(on ? Color.ink : .muted).contentTransition(.symbolEffect(.replace))
                Text(name).multilineTextAlignment(.leading)
                Spacer(minLength:0)
                Text(price)
            }.frame(minHeight:50).contentShape(Rectangle())
        }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : []).sensoryFeedback(trigger:on) { _,now in one && !now ? nil : .selection }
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
