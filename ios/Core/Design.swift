import SwiftUI

/// Plain neutrals and one accent, the same on Android. Values, contrast and when to use each are in MILESTONE.md.
extension Color {
    static let mango = Color(hex:0xFFB81C)
    /// Text on mango in both themes. White on mango is unreadable.
    static let onMango = Color(hex:0x1A1917)
    static let ink = Color(light:0x1A1917, dark:0xF5F4F2)
    static let muted = Color(light:0x6B6862, dark:0xA8A49C)
    static let surface = Color(light:0xFFFFFF, dark:0x141312)
    static let fill = Color(light:0xF5F4F2, dark:0x211F1D)
    static let line = Color(light:0xE6E4E0, dark:0x35322E)
    static let danger = Color(light:0xC8321A, dark:0xFF7A5C)
    static let good = Color(light:0x1B7F47, dark:0x5CC98A)

    init(hex: UInt32) {
        self.init(.sRGB, red:Double(hex >> 16 & 255)/255, green:Double(hex >> 8 & 255)/255, blue:Double(hex & 255)/255)
    }
    init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { UIColor(Color(hex:$0.userInterfaceStyle == .dark ? dark : light)) })
    }
}

/// Every size of text, on Apple's own scale so it follows the size set on the phone.
extension Font {
    static let display = Font.system(.largeTitle,weight:.bold)
    static let heading = Font.system(.title2,weight:.bold)
    static let head = Font.system(.title3,weight:.semibold)
    static let strong = Font.headline
    static let label = Font.system(.subheadline,weight:.medium)
    static let small = Font.footnote
}

/// Springs that settle without bouncing. Nothing loops, and nothing moves only to decorate.
@MainActor enum Motion {
    /// Asked for on the phone. Things then change place with a short fade.
    static var calm: Bool { UIAccessibility.isReduceMotionEnabled }
    /// Things that change place or size.
    static var move: Animation { calm ? .linear(duration:0.1) : .smooth(duration:0.35) }
    /// Small controls under a finger.
    static var quick: Animation { calm ? .linear(duration:0.1) : .snappy(duration:0.25) }
    /// Colour and opacity.
    static var fade: Animation { .linear(duration:0.2) }
    /// The old content is gone before the new one shows, so the two never blur together.
    static var through: AnyTransition {
        .asymmetric(insertion:.opacity.animation(.linear(duration:0.21).delay(0.09)),removal:.opacity.animation(.linear(duration:0.09)))
    }
    /// Up from the edge it belongs to.
    static var rise: AnyTransition { calm ? .opacity : .move(edge:.bottom).combined(with:.opacity) }
}

/// Swaps its content when the key changes.
struct Swap<V: View>: View {
    let key: String
    var alignment = Alignment.topLeading
    @ViewBuilder let content: V
    var body: some View {
        ZStack(alignment:alignment) { content.id(key).transition(Motion.through) }.animation(Motion.move,value:key)
    }
}

/// A photo that ships with the app, or one a shop added, which is kept on the phone after the first look.
struct Photo: View {
    let id: String
    var logo = false
    @State private var fetched: UIImage?
    @MainActor private static let cache = NSCache<NSString, UIImage>()

    private var photo: UIImage? {
        if let cached = Self.cache.object(forKey:id as NSString) { return cached }
        guard let path = Bundle.main.path(forResource:id, ofType:logo ? "png" : "jpg"),
              let loaded = UIImage(contentsOfFile:path) else { return nil }
        Self.cache.setObject(loaded, forKey:id as NSString)
        return loaded
    }

    var body: some View {
        GeometryReader { g in
            if let photo = photo ?? fetched {
                Image(uiImage:photo)
                    .resizable().aspectRatio(contentMode:logo ? .fit : .fill)
                    .frame(width:g.size.width,height:g.size.height).clipped()
                    .accessibilityHidden(true).transition(.opacity)
            } else { Color.fill }
        }
        .task(id:id) {
            fetched = nil
            guard !logo, photo == nil, let url = URL(string:API.base+"photo/"+id) else { return }
            while !Task.isCancelled {
                if let (data,_) = try? await URLSession.shared.data(from:url), let image = UIImage(data:data) {
                    Self.cache.setObject(image,forKey:id as NSString)
                    withAnimation(Motion.fade) { fetched = image }
                    return
                }
                try? await Task.sleep(for:.seconds(5))
            }
        }
    }
}

struct Wordmark: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        Photo(id:scheme == .dark ? "foodify_light" : "foodify",logo:true)
            .accessibilityElement(children:.ignore).accessibilityLabel("Foodify")
    }
}

/// A drawing from Art.xcassets.
struct Art: View {
    let name: String
    var body: some View { Image(name).resizable().scaledToFit().accessibilityHidden(true) }
}

/// Cards and photos.
let round = RoundedRectangle(cornerRadius:16)
/// Things inside a card, and fields.
let soft = RoundedRectangle(cornerRadius:12)
extension View {
    func panel() -> some View {
        padding(16).frame(maxWidth:.infinity,alignment:.leading).overlay { round.stroke(Color.line,lineWidth:1) }
    }
    /// What every screen shares.
    func app() -> some View {
        foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea()).buttonStyle(.plain).tint(Color.ink)
    }
    /// The photo of a card grows into the page it opens. Before iOS 18 the page slides in.
    @ViewBuilder func grows(_ id: String,_ space: Namespace.ID) -> some View {
        if #available(iOS 18.0,*) { matchedTransitionSource(id:id,in:space) } else { self }
    }
    @ViewBuilder func grown(_ id: String,_ space: Namespace.ID) -> some View {
        if #available(iOS 18.0,*) { navigationTransition(.zoom(sourceID:id,in:space)) } else { self }
    }
}
