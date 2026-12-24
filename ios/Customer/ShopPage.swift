import SwiftUI

/// A shop's page. The tapped photo grows into the header, which shrinks to a title bar on scroll.
struct ShopPage<Heart: View, Rows: View>: View {
    let shop: Shop
    let photos: Namespace.ID
    let back: () -> Void
    @ViewBuilder let heart: Heart
    @ViewBuilder let rows: Rows
    private let tall: CGFloat = 280
    /// 0 with the photo open, 1 once the title bar has replaced it.
    @State private var folded: CGFloat = 0
    /// Everything but the photo fades in, so the photo stays solid while it grows.
    @State private var open = false
    @Environment(\.accessibilityReduceMotion) private var calm

    var body: some View {
        ScrollView {
            VStack(spacing:0) {
                Photo(id:shop.art)
                    .matchedGeometryEffect(id:calm ? "" : shop.id,in:photos)
                    .frame(height:tall)
                    .visualEffect { [calm] photo, g in
                        let y = calm ? 0 : g.frame(in:.scrollView).minY
                        return photo.scaleEffect(max(1,1+y/g.size.height),anchor:.bottom).offset(y:max(0,-y)/2)
                    }
                    .onGeometryChange(for:CGFloat.self) { [tall] g in
                        min(1,max(0,(-g.frame(in:.scrollView).minY-tall+170)/60))
                    } action: { folded=$0 }
                VStack(alignment:.leading,spacing:16) { rows }
                    .padding(18).frame(maxWidth:650).frame(maxWidth:.infinity)
                    .background(Color.surface,in:UnevenRoundedRectangle(topLeadingRadius:26,topTrailingRadius:26))
                    .padding(.top,-26).opacity(open ? 1 : 0)
            }
        }
        .ignoresSafeArea(edges:.top)
        .overlay(alignment:.top) {
            HStack {
                Button(action:back) {
                    Image(systemName:"chevron.left").bold().frame(width:44,height:44).background(Color.surface,in:Circle())
                }.accessibilityLabel("Back")
                Text(shop.name).font(.headline).lineLimit(1).frame(maxWidth:.infinity).opacity(folded).accessibilityHidden(true)
                heart
            }
            .padding(.horizontal,18).padding(.vertical,6)
            .background(Color.surface.opacity(folded).ignoresSafeArea(edges:.top))
            .opacity(open ? 1 : 0)
        }
        .background(Color.surface.opacity(open ? 1 : 0).ignoresSafeArea())
        .onAppear { withAnimation(calm ? nil : Motion.settle) { open=true } }
    }
}
