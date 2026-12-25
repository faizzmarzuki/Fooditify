import SwiftUI

/// Signs someone in with a code sent to their phone. A new rider then says who they are and how they get around.
struct PhoneSignIn: View {
    let api: API
    let title, detail, art: String
    var rider = false
    /// Shows "Not now".
    var skip: (() -> Void)? = nil
    /// Gets the reply: the phone number, or the rider's shift.
    let done: (Data) -> Void
    private enum Step: String { case phone, code, who }
    @State private var step = Step.phone
    /// The number after +60.
    @State private var phone = ""
    @State private var code = ""
    @State private var name = ""
    @State private var kind = ""
    @State private var busy = false
    @State private var problem: String?
    /// The number the last code went to, and when it can have another.
    @State private var sent = ""
    @State private var next = Date.distantPast
    @FocusState private var focus: Step?
    var body: some View {
        Page {
            Swap(key:step.rawValue) { VStack(alignment:.leading,spacing:16) {
                switch step {
                case .phone:
                    Wordmark().frame(width:120,height:46)
                    Art(name:art).frame(maxWidth:.infinity).frame(height:200)
                    Title(title:title,detail:detail)
                    field(Entry(label:"Mobile number",text:$phone,keys:.phonePad,before:"+60",content:.telephoneNumber),.phone)
                case .code:
                    // As people write it: +60 12-345 6789.
                    Title(title:"Enter the code",detail:"We sent it by text to +60 \(phone.prefix(2))-\(phone.dropFirst(2).dropLast(4)) \(phone.suffix(4)).").padding(.top,16)
                    field(Entry(label:"6-digit code",text:$code,font:.heading.monospacedDigit(),keys:.numberPad,content:.oneTimeCode),.code)
                    VStack(spacing:0) {
                        TimelineView(.periodic(from:.now,by:1)) { t in
                            let left = Int(next.timeIntervalSince(t.date).rounded(.up))
                            Plain(label:left > 0 ? "Send a new code in \(left) s" : "Send a new code",enabled:left <= 0 && !busy) { send() }.monospacedDigit()
                        }
                        Plain(label:"Change number",enabled:!busy) { go(.phone) }
                    }
                case .who:
                    Title(title:"You’re new here",detail:"Tell us your name and how you’ll deliver.").padding(.top,16)
                    Entry(label:"Your name",text:$name,most:60,content:.name).focused($focus,equals:.who).submitLabel(.done)
                    Subhead("How will you deliver?")
                    choice("rider",bike,"Motorcycle","Trips up to 12 km. You need a licence, road tax and insurance.")
                    choice("walker","figure.walk","On foot","Short trips up to 1.5 km. You only need your MyKad and a photo.")
                    Problem(error:problem)
                    Plain(label:"Use another number",enabled:!busy) { go(.phone) }
                }
            } }
        } controls: {
            switch step {
            case .phone:
                Big(label:"Send code",enabled:phone.count >= 9,busy:busy,tap:send)
                if let skip { Plain(label:"Not now",enabled:!busy,tap:skip) }
            case .code: Big(label:"Continue",enabled:code.count == 6,busy:busy,tap:check)
            case .who: Big(label:"Continue",enabled:!name.trimmingCharacters(in:.whitespaces).isEmpty && !kind.isEmpty,busy:busy,tap:check)
            }
        }
        .sensoryFeedback(.selection,trigger:kind)
        .onChange(of:phone) {
            // However it was typed or filled in: 012…, 6012… or +60 12….
            let clean = String(digits(phone).replacingOccurrences(of:"^0*(60)?0*",with:"",options:.regularExpression).prefix(11))
            if clean != phone { phone = clean }
            if !clean.isEmpty { problem = nil }
        }
        .onChange(of:code) {
            let clean = String(digits(code).prefix(6))
            if clean != code { code = clean; return }
            if !code.isEmpty { problem = nil }
            if code.count == 6 { check() }
        }
        .onChange(of:step) { focus = step }
    }
    private func digits(_ t: String) -> String { t.filter { $0.isASCII && $0.isNumber } }
    private func field(_ entry: Entry,_ at: Step) -> some View {
        VStack(alignment:.leading,spacing:4) { entry.focused($focus,equals:at); Problem(error:problem) }
    }
    private func choice(_ id: String,_ icon: String,_ name: String,_ how: String) -> some View {
        let on = kind == id
        return Button { kind = id } label: {
            HStack(spacing:16) {
                Image(systemName:icon).font(.title2).frame(width:32).accessibilityHidden(true)
                VStack(alignment:.leading,spacing:2) {
                    Text(name).font(.strong)
                    Text(how).font(.subheadline).foregroundStyle(Color.muted)
                }.multilineTextAlignment(.leading)
                Spacer(minLength:0)
                Image(systemName:on ? "largecircle.fill.circle" : "circle").font(.title2).foregroundStyle(on ? Color.ink : .muted)
                    .contentTransition(.symbolEffect(.replace)).accessibilityHidden(true)
            }.padding(16).overlay { round.stroke(on ? Color.ink : .line,lineWidth:on ? 2 : 1) }.contentShape(round)
        }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : [])
    }
    private func go(_ to: Step) { problem = nil; step = to }

    private struct Wait: Decodable { let wait: Double }
    private struct Reply: Decodable { let new: Bool? }
    private func send() {
        // Back with the same number: its code still works, and another can't be sent yet.
        if step == .phone && sent == phone && next > .now { return go(.code) }
        run {
            let reply: Wait = try await api.request("code",JSONEncoder().encode(["phone":"+60"+phone]))
            sent = phone; next = .now+reply.wait; code = ""
            if step == .code { AccessibilityNotification.Announcement("New code sent").post() } else { step = .code }
        }
    }
    private func check() {
        var fields = ["phone":"+60"+phone,"code":code]
        if rider { fields["role"] = "rider" }
        if step == .who { fields["name"] = name; fields["kind"] = kind }
        run {
            do {
                let data = try await api.send("login",JSONEncoder().encode(fields)).data
                if try JSONDecoder().decode(Reply.self,from:data).new == true { step = .who } else { done(data) }
            } catch let no as Rejected {
                // A wrong code goes, ready for the right one. A lost signal keeps it.
                if step == .code { code = "" }
                throw no
            }
        }
    }
    private func run(_ work: @escaping () async throws -> Void) {
        guard !busy else { return }
        busy = true; problem = nil
        Task {
            do { try await work() } catch { problem = error.words }
            busy = false
        }
    }
}
