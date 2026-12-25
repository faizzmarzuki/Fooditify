import SwiftUI

private struct Help: Codable {
    struct Part: Codable { let title, text: String }
    struct Contact: Codable { let phone, email: String }
    let contact: Contact
    let customer, shop, rider, privacy, terms: [Part]
}
/// Answers for a customer, shop or rider, how to reach Foodify, and the privacy policy and terms.
struct HelpPage: View {
    let api: API
    let who: String
    private enum Paper: String { case privacy = "Privacy", terms = "Terms" }
    /// The last answer is kept, so this opens without a connection.
    @State private var help = UserDefaults.standard.data(forKey:"help").flatMap { try? JSONDecoder().decode(Help.self,from:$0) }
    @State private var error: Error?
    @State private var tries = 0
    @State private var paper: Paper?
    @State private var problem: String?
    @Environment(\.openURL) private var open
    var body: some View {
        Page {
            if let help {
                VStack(spacing:0) {
                    ForEach(Array((who == "rider" ? help.rider : who == "shop" ? help.shop : help.customer).enumerated()),id:\.offset) { n,q in
                        if n > 0 { Divider() }
                        DisclosureGroup {
                            Text(q.text).frame(maxWidth:.infinity,alignment:.leading).padding(.bottom,16)
                        } label: {
                            Text(q.title).font(.strong).multilineTextAlignment(.leading).padding(.vertical,8).frame(maxWidth:.infinity,minHeight:56,alignment:.leading).contentShape(Rectangle())
                        }
                    }
                }
                let phone = help.contact.phone, email = help.contact.email
                if !phone.isEmpty || !email.isEmpty {
                    VStack(alignment:.leading,spacing:0) {
                        Subhead("Contact us")
                        if !phone.isEmpty { Item(icon:"phone",title:"Call Foodify",detail:phone) { go("tel:"+phone.filter { $0.isNumber || $0 == "+" },"This device can’t make calls.") } }
                        if !email.isEmpty { Item(icon:"envelope",title:"Email Foodify",detail:email) { go("mailto:"+email,"No email app is set up on this device.") } }
                        Problem(error:problem)
                    }.padding(.top,8)
                }
                VStack(alignment:.leading,spacing:0) {
                    Subhead("About Foodify")
                    Item(icon:"hand.raised",title:"Privacy") { paper = .privacy }
                    Divider()
                    Item(icon:"doc.text",title:"Terms") { paper = .terms }
                }.padding(.top,8)
            } else if let error { Failed(error:error) { self.error = nil; tries += 1 } } else { Loading() }
        }
        .navigationTitle("Help")
        .navigationDestination(item:$paper) { p in
            Page {
                ForEach(Array(((p == .privacy ? help?.privacy : help?.terms) ?? []).enumerated()),id:\.offset) { _,part in
                    VStack(alignment:.leading,spacing:4) { Subhead(part.title); Text(part.text) }.padding(.bottom,8)
                }
            }.navigationTitle(p.rawValue)
        }
        .task(id:tries) {
            do {
                let data = try await api.send("help").data
                help = try JSONDecoder().decode(Help.self,from:data)
                UserDefaults.standard.set(data,forKey:"help")
            } catch { if !Task.isCancelled { self.error = error } }
        }
    }
    private func go(_ link: String,_ sorry: String) {
        problem = nil
        guard let url = URL(string:link) else { return problem = sorry }
        open(url) { if !$0 { problem = sorry } }
    }
}
