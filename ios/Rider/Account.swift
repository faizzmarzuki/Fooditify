import SwiftUI

struct Account: View {
    @ObservedObject var m: Store
    let help: () -> Void
    @State private var doc: Need?
    @State private var out = false
    @State private var gone = false
    @Environment(\.openURL) private var open
    var body: some View {
        let me = m.shift, walks = me?.kind == "walker"
        Page {
            HStack(spacing:12) {
                Image(systemName:walks ? "figure.walk" : bike).font(.system(size:18,weight:.semibold)).foregroundStyle(Color.onMango)
                    .frame(width:48,height:48).background(Color.mango,in:Circle()).accessibilityHidden(true)
                Title(title:me?.name ?? "",detail:walks ? "Delivers on foot" : "Delivers by motorcycle")
            }
            Number(m:m)
            Divider()
            Documents(m:m,doc:$doc)
            Divider()
            VStack(alignment:.leading,spacing:0) {
                Subhead("Your phone")
                permit("Location",on:m.located,ask:m.access == .notDetermined,why:"Customers can’t follow their food without it, and orders stop when you leave Foodify.",allow:m.locate)
                Divider()
                permit("Notifications",on:[.authorized,.provisional,.ephemeral].contains(m.alerts),ask:m.alerts == .notDetermined,why:"You won’t hear new orders while using other apps.",allow:m.ring)
            }
            Divider()
            VStack(alignment:.leading,spacing:0) {
                Item(icon:"questionmark.circle",title:"Help",detail:"Questions, contact and privacy",tap:help)
                Divider()
                Item(icon:"trash",title:"Delete my account",danger:true) { if free("Finish your delivery before deleting your account.") { gone = true } }
            }
            Text("Version "+(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")).font(.small).foregroundStyle(Color.muted)
        } controls: {
            // Down here a failure shows wherever the page is scrolled to.
            Problem(error:m.error)
            Plain(label:m.busy ? "One moment…" : "Sign out",enabled:!m.busy) { if free("Finish your delivery before signing out.") { out = true } }
        }
        .navigationTitle("Account")
        .onAppear { m.error = nil }.onDisappear { m.error = nil }
        .alert("Sign out?",isPresented:$out) {
            Button("Sign out",role:.destructive) { m.quit() }
            Button("Stay signed in",role:.cancel) {}
        } message: { Text("You’ll go offline. You can sign in again any time.") }
        .alert("Delete your account?",isPresented:$gone) {
            Button("Delete account",role:.destructive) { m.erase() }
            Button("Keep account",role:.cancel) {}
        } message: { Text("Your details and documents are deleted for good. Check first that you’ve been paid for every week.") }
    }
    /// Nobody leaves in the middle of a delivery.
    private func free(_ why: String) -> Bool {
        m.error = m.trip == nil ? nil : why
        return m.trip == nil && !m.busy
    }
    private func permit(_ name: String,on: Bool,ask: Bool,why: String,allow: @escaping () -> Void) -> some View {
        VStack(alignment:.leading,spacing:8) {
            Ends { Text(name).font(.strong) } end: { Mark(text:on ? "On" : ask ? "Not allowed yet" : "Off",good:on) }
            if !on {
                Text(why).foregroundStyle(Color.muted)
                Quiet(label:ask ? "Allow" : "Turn on in Settings") { if ask { allow() } else { open(URL(string:UIApplication.openSettingsURLString)!) } }
            }
        }.padding(.vertical,14)
    }
}
/// The number customers and shops call. Saving shows once it is changed.
struct Number: View {
    @ObservedObject var m: Store
    @State private var phone = ""
    var body: some View {
        let saved = m.shift?.phone ?? ""
        VStack(alignment:.leading,spacing:8) {
            Subhead("Phone number")
            Text("Customers and shops can call it during a delivery.").foregroundStyle(Color.muted)
            Entry(label:"Phone number",text:$phone,keys:.phonePad)
            if phone != saved { Quiet(label:"Save number",enabled:!m.busy) { m.phone(phone) }.transition(.opacity) }
        }.animation(Motion.move,value:phone == saved).onChange(of:saved,initial:true) { phone = saved }
    }
}
