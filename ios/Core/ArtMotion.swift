import SwiftUI

/// One picture from design/illustrations in motion. build.py writes the same file for both apps, ArtMotion.kt plays it on Android.
/// It holds still layers inside a tree of named parts. Layers are painted once, after that only the parts move.
struct ArtScene: Decodable, Sendable {
    struct Part: Decodable, Sendable { let at: [Double]; let tile: Double; let moves: [Move] }
    struct Move: Decodable, Sendable {
        let of: String, start: Double, every: Double, times: [Double], to: [Double], ease: String
        /// The change from the still picture at a moment. Before its start a move holds its first value.
        func value(_ clock: Double) -> Double {
            var t = max(0,clock-start)
            if every > 0 { t = t.truncatingRemainder(dividingBy:every) }
            guard let next = times.firstIndex(where:{ $0 > t }) else { return to[to.count-1] }
            if next == 0 { return to[0] }
            let x = (t-times[next-1])/(times[next]-times[next-1]), e: Double
            switch ease.utf8[ease.utf8.index(ease.utf8.startIndex,offsetBy:next)] {
            case UInt8(ascii:"o"): e = 1-pow(1-x,3)
            case UInt8(ascii:"i"): e = x*x
            case UInt8(ascii:"b"): e = 1+2.7*pow(x-1,3)+1.7*pow(x-1,2)
            case UInt8(ascii:"l"): e = x
            default: e = x*x*(3-2*x)
            }
            return to[next-1]+(to[next]-to[next-1])*e
        }
    }
    /// A part, a clip, a still layer or one shape: whichever keys the file has.
    struct Node: Decodable, Sendable {
        let part, clip, d, f, s: String?, w, o: Double?, box: [Double]?, still: [Node]?, `in`: [Node]?
    }
    let w, h: Double, parts: [String:Part], `in`: [Node]

    static func file(_ name: String) -> URL? { Bundle.main.url(forResource:name,withExtension:"json") }

    /// Paints every still layer, in drawing order. Runs off the main thread.
    func paint(_ scale: Double) -> [CGImage?] {
        func walk(_ nodes: [Node]) -> [CGImage?] { nodes.flatMap { $0.still != nil ? [paint($0,scale)] : walk($0.in ?? []) } }
        return walk(self.in)
    }
    private func paint(_ node: Node, _ scale: Double) -> CGImage? {
        let r = Self.place(node.box!,scale)
        guard let c = CGContext(data:nil,width:Int(r.width),height:Int(r.height),bitsPerComponent:8,bytesPerRow:0,space:CGColorSpace(name:CGColorSpace.sRGB)!,
                                bitmapInfo:CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) else { return nil }
        c.concatenate(.init(a:scale,b:0,c:0,d:-scale,tx:-r.minX,ty:r.maxY))
        c.setLineCap(.round); c.setLineJoin(.round)
        node.still!.forEach { draw($0,c) }
        return c.makeImage()
    }
    private func draw(_ n: Node, _ c: CGContext) {
        guard let d = n.d else {
            c.saveGState(); c.addPath(Self.path(n.clip!)); c.clip(); n.in!.forEach { draw($0,c) }; c.restoreGState(); return
        }
        let path = Self.path(d)
        if let f = n.f { c.setFillColor(Self.color(f,n.o ?? 1)); c.addPath(path); c.fillPath() }
        if let s = n.s { c.setStrokeColor(Self.color(s,n.o ?? 1)); c.setLineWidth(n.w ?? 1); c.addPath(path); c.strokePath() }
    }
    /// A layer's frame in whole pixels, so a layer at rest is as sharp as the still picture.
    static func place(_ box: [Double], _ scale: Double) -> CGRect {
        let x = (box[0]*scale).rounded(.down), y = (box[1]*scale).rounded(.down)
        return .init(x:x,y:y,width:((box[0]+box[2])*scale).rounded(.up)-x,height:((box[1]+box[3])*scale).rounded(.up)-y)
    }
    private static func color(_ hex: String, _ alpha: Double) -> CGColor {
        let v = Int(hex.dropFirst(),radix:16) ?? 0
        return .init(srgbRed:Double(v >> 16)/255,green:Double(v >> 8 & 255)/255,blue:Double(v & 255)/255,alpha:alpha)
    }
    /// build.py writes only M, L, C and Z, with every number in full.
    static func path(_ d: String) -> CGPath {
        let path = CGMutablePath()
        d.withCString { start in
            var at: UnsafeMutablePointer<CChar>? = .init(mutating:start)
            func point() -> CGPoint { let x = strtod(at!,&at), y = strtod(at!,&at); return .init(x:x,y:y) }
            while let letter = at?.pointee, letter != 0 {
                at! += 1
                switch UInt8(letter) {
                case UInt8(ascii:"M"): path.move(to:point())
                case UInt8(ascii:"L"): path.addLine(to:point())
                case UInt8(ascii:"C"): let a = point(), b = point(); path.addCurve(to:point(),control1:a,control2:b)
                default: path.closeSubpath()
                }
            }
        }
        return path
    }
}

/// The scene as Core Animation layers. The parts get a new place each frame, the graphics chip does the rest.
final class ArtStage {
    let root = CALayer()
    private let parts: [(layer: CALayer, part: ArtScene.Part, x: Double, y: Double)]
    private let unit: Double
    private var last: [[Double]]

    init(_ scene: ArtScene, _ images: [CGImage?], scale: Double, screen: Double) {
        var parts: [(layer: CALayer, part: ArtScene.Part, x: Double, y: Double)] = []
        let unit = scale/screen
        func grow(_ nodes: [ArtScene.Node], _ parent: CALayer, _ images: inout ArraySlice<CGImage?>) {
            for n in nodes {
                let layer = CALayer()
                if let box = n.box {
                    let r = ArtScene.place(box,scale)
                    layer.frame = .init(x:r.minX/screen,y:r.minY/screen,width:r.width/screen,height:r.height/screen)
                    layer.contents = images.popFirst() ?? nil
                } else if let clip = n.clip {
                    let mask = CAShapeLayer(); var size = CGAffineTransform(scaleX:unit,y:unit)
                    mask.path = ArtScene.path(clip).copy(using:&size); layer.mask = mask
                }
                let part = n.part.flatMap { scene.parts[$0] }
                if let part { parts.append((layer,part,part.at[0]*unit,part.at[1]*unit)) }
                if let kids = n.in {
                    // A tile is there twice, from the same images, so it can pass by without a gap.
                    if let part, part.tile > 0 { let copy = CALayer(); copy.position.x = part.tile*unit; var same = images; grow(kids,copy,&same); layer.addSublayer(copy) }
                    grow(kids,layer,&images)
                }
                parent.addSublayer(layer)
            }
        }
        // Passing streets are wider than the picture. Other scenes may drop things in from above it.
        root.bounds.size = .init(width:scene.w*unit,height:scene.h*unit); root.anchorPoint = .zero
        root.masksToBounds = scene.parts.values.contains { $0.tile > 0 }
        var left = images[...]
        grow(scene.in,root,&left)
        self.parts = parts; self.unit = unit; last = parts.map { _ in [] }
        move(0)
    }
    func move(_ clock: Double) {
        CATransaction.begin(); CATransaction.setDisableActions(true); defer { CATransaction.commit() }
        for (i,p) in parts.enumerated() {
            var x = 0.0, y = 0.0, r = 0.0, sx = 1.0, sy = 1.0, o = 1.0
            for m in p.part.moves {
                let v = m.value(clock)
                switch m.of { case "x": x += v; case "y": y += v; case "r": r += v; case "sx": sx += v; case "sy": sy += v; default: o += v }
            }
            let now = [x,y,r,sx,sy,o]
            if last[i] == now { continue } // At rest there is nothing to redraw.
            last[i] = now
            p.layer.setAffineTransform(CGAffineTransform(translationX:p.x+x*unit,y:p.y+y*unit).rotated(by:r * .pi/180).scaledBy(x:max(sx,0.001),y:max(sy,0.001)).translatedBy(x:-p.x,y:-p.y))
            p.layer.opacity = Float(min(1,max(0,o)))
        }
    }
}

// MARK: - The view

/// The moving picture, or the still one when Reduce Motion is on or there is no motion file.
struct ArtMotion: View {
    let name: String
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        let still = Image(name).resizable().scaledToFit()
        if !calm, let file = ArtScene.file(name) { still.hidden().overlay { Player(file:file).id(name) } } else { still }
    }
    private struct Player: UIViewRepresentable {
        let file: URL
        func makeUIView(context: Context) -> ArtView { .init(file) }
        func updateUIView(_ view: ArtView, context: Context) {}
    }
}

final class ArtView: UIView {
    private let file: URL
    private var stage: ArtStage?, link: CADisplayLink?, painted = CGSize.zero, clock = 0.0, last = 0.0

    init(_ file: URL) { self.file = file; super.init(frame:.zero); isUserInteractionEnabled = false }
    required init?(coder: NSCoder) { nil }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0, bounds.size != painted else { return }
        painted = bounds.size
        let file = file, size = bounds.size, screen = Double(traitCollection.displayScale)
        Task { [weak self] in
            let done = await Task.detached(priority:.userInitiated) { () -> (ArtScene,[CGImage?],Double)? in
                guard let data = try? Data(contentsOf:file), let scene = try? JSONDecoder().decode(ArtScene.self,from:data) else { return nil }
                let scale = min(size.width/scene.w,size.height/scene.h)*screen
                return (scene,scene.paint(scale),scale)
            }.value
            guard let self, let done, self.painted == size else { return }
            self.stage?.root.removeFromSuperlayer()
            let stage = ArtStage(done.0,done.1,scale:done.2,screen:screen)
            stage.root.position = .init(x:((size.width*screen-done.0.w*done.2)/2).rounded()/screen,y:((size.height*screen-done.0.h*done.2)/2).rounded()/screen)
            stage.move(self.clock)
            self.layer.addSublayer(stage.root); self.stage = stage
        }
    }
    /// Off the window there is no clock. In the background the system stops it.
    override func didMoveToWindow() {
        super.didMoveToWindow()
        link?.invalidate(); link = nil; last = 0
        guard window != nil else { return }
        link = CADisplayLink(target:self,selector:#selector(tick))
        link?.preferredFrameRateRange = .init(minimum:30,maximum:60,preferred:60)
        link?.add(to:.main,forMode:.common)
    }
    @objc private func tick(_ link: CADisplayLink) {
        defer { last = link.timestamp }
        guard let stage, let window, last > 0, convert(bounds,to:nil).intersects(window.bounds) else { return }
        clock += min(link.timestamp-last,0.05) // A pause or a slow moment never skips a movement.
        stage.move(clock)
    }
}
