import SwiftUI

@main struct RiderApp: App {
    var body: some Scene {
        WindowGroup {
            Welcome(art:"rider-waiting",title:"Foodify Rider",detail:"Going online and delivery offers are coming next.")
        }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}
