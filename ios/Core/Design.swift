import SwiftUI

#if os(macOS)
typealias NativeImage = NSImage
#else
typealias NativeImage = UIImage
#endif

// Brand colors. Values and contrast rules are in MILESTONE.md.
extension Color {
    static let mango = Color(hex:0xFFB81C)
    /// Text on mango in both themes. White on mango is unreadable.
    static let onMango = Color(hex:0x2E1F00)
    static let ink = Color(light:0x2E1F00, dark:0xFFF3D6)
    static let muted = Color(light:0x6E5C40, dark:0xC9B793)
    static let surface = Color(light:0xFFFFFF, dark:0x1D1505)
    static let cream = Color(light:0xFFF6E0, dark:0x2C210C)
    static let line = Color(light:0xEADFC8, dark:0x4A3A1B)
    static let sambal = Color(light:0xD7371B, dark:0xFF7A5C)
    static let pandan = Color(light:0x1B7F47, dark:0x5CC98A)

    init(hex: UInt32) {
        self.init(.sRGB, red:Double(hex >> 16 & 255)/255, green:Double(hex >> 8 & 255)/255, blue:Double(hex & 255)/255)
    }
    init(light: UInt32, dark: UInt32) {
        #if os(macOS)
        self.init(nsColor: NSColor(name:nil) { NSColor(Color(hex:$0.bestMatch(from:[.aqua,.darkAqua]) == .darkAqua ? dark : light)) })
        #else
        self.init(uiColor: UIColor { UIColor(Color(hex:$0.userInterfaceStyle == .dark ? dark : light)) })
        #endif
    }
}

/// Shared springs, matching Motion in android/core.
enum Motion {
    static let snap = Animation.spring(response:0.3, dampingFraction:0.8)
    static let settle = Animation.spring(response:0.45, dampingFraction:0.85)
    static let pop = Animation.spring(response:0.5, dampingFraction:0.6)
}

struct Photo: View {
    let id: String
    var logo = false
    @MainActor private static let cache = NSCache<NSString, NativeImage>()

    private var photo: NativeImage? {
        if let cached = Self.cache.object(forKey:id as NSString) { return cached }
        guard let path = Bundle.main.path(forResource:id, ofType:logo ? "png" : "jpg"),
              let loaded = NativeImage(contentsOfFile:path) else { return nil }
        Self.cache.setObject(loaded, forKey:id as NSString)
        return loaded
    }

    var body: some View {
        GeometryReader { g in
            if let photo {
                #if os(macOS)
                let image = Image(nsImage: photo)
                #else
                let image = Image(uiImage: photo)
                #endif
                image
                .resizable().aspectRatio(contentMode:logo ? .fit : .fill)
                .frame(width:g.size.width,height:g.size.height).clipped()
                .accessibilityHidden(true)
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

/// A drawing from Art.xcassets. The macOS preview has no asset compiler, so it reads the SVG.
struct Art: View {
    let name: String
    var body: some View {
        #if os(macOS)
        Image(nsImage:Bundle.main.url(forResource:name,withExtension:"svg").flatMap { NSImage(contentsOf:$0) } ?? NSImage())
            .resizable().scaledToFit().accessibilityHidden(true)
        #else
        Image(name).resizable().scaledToFit().accessibilityHidden(true)
        #endif
    }
}

extension View {
    func panel() -> some View {
        padding(16).background(Color.cream,in:RoundedRectangle(cornerRadius:20))
    }
    func action() -> some View {
        font(.headline).foregroundStyle(Color.onMango).frame(maxWidth:.infinity).padding(14)
            .background(Color.mango,in:Capsule())
    }
}

/// Shrinks a card or button slightly under the finger.
struct Press: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var calm
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed && !calm ? 0.96 : 1)
            .opacity(configuration.isPressed && calm ? 0.7 : 1).animation(Motion.snap,value:configuration.isPressed)
    }
}

/// Brings a row in after the ones above it.
struct Settle: ViewModifier {
    let order: Int
    @State var shown: Bool
    @Environment(\.accessibilityReduceMotion) private var calm
    func body(content: Self.Content) -> some View {
        content.opacity(shown ? 1 : 0).offset(y:shown || calm ? 0 : 28)
            .onAppear {
                withAnimation(calm ? .easeOut(duration:0.2) : Motion.settle.delay(Double(min(order,5))*0.06)) { shown=true }
            }
    }
}

/// Fills an empty or failed screen.
struct Notice: View {
    let art, title, detail: String
    var body: some View {
        VStack(spacing:8) {
            Art(name:art).frame(maxWidth:300)
            Text(title).font(.title3.bold())
            Text(detail).foregroundStyle(Color.muted)
        }.multilineTextAlignment(.center).frame(maxWidth:.infinity)
    }
}

/// First screen of an app whose own screens are not built yet.
struct Welcome: View {
    let art, title, detail: String
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        ScrollView {
            VStack(spacing:16) {
                Wordmark().frame(width:150,height:58)
                Art(name:art).frame(maxWidth:420).scaleEffect(shown || calm ? 1 : 0.85)
                Text(title).font(.largeTitle.bold())
                Text(detail).foregroundStyle(Color.muted)
            }.multilineTextAlignment(.center).padding(24).frame(maxWidth:.infinity)
        }
        .defaultScrollAnchor(.center)
        .foregroundStyle(Color.ink).background(Color.surface.ignoresSafeArea())
        .onAppear { withAnimation(Motion.pop) { shown = true } }
    }
}
