import SwiftUI

/// Scrolls its content above controls that stay within reach of a thumb.
struct Page<V: View, C: View>: View {
    @ViewBuilder let content: V
    @ViewBuilder let controls: C
    var body: some View {
        ScrollView {
            VStack(alignment:.leading,spacing:16) { content }.padding(18).frame(maxWidth:.infinity,alignment:.leading)
        }
        .safeAreaInset(edge:.bottom,spacing:0) {
            VStack(spacing:10) { controls }.padding(.horizontal,18).padding(.vertical,12)
                .frame(maxWidth:.infinity).background(Color.surface)
        }
    }
}
struct Title: View {
    let title, detail: String
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(title).font(.largeTitle.bold())
            Text(detail).font(.body).foregroundStyle(Color.muted)
        }.accessibilityElement(children:.combine)
    }
}
/// The last failure, next to the control that caused it. It shakes once.
struct Problem: View {
    let error: String?
    let fails: Int
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        if let error {
            Text(error).bold().foregroundStyle(Color.sambal).frame(maxWidth:.infinity,alignment:.leading)
                .keyframeAnimator(initialValue:0.0,trigger:fails) { [calm] text,x in text.offset(x:calm ? 0 : x) } keyframes: { _ in
                    LinearKeyframe(-10,duration:0.06); LinearKeyframe(10,duration:0.08)
                    LinearKeyframe(-7,duration:0.08); LinearKeyframe(5,duration:0.08); LinearKeyframe(0,duration:0.08)
                }
                .onChange(of:fails,initial:true) { AccessibilityNotification.Announcement(error).post() }
                .sensoryFeedback(.error,trigger:fails)
        }
    }
}
struct Big: View {
    let label: String
    var enabled = true
    let tap: () -> Void
    var body: some View {
        Button(action:tap) { Text(label).frame(minHeight:32).action() }
            .buttonStyle(Press()).disabled(!enabled).opacity(enabled ? 1 : 0.45)
    }
}
struct Quiet: View {
    let label: String
    let tap: () -> Void
    var body: some View {
        Button(action:tap) {
            Text(label).fontWeight(.semibold).multilineTextAlignment(.center).padding(.horizontal,16)
                .frame(maxWidth:.infinity,minHeight:52).overlay { Capsule().stroke(Color.muted,lineWidth:1) }.contentShape(Capsule())
        }.buttonStyle(Press())
    }
}
struct Entry: ViewModifier {
    func body(content: Self.Content) -> some View {
        content.textFieldStyle(.plain).padding(16).overlay { RoundedRectangle(cornerRadius:14).stroke(Color.muted,lineWidth:1.5) }
    }
}
