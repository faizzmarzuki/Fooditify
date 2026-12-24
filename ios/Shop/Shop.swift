import SwiftUI

@main struct ShopApp: App {
    var body: some Scene {
        WindowGroup {
            Welcome(art:"shop-open",title:"Foodify Shop",detail:"Ringing orders and your kitchen board are coming next.")
        }
        #if os(macOS)
        .defaultSize(width: 420, height: 820)
        #endif
    }
}
