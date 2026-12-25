import SwiftUI

/// A door on the map, or the way to put it there.
struct DoorCard: View {
    let home: [Double]?
    let place: () -> Void
    var body: some View {
        if let home {
            VStack(spacing:0) {
                LiveMap(from:nil,to:home,still:true).frame(height:140)
                Item(icon:"mappin.and.ellipse",title:"Your door",detail:"Riders go to this pin. Tap to move it.",tap:place).padding(.horizontal,16)
            }.clipShape(soft).overlay { soft.stroke(Color.line) }
        } else { Quiet(label:"Set your door on the map",icon:"mappin.and.ellipse",tap:place) }
    }
}

/// Where the food goes, to the door. The address finds the street and the pin does the rest.
struct Door: View {
    let m: Store
    let address: String
    /// Where the pin was, even if that was for another address.
    let last: [Double]?
    /// Gets the spot, or nil when they close it.
    let done: ([Double]?) -> Void
    @State private var old: [Double]?
    @State private var at: [Double]?
    @State private var spot: [Double]?
    @State private var looking: Bool
    @State private var kept = false
    @State private var moved = false
    init(m: Store,address: String,home: [Double]?,last: [Double]?,done: @escaping ([Double]?) -> Void) {
        self.m = m; self.address = address; self.last = last; self.done = done
        _old = State(initialValue:home); _at = State(initialValue:home); _spot = State(initialValue:home); _looking = State(initialValue:home == nil)
    }
    var body: some View {
        // The map runs on under the sheet's round corners.
        VStack(spacing:-24) {
            PinMap(at:at) { moved = true; spot = $0 }.ignoresSafeArea(edges:.top)
                .overlay(alignment:.topLeading) { Tool(icon:"xmark",label:"Close",floats:true) { done(nil) }.padding(.horizontal,16).padding(.top,8) }
            VStack(spacing:16) {
                Group {
                    if spot != nil && kept && !moved { Title(title:"Is this still your door?",detail:"Your address changed. Move the map if the pin is no longer on it.") }
                    else if spot != nil && old == nil && !moved { Title(title:"Is the pin on your door?",detail:"This is our best guess from your address. Move the map until the pin is on your door.") }
                    else if spot != nil { Title(title:"Is the pin on your door?",detail:"Move the map to place it exactly. Riders go where the pin is.") }
                    else if looking { Title(title:"Finding your address",detail:address) }
                    else { Title(title:"Where is your door?",detail:(at == nil ? "We couldn’t find this address. " : "")+"Zoom in and move the map until the pin is on your door.") }
                }.frame(maxWidth:.infinity,alignment:.leading)
                Big(label:"Use this spot",enabled:spot != nil || looking,busy:spot == nil && looking) { if let spot { done(spot) } }
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility2) // The map needs room too.
            .padding(.horizontal,16).padding(.top,20).padding(.bottom,12).frame(maxWidth:650).frame(maxWidth:.infinity)
            .background { UnevenRoundedRectangle(topLeadingRadius:24,topTrailingRadius:24).fill(Color.surface).ignoresSafeArea(edges:.bottom).shadow(color:.black.opacity(0.16),radius:12,y:-2) }
        }
        .background(Color.surface.ignoresSafeArea()).app()
        .task {
            guard looking else { return }
            let found = await m.locate(address)
            // Adding a unit number should not lose the spot they already chose. 0.003 degrees is about 300 metres.
            if let last, found == nil || abs(found![0]-last[0]) < 0.003 && abs(found![1]-last[1]) < 0.003 { at = last; kept = true } else { at = found }
            // Somewhere they moved to while waiting wins.
            if !moved { spot = at }
            looking = false
        }
    }
}
