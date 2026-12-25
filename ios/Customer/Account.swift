import SwiftUI
import UserNotifications

enum Me: Hashable { case details, places, place(Spot), help }
/// Who they are, their places and settings.
struct Profile: View {
    @ObservedObject var m: Store
    @State private var signing = false
    @State private var leaving = false
    @State private var erasing = false
    @State private var busy = false
    @State private var problem: String?
    @State private var news = UNAuthorizationStatus.notDetermined
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var open
    var body: some View {
        Page {
            if let phone = m.local.phone {
                HStack(spacing:16) {
                    Image(systemName:"person.fill").font(.title2).frame(width:56,height:56).background(Color.fill,in:Circle()).accessibilityHidden(true)
                    VStack(alignment:.leading,spacing:2) {
                        Text(m.bag.name.isEmpty ? phone : m.bag.name).font(.head)
                        Text(m.bag.name.isEmpty ? "Signed in" : "Signed in with "+phone).font(.subheadline).foregroundStyle(Color.muted)
                    }
                }.accessibilityElement(children:.combine)
            } else {
                VStack(alignment:.leading,spacing:12) {
                    VStack(alignment:.leading,spacing:2) {
                        Text("Keep your orders").font(.head)
                        Text("Sign in with your phone number and see them on any phone.").foregroundStyle(Color.muted)
                    }
                    Quiet(label:"Sign in",icon:"person.crop.circle") { signing = true }
                }.panel()
            }
            VStack(spacing:0) {
                Item(icon:"person",title:"Your details",detail:"Name, phone number and address") { m.me = [.details] }
                Divider()
                Item(icon:"mappin.and.ellipse",title:"Saved places",end:count(m.local.places?.count)) { m.me = [.places] }
                Divider()
                Item(icon:"heart",title:"Saved restaurants",end:count(m.local.saved.count)) { m.tab = 0; m.explore = [.saved] }
                Divider()
                Item(icon:"bell",title:"Notifications",detail:news == .denied ? "Turned off. Allow them in Settings." : nil,end:on ? "On" : "Off") {
                    if news == .notDetermined { m.inviting = true } else if let url = URL(string:UIApplication.openNotificationSettingsURLString) { open(url) }
                }
                Divider()
                Item(icon:"questionmark.circle",title:"Help") { m.me = [.help] }
            }
            if m.local.phone != nil {
                VStack(spacing:0) {
                    Divider()
                    Item(icon:"rectangle.portrait.and.arrow.right",title:"Sign out",danger:true) { if !busy { leaving = true } }
                    Divider()
                    Item(icon:"trash",title:"Delete my account",detail:busy ? "Deleting…" : nil,danger:true) { if !busy { erasing = true } }
                    Problem(error:problem)
                }
            }
            VStack(spacing:4) {
                Wordmark().frame(width:110,height:42)
                Text("Version "+(Bundle.main.object(forInfoDictionaryKey:"CFBundleShortVersionString") as? String ?? "")).font(.small).foregroundStyle(Color.muted)
            }.frame(maxWidth:.infinity).padding(.top,16)
        }
        .navigationTitle("Your profile")
        .navigationDestination(for:Me.self) { page in
            switch page {
            case .details: Page { Contact(m:m); Mark(text:"Saved on this phone",good:true) }.navigationTitle("Your details")
            case .places: Page { PlaceRows(m:m) { m.me.append(.place($0)) } edit: { m.me.append(.place($0)) } }.navigationTitle("Saved places")
            case .place(let spot): PlaceEditor(m:m,spot:spot)
            case .help: HelpPage(api:m.api,who:"customer")
            }
        }
        // They may come back from Settings.
        .task(id:[phase == .active,m.inviting]) { news = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus }
        .task { await m.who() }
        .sheet(isPresented:$signing) {
            PhoneSignIn(api:m.api,title:"Sign in",detail:"Your orders so far come along.",art:"delivery-hero") { signing = false } done: { m.signed($0); signing = false }
                .padding(.top,20).app().presentationDragIndicator(.visible)
        }
        .alert("Sign out?",isPresented:$leaving) {
            Button("Sign out",role:.destructive) { problem = nil; m.signOut() }
            Button("Stay signed in",role:.cancel) {}
        } message: { Text("Your orders, places and details leave this phone. Sign in again to see your orders.") }
        .alert("Delete your account?",isPresented:$erasing) {
            Button("Delete my account",role:.destructive) { busy = true; Task { problem = await m.erase(); busy = false } }
            Button("Keep my account",role:.cancel) {}
        } message: { Text("This deletes your phone number, name, addresses, messages and delivery photos for good. What was ordered and paid stays in our records without your name. This can’t be undone.") }
    }
    private var on: Bool { ![.notDetermined,.denied].contains(news) }
    private func count(_ n: Int?) -> String? { n.flatMap { $0 > 0 ? "\($0)" : nil } }
}
/// Name, phone and address, for checkout and Profile.
struct Contact: View {
    @ObservedObject var m: Store
    /// Not needed to collect an order.
    var address = true
    var body: some View {
        VStack(alignment:.leading,spacing:8) {
            Entry(label:"Full name",text:$m.local.bag.name,content:.name)
            Entry(label:"Phone number",text:$m.local.bag.phone,keys:.phonePad,content:.telephoneNumber)
            if address {
                if let places = m.local.places, !places.isEmpty {
                    ScrollView(.horizontal,showsIndicators:false) {
                        HStack(spacing:8) { ForEach(places) { p in Chip(label:p.label,on:m.bag.address == p.address) { m.deliver(p.address,p.at) } } }.padding(.horizontal,16)
                    }.padding(.horizontal,-16)
                }
                AddressEntry(text:$m.local.bag.address) { m.deliver($0,$1) }
                DoorCard(home:m.home,place:m.place)
            }
        }
    }
}
