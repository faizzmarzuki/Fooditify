import SwiftUI
import UserNotifications
import ActivityKit

/// Shows our notifications over the app too, and hears which one was tapped.
@MainActor final class Alerts: NSObject, ObservableObject, @preconcurrency UNUserNotificationCenterDelegate {
    static let shared = Alerts()
    /// The order whose notification was tapped.
    @Published var tapped: String?
    func userNotificationCenter(_ center: UNUserNotificationCenter,willPresent note: UNNotification,withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) { done([.banner,.list,.sound]) }
    func userNotificationCenter(_ center: UNUserNotificationCenter,didReceive answer: UNNotificationResponse,withCompletionHandler done: @escaping () -> Void) {
        tapped = answer.notification.request.content.userInfo["order"] as? String
        done()
    }
}
extension Order {
    /// What to tell someone who isn't looking, now that this order isn't what it was. One thing at a time.
    func news(since old: Order,_ shop: String) -> (title: String,text: String)? {
        if status != old.status {
            switch status {
            case "Preparing": return ("Order accepted",shop+" is making your food.")
            case "Ready" where pickup: return ("Ready to collect","Your food is waiting at \(shop).")
            case "On the way": return ("Your food is on the way","\(riderName ?? shop) is bringing it.")
            case "Completed": return ("Enjoy your food",pickup ? "Your order was collected." : leave == true ? "It’s at your door." : "Your order was delivered.")
            case "Cancelled": return ("Order cancelled",why(shop)+(paid == true ? "What you paid goes back to you." : "There is nothing to pay."))
            default: return nil
            }
        }
        if problem == "unreachable" && old.problem != problem { return ("Your rider can’t reach you","Pick up the phone.") }
        if near == true && old.near != true { return ("Your rider is almost there",leave == true ? "They’ll leave your food at your door." : "Meet them at your door.") }
        if let refund, refund.done, old.refund?.done != true { return ("Refund sent","\(rm(refund.sen)) is on its way. "+showing) }
        return nil
    }
}
// shortcut: these only know what the app hears while it runs, send them as push once there is an Apple developer account
extension Store {
    /// Compares fresh orders with the last ones this phone knew.
    func news(_ fresh: [Order]) {
        for o in fresh {
            guard let old = local.orders.first(where:{ $0.id == o.id }), let (title,text) = o.news(since:old,shops.first { $0.id == o.shop }?.name ?? o.shop) else { continue }
            // The order's own page already shows it.
            if visible && tab == 1 && orders.last == o.id { continue }
            let note = UNMutableNotificationContent()
            note.title = title; note.body = text; note.sound = .default; note.threadIdentifier = o.id; note.userInfo = ["order":o.id]
            // The next news about an order takes the place of the last.
            UNUserNotificationCenter.current().add(.init(identifier:o.id,content:note,trigger:nil))
        }
        Going.follow(self,fresh)
    }
    func hush() {
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
        Going.follow(self,[])
    }
    func show(_ order: String) {
        guard local.orders.contains(where:{ $0.id == order }) else { return }
        tab = 1; orders = [order]
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers:[order])
    }
    /// Offers notifications once, if the phone hasn't been asked.
    func invite() async {
        guard local.invited != true, await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .notDetermined else { return }
        local.invited = true; inviting = true
    }
    /// Keeps hearing about a running order for a moment behind other apps. iOS gives about 30 seconds.
    func linger() async {
        guard local.orders.contains(where:\.active) else { return }
        let app = UIApplication.shared, id = app.beginBackgroundTask()
        await withTaskGroup(of:Void.self) { both in
            both.addTask { await self.watch() }
            both.addTask { try? await Task.sleep(for:.seconds(25)) }
            await both.next(); both.cancelAll()
        }
        app.endBackgroundTask(id)
    }
}
extension Going {
    /// Starts, updates and ends what the Lock Screen shows, one for each running order.
    // shortcut: updated only while the app runs, so it goes stale after 5 minutes. Update it by push once there is an Apple developer account
    @MainActor static func follow(_ m: Store,_ orders: [Order]) {
        let going = orders.filter { $0.active && $0.status != "Unpaid" }
        for a in Activity<Going>.activities where a.activityState == .active || a.activityState == .stale {
            let o = orders.first { $0.id == a.attributes.order }
            Task {
                guard let o else { return await a.end(nil,dismissalPolicy:.immediate) }
                if o.active { await a.update(.init(state:state(o,a.attributes.shop),staleDate:.now+300)) }
                else { await a.end(.init(state:state(o,a.attributes.shop),staleDate:nil),dismissalPolicy:.after(.now+900)) }
            }
        }
        // Someone who swiped it away doesn't want it back.
        let known = m.local.followed ?? []
        if m.visible && ActivityAuthorizationInfo().areActivitiesEnabled {
            for o in going where !known.contains(o.id) {
                let shop = m.shops.first { $0.id == o.shop }?.name ?? o.shop
                // The phone may say no, for example when too many are showing.
                _ = try? Activity.request(attributes:Going(order:o.id,shop:shop),content:.init(state:state(o,shop),staleDate:.now+300))
            }
            if known != going.map(\.id) { m.local.followed = going.map(\.id) }
        }
    }
    private static func state(_ o: Order,_ shop: String) -> ContentState {
        let title = switch o.status {
        case "Received": "Waiting for \(shop)"
        case "Preparing": "Cooking now"
        case "Ready": o.pickup ? "Ready to collect" : "Packed and ready"
        case "On the way": o.near == true ? "Almost there" : "On the way"
        case "Completed": o.pickup ? "Collected" : "Delivered"
        default: "Order cancelled"
        }
        return .init(title:title,step:o.stages.firstIndex(of:o.status) ?? 0,steps:o.stages.count,arrive:o.arrive.map { Date(timeIntervalSince1970:$0) },rider:o.riderName)
    }
}
/// Says what the notifications are for before the phone asks.
struct Invite: View {
    @State private var busy = false
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page {
            Art(name:"notifications-permission").frame(maxWidth:.infinity).frame(height:200).padding(.top,24)
            Title(title:"Know when your food is near",detail:"We tell you when the shop accepts your order, when it’s on the way and when it’s at your door. No adverts.")
        } controls: {
            Big(label:"Turn on notifications",busy:busy) {
                busy = true
                Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound]); dismiss() }
            }
            Plain(label:"Not now",enabled:!busy) { dismiss() }
        }.app().presentationDetents([.fraction(0.75),.large]).presentationDragIndicator(.visible)
    }
}
