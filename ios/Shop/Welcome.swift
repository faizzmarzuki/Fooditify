import SwiftUI

/// Everything before a shop is signed in.
struct Welcome: View {
    @ObservedObject var m: Store
    @State private var pages: [Step]
    private enum Step { case key, apply }
    init(m: Store) { self.m = m; _pages = State(initialValue:m.replaced ? [.key] : []) }
    var body: some View {
        NavigationStack(path:$pages) {
            Page {
                Wordmark().frame(width:120,height:46)
                Art(name:"shop-welcome").frame(maxWidth:.infinity).frame(height:240)
                Title(title:"Your shop on Foodify",detail:"Take orders, cook, and hand them to a rider, all from this screen.")
            } controls: {
                Big(label:"Sign in with a shop key") { pages = [.key] }
                Quiet(label:"Bring my shop to Foodify") { pages = [.apply] }
            }
            .toolbar(.hidden,for:.navigationBar)
            .navigationDestination(for:Step.self) { p in
                Group { if p == .key { SignIn(m:m) } else { Apply(m:m) { pages = [] } } }
                    .navigationBarTitleDisplayMode(.inline).onAppear { m.error = nil }
            }
        }
    }
}
private struct SignIn: View {
    @ObservedObject var m: Store
    @State private var key = ""
    var body: some View {
        Page {
            if m.replaced {
                VStack(alignment:.leading,spacing:8) {
                    Mark(text:"This device was signed out",good:false)
                    Text("Foodify gave your shop a new key, so the old one stopped working. New orders can’t ring here until you sign in with the new key.")
                }.panel().accessibilityElement(children:.combine)
            }
            Title(title:"Sign in",detail:"Paste the shop key your Foodify admin gave you.")
            Entry(label:"Shop key",text:$key).autocorrectionDisabled().textInputAutocapitalization(.never)
        } controls: {
            Problem(error:m.error)
            Big(label:"Sign in",enabled:!key.isEmpty,busy:m.busy) { m.signIn(key) }
        }
    }
}
private struct Apply: View {
    @ObservedObject var m: Store
    let done: () -> Void
    @State private var id = UUID().uuidString
    @State private var shop = ""
    @State private var name = ""
    @State private var area = ""
    @State private var phone = ""
    @State private var sent = false
    var body: some View {
        Swap(key:sent ? "sent" : "form") {
            if sent {
                Page {
                    Tick().padding(.top,24)
                    Title(title:"We’ll call you",detail:"Thank you, \(name). Foodify will call \(phone) about \(shop).")
                    Text("After the call you get a shop key. Come back here and sign in with it.").foregroundStyle(Color.muted)
                } controls: { Big(label:"Done",tap:done) }
                    .onAppear { AccessibilityNotification.ScreenChanged().post() }
            } else {
                Page {
                    Title(title:"Bring your shop to Foodify",detail:"Tell us about your shop. We’ll call you to set it up.")
                    Entry(label:"Shop name",text:$shop,most:80,content:.organizationName).textInputAutocapitalization(.words)
                    Entry(label:"Your name",text:$name,most:80,content:.name).textInputAutocapitalization(.words)
                    Entry(label:"Area, for example Bangsar",text:$area,most:80,content:.addressCity).textInputAutocapitalization(.words)
                    Entry(label:"Mobile number",text:$phone,keys:.phonePad,content:.telephoneNumber)
                } controls: {
                    Problem(error:m.error)
                    Big(label:"Ask to join",enabled:![shop,name,area,phone].contains { $0.trimmingCharacters(in:.whitespaces).isEmpty },busy:m.busy) {
                        m.apply(id,["shop":shop,"name":name,"area":area,"phone":phone]) { sent = true }
                    }
                }
            }
        }.navigationBarBackButtonHidden(sent)
    }
}
