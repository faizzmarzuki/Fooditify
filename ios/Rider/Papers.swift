import SwiftUI

/// A document Foodify checks before someone can work.
struct Need: Identifiable {
    let id, name, tip: String
    var dated = false
}
private let needs = [Need(id:"ic",name:"MyKad",tip:"The front, with all four corners in the photo."),
    Need(id:"selfie",name:"Photo of your face",tip:"In good light, without a helmet or sunglasses."),
    Need(id:"licence",name:"Driving licence",tip:"The front, with the date easy to read.",dated:true),
    Need(id:"roadtax",name:"Road tax",tip:"For the motorcycle you deliver on, with the date easy to read.",dated:true),
    Need(id:"insurance",name:"Insurance cover note",tip:"The page with your plate number and the dates.",dated:true)]

/// Where a document stands. The dates are plain days, such as 2027-01-31.
enum Stand: Equatable {
    case todo, checking, refused, expired, soon(String), approved(String?)
    /// It stops this rider from working until they send it.
    var asks: Bool { [.todo,.refused,.expired].contains(self) }
}
extension Shift {
    var needed: [Need] { needs.filter { kind != "walker" || ["ic","selfie"].contains($0.id) } }
    func stand(_ doc: String,in days: Double = 14) -> Stand {
        guard let paper = papers?[doc] else { return .todo }
        if paper.state != "ok" { return paper.state == "waiting" ? .checking : .refused }
        if missing.contains(doc) { return .expired }
        guard let until = paper.until else { return .approved(nil) }
        return until <= (Date.now+days*86400).formatted(Certificate.plain) ? .soon(until) : .approved(until)
    }
    /// The first document that needs a new photo, now or soon.
    var due: String? {
        for need in needed {
            switch stand(need.id) {
            case .soon(let until): return "\(need.name) expires \(day(until))"
            case .expired: return "\(need.name) has expired"
            case .todo, .refused: return "\(need.name) is missing"
            default: continue
            }
        }
        return nil
    }
}
private func day(_ until: String) -> String { Certificate(number:"",until:until).day }

/// Leads through everything a rider or walker must send before going online.
struct Papers: View {
    @ObservedObject var m: Store
    let account: () -> Void
    @State private var doc: Need?
    var body: some View {
        let me = m.shift, all = me?.needed ?? [], left = all.filter { me?.stand($0.id).asks == true }, ready = me?.phone?.isEmpty == false
        Page {
            Swap(key:left.isEmpty && ready ? "sent" : "todo") { VStack(alignment:.leading,spacing:16) {
                if left.isEmpty && ready {
                    Art(name:"rider-review").frame(maxWidth:.infinity).frame(height:180)
                    Title(title:"We’re checking your documents",detail:"You can go online once all of them are approved. This page updates by itself.")
                } else {
                    Title(title:"Get ready to deliver",detail:"Foodify checks these before you can go online as a \(me?.kind ?? "rider").")
                }
            } }
            VStack(alignment:.leading,spacing:8) {
                Text("\(all.count-left.count) of \(all.count) sent").font(.label).foregroundStyle(Color.muted)
                Steps(count:all.count,now:all.count-left.count-1)
            }
            // Only riders with an admin's key come here without one.
            if !ready { Number(m:m) }
            Documents(m:m,doc:$doc)
        } controls: {
            Problem(error:m.error)
            if let next = left.first { Big(label:(me?.papers?[next.id] == nil ? "Add " : "Send again: ")+next.name) { doc = next } }
            Plain(label:"Account and help",tap:account)
        }
    }
}
struct Documents: View {
    @ObservedObject var m: Store
    @Binding var doc: Need?
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            Subhead("Documents")
            ForEach(Array((m.shift?.needed ?? []).enumerated()),id:\.element.id) { n,need in
                if n > 0 { Divider() }
                row(need,m.shift?.stand(need.id) ?? .todo)
            }
        }.animation(Motion.move,value:m.shift).sheet(item:$doc) { Document(m:m,need:$0) }
    }
    private func row(_ need: Need,_ stand: Stand) -> some View {
        let words = VStack(alignment:.leading,spacing:2) {
            Text(need.name).font(.strong)
            switch stand {
            case .todo: Text("To do").font(.label).foregroundStyle(Color.muted)
            case .checking: Mark(text:"Being checked",good:nil)
            case .refused: Mark(text:"Not accepted. Send a clearer photo.",good:false)
            case .expired: Mark(text:"Expired",good:false)
            case .soon(let until): Mark(text:"Expires soon, \(day(until))",good:false)
            case .approved(let until): Mark(text:"Approved"+(until.map { " until "+day($0) } ?? ""),good:true)
            }
        }.accessibilityElement(children:.combine)
        let verb: String? = switch stand {
            case .todo: "Add photo"
            case .refused: "Send again"
            case .expired, .soon: "Renew"
            default: nil
        }
        return Group {
            if let verb {
                let button = Quiet(label:verb,enabled:!m.busy,wide:false) { doc = need }.accessibilityLabel(verb+", "+need.name)
                // The button drops below when the text is large.
                ViewThatFits(in:.horizontal) { HStack { words; Spacer(minLength:8); button.fixedSize() }; VStack(alignment:.leading,spacing:8) { words; button } }
            } else { words }
        }.frame(maxWidth:.infinity,alignment:.leading).padding(.vertical,14)
    }
}
/// One document: take the photo, check it, give its date, send it.
private struct Document: View {
    @ObservedObject var m: Store
    let need: Need
    @State private var photo: Data?
    @State private var until = Date.now
    @State private var camera = false
    @State private var library = false
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Title(title:need.name,detail:need.tip).padding(.top,16)
            if let shown = photo.flatMap(UIImage.init) {
                Image(uiImage:shown).resizable().scaledToFit().frame(maxWidth:.infinity,maxHeight:260).clipShape(soft).accessibilityLabel("Your photo")
                if need.dated {
                    Subhead("When does it expire?")
                    DatePicker("Expires on",selection:$until,in:Date.now...,displayedComponents:.date).datePickerStyle(.graphical)
                }
            } else { Art(name:"rider-documents").frame(maxWidth:.infinity).frame(height:200) }
            if case .soon = m.shift?.stand(need.id) { Mark(text:"You can take new orders again once we’ve checked the new one.",good:nil) }
        } controls: {
            Problem(error:m.error)
            if let photo {
                // Today is only the starting value, so sending needs a later date.
                Big(label:need.dated && Calendar.current.isDateInToday(until) ? "Choose the date first" : "Send",enabled:!need.dated || !Calendar.current.isDateInToday(until),busy:m.busy) {
                    m.paper(need.id,photo,until:need.dated ? until.formatted(Certificate.plain) : nil) { dismiss() }
                }
                Plain(label:"Use another photo",enabled:!m.busy) { self.photo = nil }
            } else {
                if Camera.here { Big(label:"Take a photo") { library = false; camera = true } }
                if Camera.here { Plain(label:"Choose from your photos") { library = true; camera = true } }
                else { Big(label:"Choose from your photos") { library = true; camera = true } }
            }
        }
        .app().presentationDragIndicator(.visible).interactiveDismissDisabled(m.busy)
        .camera($camera,library:library,front:need.id == "selfie") { chosen in
            m.error = UIImage(data:chosen) == nil ? "That photo couldn’t be opened. Choose another one." : nil
            if m.error == nil { photo = chosen }
        }
        .onAppear { m.error = nil }.onDisappear { m.error = nil }
    }
}
