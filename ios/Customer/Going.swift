import ActivityKit
import Foundation

/// An order on the Lock Screen and in the Dynamic Island. The app fills it in and the widget in ios/Live draws it.
struct Going: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var title: String
        var step: Int, steps: Int
        var arrive: Date?
        var rider: String?
        /// When the app last heard about it.
        var at = Date.now
    }
    let order, shop: String
}
