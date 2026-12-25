import SwiftUI

/// The first launch. Everything here can be skipped.
struct Welcome: View {
    @ObservedObject var m: Store
    private enum Step { case account, place }
    @State private var path: [Step] = []
    @State private var busy = false
    /// Why the phone's location didn't work. Typing is then the main way.
    @State private var problem: String?
    var body: some View {
        NavigationStack(path:$path) {
            Page {
                tall("welcome",0.66)
                Title(title:"Food from places near you",detail:"Order from local restaurants and follow it to your door.")
            } controls: {
                Big(label:"Get started") { path = [.place] }
                Plain(label:"I have an account") { path = [.account] }
            }
            .toolbar { skip }.navigationBarTitleDisplayMode(.inline)
            .navigationDestination(for:Step.self) { step in
                Group {
                    switch step {
                    case .account:
                        PhoneSignIn(api:m.api,title:"Welcome back",detail:"Sign in with your phone number to see your orders.",art:"delivery-hero") { path.append(.place) } done: { m.signed($0); path.append(.place) }
                    case .place: place
                    }
                }.toolbar { skip }.navigationBarTitleDisplayMode(.inline)
            }
        }.app()
    }
    private var skip: some ToolbarContent { ToolbarItem(placement:.topBarTrailing) { Button("Skip") { m.hello = false }.disabled(busy) } }
    /// Fills the height it is given, and scrolls away when the text is large.
    private func tall(_ art: String,_ part: Double) -> some View {
        Art(name:art).frame(maxWidth:.infinity).containerRelativeFrame(.vertical) { h,_ in max(200,h*part) }
    }
    private var place: some View {
        Page {
            tall("location-permission",0.5)
            Title(title:"Where should we bring your food?",detail:"We use your location once, to put the pin on your door. You can change it any time.")
            Problem(error:problem)
        } controls: {
            if problem == nil { Big(label:"Use my location",busy:busy,tap:locate) }
            if problem != nil { Big(label:"Type my address",tap:type) } else { Plain(label:"Type my address",enabled:!busy,tap:type) }
        }
    }
    private func type() { m.finding = true; m.hello = false }
    private func locate() {
        busy = true
        Task {
            problem = await m.locateMe(); busy = false
            if problem == nil { m.hello = false }
        }
    }
}
