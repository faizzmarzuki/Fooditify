import ActivityKit
import SwiftUI
import WidgetKit

/// The accent from Core/Design.swift, which would bring the whole app's code along.
private let mango = Color(.sRGB,red:1,green:0xB8/255,blue:0x1C/255)

@main struct Live: WidgetBundle { var body: some Widget { Running() } }

/// The order in progress on the Lock Screen and in the Dynamic Island.
struct Running: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for:Going.self) { c in
            VStack(alignment:.leading,spacing:12) {
                HStack(alignment:.top,spacing:12) {
                    VStack(alignment:.leading,spacing:2) {
                        Text(c.attributes.shop).font(.footnote).foregroundStyle(.secondary)
                        Text(c.state.title).font(.headline)
                    }
                    Spacer(minLength:0)
                    if !c.isStale { Arrival(state:c.state).font(.title2.bold()) }
                }.lineLimit(1).minimumScaleFactor(0.8)
                Parts(state:c.state,stale:c.isStale)
                Foot(state:c.state,stale:c.isStale)
            }
            // The Lock Screen cuts anything taller than 160 points.
            .dynamicTypeSize(...DynamicTypeSize.xxLarge).padding(16)
            .widgetURL(link(c.attributes.order)).accessibilityElement(children:.combine)
        } dynamicIsland: { c in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Mark(stale:c.isStale).font(.title2).padding(.leading,4) }
                DynamicIslandExpandedRegion(.trailing) { if !c.isStale { Arrival(state:c.state).font(.headline).padding(.trailing,4) } }
                DynamicIslandExpandedRegion(.center) { Text(c.state.title).font(.headline).lineLimit(1).minimumScaleFactor(0.8) }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment:.leading,spacing:8) { Parts(state:c.state,stale:c.isStale); Foot(state:c.state,stale:c.isStale) }
                        .dynamicTypeSize(...DynamicTypeSize.xLarge).padding(.horizontal,4)
                }
            } compactLeading: { Mark(stale:c.isStale) }
            compactTrailing: {
                if c.isStale { Text("Open").font(.footnote).foregroundStyle(.secondary) }
                else if c.state.arrive != nil { Arrival(state:c.state).font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.6) }
                else { Text("\(c.state.step+1)/\(c.state.steps)").font(.footnote.weight(.semibold)).monospacedDigit().accessibilityLabel("Step \(c.state.step+1) of \(c.state.steps)") }
            } minimal: { Mark(stale:c.isStale) }
            .widgetURL(link(c.attributes.order)).keylineTint(mango)
        }
    }
    private func link(_ order: String) -> URL? { URL(string:"foodify://order/"+order) }
}
/// Mango while it is up to date, a clock when it isn't.
private struct Mark: View {
    let stale: Bool
    var body: some View { Image(systemName:stale ? "clock" : "bag.fill").foregroundStyle(stale ? Color.secondary : mango).accessibilityLabel("Foodify") }
}
private struct Arrival: View {
    let state: Going.ContentState
    var body: some View { if let arrive = state.arrive { Text(arrive,style:.time).monospacedDigit().multilineTextAlignment(.trailing).accessibilityLabel("Arrives about \(arrive.formatted(date:.omitted,time:.shortened))") } }
}
private struct Parts: View {
    let state: Going.ContentState
    let stale: Bool
    var body: some View {
        HStack(spacing:4) {
            ForEach(0..<state.steps,id:\.self) { k in Capsule().fill(k <= state.step ? AnyShapeStyle(stale ? Color.secondary : mango) : AnyShapeStyle(.quaternary)).frame(height:5) }
        }.accessibilityLabel("Step \(state.step+1) of \(state.steps)")
    }
}
private struct Foot: View {
    let state: Going.ContentState
    let stale: Bool
    var body: some View {
        Group {
            if stale { Label("From \(state.at.formatted(date:.omitted,time:.shortened)). Open Foodify for the latest.",systemImage:"clock") }
            else if let rider = state.rider { Text("Rider: \(rider)") }
            else { Text("Step \(state.step+1) of \(state.steps)") }
        }.font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
    }
}
