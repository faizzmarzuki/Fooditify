import SwiftUI

/// The first page: what riders get, then sign up or sign in with a phone number.
struct Welcome: View {
    @ObservedObject var m: Store
    let key: () -> Void
    @State private var typing = false
    var body: some View {
        VStack(spacing:0) {
            if let why = m.error { Mark(text:why,good:false).frame(maxWidth:.infinity,alignment:.leading).padding(16) }
            PhoneSignIn(api:API(token:m.fresh),title:"Deliver with Foodify",detail:"See your pay before you accept, and work when you want.",art:"rider-welcome",rider:true) { m.enter($0) }
            if !typing { Plain(label:"I have a rider key",tap:key).bar().padding(.horizontal,16) }
        }
        .onReceive(NotificationCenter.default.publisher(for:UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for:UIResponder.keyboardWillHideNotification)) { _ in typing = false }
        .background(Color.surface.ignoresSafeArea())
    }
}
/// For riders an admin signed up before there were codes.
struct KeyEntry: View {
    @ObservedObject var m: Store
    @State private var key = ""
    var body: some View {
        Page {
            Title(title:"Use a rider key",detail:"Paste the key your Foodify admin gave you.")
            Entry(label:"Rider key",text:$key).autocorrectionDisabled().textInputAutocapitalization(.never)
        } controls: {
            Problem(error:m.error)
            Big(label:"Sign in",enabled:!key.isEmpty,busy:m.busy) { m.signIn(key) }
        }.onAppear { m.error = nil }.onDisappear { m.error = nil }
    }
}
