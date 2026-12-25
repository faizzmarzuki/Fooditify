import SwiftUI

/// The shop's own page: what customers see, the money, this device and help.
struct Settings: View {
    @ObservedObject var m: Store
    let open: (Place) -> Void
    @AppStorage("awake") private var awake = true
    @State private var ask = false
    @State private var faint = false
    @State private var plays = 0
    var body: some View {
        let shop = m.shop, today = (Calendar.current.component(.weekday,from:.now)+5)%7
        let halal = shop?.claim?.refused == true ? "Not confirmed" : shop?.claim != nil ? "Being checked"
            : shop?.halal.map { $0.until < Date().formatted(Certificate.plain) ? "Expired" : "Until "+$0.day } ?? "Not added"
        Page {
            if let shop {
                VStack(alignment:.leading,spacing:12) {
                    Photo(id:shop.art).frame(height:160).clipShape(round)
                    VStack(alignment:.leading,spacing:2) {
                        Heading(shop.name)
                        Text(shop.area).foregroundStyle(Color.muted)
                    }.accessibilityElement(children:.combine)
                    Mark(text:shop.closed == true ? "Paused" : shop.shut ?? "Open for orders",good:shop.away == nil)
                }
                group("What customers see") {
                    Item(icon:"clock.fill",title:"Opening hours",detail:shop.hours.map { "Today: "+span($0[today]) } ?? "Not set") {
                        m.hours = shop.hours ?? Array(repeating:["10:00","22:00"],count:7); open(.hours)
                    }
                    Divider()
                    Item(icon:"phone.fill",title:"Phone number",detail:shop.phone.flatMap { $0.isEmpty ? nil : $0 } ?? "Not set") { open(.phone) }
                    Divider()
                    Item(icon:"checkmark.seal.fill",title:"Halal certificate",detail:halal) { open(.halal) }
                    Divider()
                    Item(icon:"camera.fill",title:"Shop photo",detail:"The big picture on your page") { open(.cover) }
                }
            } else { Pending(m:m) }
            group("Money and orders") {
                Item(icon:"chart.bar.fill",title:"Sales",detail:"Today and this week") { open(.sales) }
                Divider()
                Item(icon:"doc.text.fill",title:"Weekly statements",detail:"What Foodify owes you, week by week") { open(.statements) }
                Divider()
                Item(icon:"clock.arrow.circlepath",title:"Past orders",detail:"Finished, declined and cancelled") { open(.past) }
            }
            group("This device") {
                Button { Bell.ring(); faint = Bell.faint; plays += 1 } label: {
                    HStack(spacing:16) {
                        Image(systemName:"speaker.wave.2.fill").font(.title3).frame(width:26).accessibilityHidden(true)
                        VStack(alignment:.leading,spacing:2) {
                            Text("Play the new order sound").font(.strong)
                            Text("Check that you hear it across the kitchen").font(.subheadline).foregroundStyle(Color.muted)
                        }.multilineTextAlignment(.leading)
                        Spacer(minLength:0)
                    }.padding(.vertical,10).frame(minHeight:60).contentShape(Rectangle())
                }.buttonStyle(Press())
                if faint { Mark(text:"The volume is low. Turn it up with the buttons on the side.",good:false).padding(.bottom,12) }
                Divider()
                Switch(title:"Keep the screen on",detail:awake ? "New orders only ring while Foodify is open" : "New orders can’t ring once the screen locks",on:awake) { awake = $0 }
            }
            group(nil) {
                Item(icon:"questionmark.circle.fill",title:"Help") { open(.help) }
                Divider()
                Item(icon:"rectangle.portrait.and.arrow.right",title:"Sign out",danger:true) { if !m.busy { ask = true } }
            }
            Text("Foodify Shop "+(Bundle.main.object(forInfoDictionaryKey:"CFBundleShortVersionString") as? String ?? "")).font(.small).foregroundStyle(Color.muted).frame(maxWidth:.infinity)
        }
        .navigationTitle("Your shop")
        // Gives the sound back to other apps once it has played.
        .task(id:plays) {
            guard plays > 0, (try? await Task.sleep(for:.seconds(3))) != nil, m.fresh.isEmpty else { return }
            Bell.stop()
        }
        .alert("Sign out of this device?",isPresented:$ask) {
            Button("Sign out",role:.destructive) { m.signOut() }
            Button("Stay signed in",role:.cancel) {}
        } message: { Text("New orders won’t ring here. You need your shop key to sign in again.") }
    }
    private func group<V: View>(_ title: String?,@ViewBuilder rows: () -> V) -> some View {
        VStack(alignment:.leading,spacing:8) {
            if let title { Subhead(title).padding(.top,8) }
            VStack(alignment:.leading,spacing:0) { rows() }.padding(.horizontal,16).padding(.vertical,4).background(Color.fill,in:round)
        }
    }
}

/// Before the first answer: on its way, or what went wrong and a way to try again.
struct Pending: View {
    @ObservedObject var m: Store
    var body: some View { if m.offline { Failed(error:m.trouble) { m.again() } } else { Loading() } }
}
