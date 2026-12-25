import SwiftUI
import MapLibre

/// Foodify's own map: the shop, the customer's door, whoever carries the food and the line between them. Places are [lat, lng].
/// The pins and the line are drawn on the phone, so they still show when the streets cannot load.
struct LiveMap: View {
    let from, to: [Double]?
    var rider: [Double]? = nil
    var walks = false
    var path: [[Double]]? = nil
    var road: Bool? = nil
    var step: Double? = nil
    /// The food is on its way, so what is left of the line matters more than the shop.
    var going = false
    /// Roughly where the door is, for someone who may not see it yet. A wide circle, never a point.
    var area: [Double]? = nil
    /// Space covered by a sheet or buttons, which the pins stay clear of.
    var inset = EdgeInsets()
    /// A still picture inside a card lets the page scroll under the finger.
    var still = false
    @State private var following = true
    var body: some View {
        Streets(trip:.init(from:from,to:to,rider:rider,path:path ?? [],step:step,road:road == true,walks:walks,going:going,area:area),inset:inset,still:still,following:$following)
            .accessibilityElement(children:.ignore).accessibilityLabel(from == nil && to != nil ? "Map of your door" : area != nil ? "Map of this delivery. A shaded circle shows the rough area of the door." : "Map of this delivery")
            .background(Color.fill)
            .overlay(alignment:.bottom) {
                HStack(alignment:.bottom) {
                    Credits()
                    Spacer()
                    if !following {
                        Tool(icon:"scope",label:"Show the delivery",floats:true) { following = true }
                            .transition(Motion.calm ? .opacity : .scale(scale:0.8).combined(with:.opacity))
                    }
                }.padding(.horizontal,12).padding(.vertical,8).padding(inset).animation(Motion.quick,value:following)
            }
            // Somewhere new to go is worth moving the map for.
            .onChange(of:[from,to,area]) { following = true }.onChange(of:going) { following = true }
    }
}

private struct Credits: View {
    @Environment(\.openURL) private var open
    var body: some View {
        Button { open(URL(string:"https://www.openstreetmap.org/copyright")!) } label: {
            // Fixed size: a credit has to be there, not to be read with every order.
            Text("OpenFreeMap © OpenMapTiles\nData from OpenStreetMap").font(.system(size:11)).multilineTextAlignment(.leading).foregroundStyle(Color.muted)
                .padding(.horizontal,4).background(Color.surface.opacity(0.7),in:RoundedRectangle(cornerRadius:4))
        }.buttonStyle(.plain).accessibilityHint("Map credits")
    }
}

/// A map that moves under a pin in its middle, for pointing at a place exactly. It shows `at` until someone moves it.
/// Then it says where the pin is each time it rests, or nil while it is too far out to point at one door.
struct PinMap: View {
    let at: [Double]?
    let placed: ([Double]?) -> Void
    @State private var moving = false
    @State private var hand = Hand()
    var body: some View {
        Ground(at:at,hand:hand,moving:$moving,placed:placed)
            .accessibilityElement(children:.ignore).accessibilityLabel("Map with your pin in the middle")
            // For those who can't drag the map.
            .accessibilityAction(named:"Zoom in") { hand.closer() }
            .accessibilityAction(named:"Move the pin up") { hand.nudge(0,-1) }.accessibilityAction(named:"Move the pin down") { hand.nudge(0,1) }
            .accessibilityAction(named:"Move the pin left") { hand.nudge(-1,0) }.accessibilityAction(named:"Move the pin right") { hand.nudge(1,0) }
            .background(Color.fill)
            // The dot stays on the exact spot while the pin lifts off it.
            .overlay { Ellipse().fill(Color.ink.opacity(0.4)).frame(width:8,height:4) }
            .overlay {
                VStack(spacing:0) {
                    Image(systemName:"house.fill").font(.system(size:18,weight:.semibold)).foregroundStyle(Color.surface).frame(width:40,height:40)
                        .background(Color.ink,in:Circle()).padding(2).background(Color.surface,in:Circle()).shadow(color:.black.opacity(0.33),radius:4,y:2)
                    UnevenRoundedRectangle(bottomLeadingRadius:2,bottomTrailingRadius:2).fill(Color.ink).frame(width:3,height:12)
                }.offset(y:moving ? -38 : -28).animation(Motion.quick,value:moving).allowsHitTesting(false).accessibilityHidden(true)
            }
            .overlay(alignment:.bottomLeading) { Credits().padding(.horizontal,12).padding(.bottom,32) }
    }
}
private struct Ground: UIViewRepresentable {
    let at: [Double]?
    let hand: Hand
    @Binding var moving: Bool
    let placed: ([Double]?) -> Void
    func makeUIView(context: Context) -> MLNMapView {
        let map = Canvas.new(context.environment.colorScheme == .dark,close:19)
        map.delegate = hand
        hand.map = map
        return map
    }
    func updateUIView(_ map: MLNMapView,context: Context) {
        hand.moving = { moving = $0 }
        hand.placed = placed
        hand.look(at,dark:context.environment.colorScheme == .dark)
    }
}
@MainActor private final class Hand: NSObject, @preconcurrency MLNMapViewDelegate {
    weak var map: MLNMapView?
    var moving: (Bool) -> Void = { _ in }, placed: ([Double]?) -> Void = { _ in }
    private var seen: [Double]?, dark: Bool?, touched = false
    func look(_ at: [Double]?,dark: Bool) {
        guard let map else { return }
        if let now = self.dark, now != dark { map.styleURL = Driver.style(dark) }
        let first = self.dark == nil
        self.dark = dark
        guard let at, at != seen, !touched else { return }
        seen = at
        if first || Motion.calm { return map.setCenter(at.spot,zoomLevel:16.5,animated:false) }
        let camera = MLNMapCamera(lookingAtCenter:at.spot,altitude:MLNAltitudeForZoomLevel(16.5,0,at[0],map.bounds.size),pitch:0,heading:0)
        map.setCamera(camera,withDuration:0.9,animationTimingFunction:.init(name:.easeInEaseOut))
    }
    func closer() {
        guard let map else { return }
        touched = true
        map.setZoomLevel(map.zoomLevel+1,animated:!Motion.calm)
    }
    /// Moves the pin by a quarter of what is in view.
    func nudge(_ x: Double,_ y: Double) {
        guard let map else { return }
        touched = true
        map.setCenter(map.convert(.init(x:map.bounds.width*(0.5+x/4),y:map.bounds.height*(0.5+y/4)),toCoordinateFrom:map),animated:!Motion.calm)
    }
    func mapView(_ map: MLNMapView,regionWillChangeWith reason: MLNCameraChangeReason,animated: Bool) {
        if reason.byHand { touched = true; moving(true) }
    }
    func mapView(_ map: MLNMapView,regionDidChangeWith reason: MLNCameraChangeReason,animated: Bool) {
        guard touched else { return }
        moving(false)
        placed(map.zoomLevel >= 15 ? [map.centerCoordinate.latitude,map.centerCoordinate.longitude] : nil)
    }
}
private extension MLNCameraChangeReason {
    var byHand: Bool { !isDisjoint(with:[.gesturePan,.gesturePinch,.gestureZoomIn,.gestureZoomOut,.gestureOneFingerZoom]) }
}

private struct Route: Equatable {
    let from, to, rider: [Double]?
    let path: [[Double]]
    let step: Double?
    let road, walks, going: Bool
    let area: [Double]?
    /// Where the rider is, on the line if we know how far along they are.
    var place: [Double]? { step != nil && !path.isEmpty ? path.at(step!) : rider }
    /// The next leg: what has to stay in view.
    var leg: [[Double]] {
        if let place, let next = going ? to : from { return [place,next]+rim }
        return [from,to,place].compactMap { $0 }+path+rim
    }
    /// The edge of the area, about 700 m around its middle.
    var rim: [[Double]] {
        guard let area else { return [] }
        let r = 700/111_195.0
        return (0..<64).map { let a = Double($0)/32 * .pi; return [area[0]+r*sin(a),area[1]+r*cos(a)/cos(area[0] * .pi/180)] }
    }
}
private func mix(_ a: [Double],_ b: [Double],_ t: Double) -> [Double] { [a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t] }
private extension [[Double]] {
    /// The place on a path at a point number plus part of the way to the next.
    func at(_ n: Double) -> [Double] {
        let k = Swift.min(Swift.max(Int(n),0),count-1)
        return k == count-1 ? self[k] : mix(self[k],self[k+1],n-Double(k))
    }
    func part(_ a: Double,_ b: Double) -> [[Double]] {
        guard b > a else { return [] }
        let first = Int(a)+1
        return [at(a)]+self[first..<Swift.min(Swift.max(Int(b.rounded(.up)),first),count)]+[at(b)]
    }
}
private extension [Double] { var spot: CLLocationCoordinate2D { .init(latitude:self[0],longitude:self[1]) } }

private struct Streets: UIViewRepresentable {
    let trip: Route
    let inset: EdgeInsets
    let still: Bool
    @Binding var following: Bool
    func makeCoordinator() -> Driver { Driver() }
    func makeUIView(context: Context) -> MLNMapView {
        let map = Canvas.new(context.environment.colorScheme == .dark,close:17)
        map.moved = { [weak driver = context.coordinator] in driver?.frame() }
        map.isUserInteractionEnabled = !still
        map.delegate = context.coordinator
        context.coordinator.map = map
        return map
    }
    func updateUIView(_ map: MLNMapView,context: Context) {
        let driver = context.coordinator
        driver.left = { following = false }
        driver.take(trip,inset,still ? 28 : 44,following,dark:context.environment.colorScheme == .dark)
    }
    static func dismantleUIView(_ map: MLNMapView,coordinator: Driver) { coordinator.stop() }
}
private final class Canvas: MLNMapView {
    var moved: () -> Void = {}
    private var last = CGSize.zero
    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != last { last = bounds.size; moved() }
    }
    static func new(_ dark: Bool,close: Double) -> Canvas {
        let map = Canvas(frame:.zero,styleURL:Driver.style(dark))
        map.logoView.isHidden = true; map.attributionButton.isHidden = true; map.compassView.isHidden = true
        map.isRotateEnabled = false; map.isPitchEnabled = false
        map.automaticallyAdjustsContentInset = false
        map.maximumZoomLevel = close
        // Kuala Lumpur, until there is a place to look at.
        map.setCenter(.init(latitude:3.145,longitude:101.7),zoomLevel:11,animated:false)
        return map
    }
}
/// Moves the rider and the camera between one update and the next.
@MainActor private final class Driver: NSObject, @preconcurrency MLNMapViewDelegate {
    weak var map: MLNMapView?
    var left: () -> Void = {}
    private var trip: Route?
    private var inset = EdgeInsets(), edge = 44.0, following = true, dark = false
    private var puck: [Double]?, done: Double?
    /// Where the last glide began, and when.
    private var start: (puck: [Double],done: Double?,at: CFTimeInterval)?
    private var drawn = 0.0, drawing: CFTimeInterval?
    private var link: CADisplayLink?
    private var framed = false
    static func style(_ dark: Bool) -> URL? { Bundle.main.url(forResource:dark ? "map_dark" : "map_light",withExtension:"json") }

    func take(_ next: Route,_ inset: EdgeInsets,_ edge: Double,_ following: Bool,dark: Bool) {
        let old = trip
        let again = following && !self.following || inset != self.inset
        trip = next; self.inset = inset; self.edge = edge; self.following = following
        if dark != self.dark || old != nil && old!.walks != next.walks { self.dark = dark; map?.styleURL = Self.style(dark) }
        if old?.path != next.path { drawn = 0; drawing = nil }
        if old != next {
            // The rider glides for about the gap between two positions, so they keep moving until the next one.
            if let puck, let place = next.place, old?.place != place, !Motion.calm { start = (puck,old?.path == next.path ? done : nil,CACurrentMediaTime()) }
            else if start == nil || next.place == nil || Motion.calm { puck = next.place; done = next.step; start = nil }
        }
        if old != next || again { frame() }
        draw()
    }
    func stop() { link?.invalidate(); link = nil }

    // MARK: Drawing
    func mapView(_ map: MLNMapView,didFinishLoading style: MLNStyle) {
        let ink = UIColor(dark ? Color(hex:0xF5F4F2) : Color(hex:0x1A1917)), paper = UIColor(dark ? Color(hex:0x141312) : .white)
        for id in ["area","passed","arc","road","shop","home","rider"] where style.source(withIdentifier:id) == nil { style.addSource(MLNShapeSource(identifier:id,shape:nil)) }
        style.setImage(pin("storefront.fill",paper,ink,ink,34),forName:"shop")
        style.setImage(pin("house.fill",ink,paper,paper,34),forName:"home")
        style.setImage(pin(trip?.walks == true ? "figure.walk" : bike,UIColor(Color.mango),UIColor(Color.onMango),.white,44),forName:"rider")
        func line(_ id: String,_ source: String,_ color: UIColor,_ width: Double,_ more: (MLNLineStyleLayer) -> Void = { _ in }) {
            let l = MLNLineStyleLayer(identifier:"foodify-"+id,source:style.source(withIdentifier:source)!)
            l.lineColor = NSExpression(forConstantValue:color); l.lineWidth = NSExpression(forConstantValue:width)
            l.lineCap = NSExpression(forConstantValue:"round"); l.lineJoin = NSExpression(forConstantValue:"round")
            more(l)
            // Under the street names, so they stay readable.
            if let names = style.layer(withIdentifier:"street-name") { style.insertLayer(l,below:names) } else { style.addLayer(l) }
        }
        let shade = MLNFillStyleLayer(identifier:"foodify-area",source:style.source(withIdentifier:"area")!)
        shade.fillColor = NSExpression(forConstantValue:ink); shade.fillOpacity = NSExpression(forConstantValue:0.14)
        if let names = style.layer(withIdentifier:"street-name") { style.insertLayer(shade,below:names) } else { style.addLayer(shade) }
        line("rim","area",ink,1.5) { $0.lineOpacity = NSExpression(forConstantValue:0.5) }
        line("passed","passed",ink,5) { $0.lineOpacity = NSExpression(forConstantValue:0.25) }
        line("edge","road",paper,9)
        line("road","road",ink,5)
        // Dots, because this line is not the way to drive.
        line("arc","arc",ink,4) { $0.lineDashPattern = NSExpression(forConstantValue:[0,2]) }
        for id in ["shop","home","rider"] {
            let l = MLNSymbolStyleLayer(identifier:"foodify-"+id,source:style.source(withIdentifier:id)!)
            l.iconImageName = NSExpression(forConstantValue:id)
            l.iconAllowsOverlap = NSExpression(forConstantValue:true); l.iconIgnoresPlacement = NSExpression(forConstantValue:true)
            style.addLayer(l)
        }
        draw()
    }
    private func pin(_ icon: String,_ fill: UIColor,_ ink: UIColor,_ ring: UIColor,_ wide: Double) -> UIImage {
        let soft = 5.0
        let mid = wide/2+soft
        func disc(_ r: Double) -> CGRect { .init(x:mid-r,y:mid-r,width:r*2,height:r*2) }
        return UIGraphicsImageRenderer(size:.init(width:mid*2,height:mid*2)).image { g in
            g.cgContext.saveGState()
            g.cgContext.setShadow(offset:.init(width:0,height:1.5),blur:4,color:UIColor.black.withAlphaComponent(0.33).cgColor)
            ring.setFill(); g.cgContext.fillEllipse(in:disc(wide/2))
            g.cgContext.restoreGState()
            fill.setFill(); g.cgContext.fillEllipse(in:disc(wide/2-2))
            guard let mark = UIImage(systemName:icon,withConfiguration:UIImage.SymbolConfiguration(pointSize:wide*0.42,weight:.semibold))?.withTintColor(ink,renderingMode:.alwaysOriginal) else { return }
            mark.draw(at:.init(x:mid-mark.size.width/2,y:mid-mark.size.height/2))
        }
    }
    private func put(_ id: String,_ places: [[Double]]) {
        guard let source = map?.style?.source(withIdentifier:id) as? MLNShapeSource else { return }
        let spots = places.map(\.spot)
        if spots.isEmpty { source.shape = nil }
        else if spots.count == 1 { let p = MLNPointFeature(); p.coordinate = spots[0]; source.shape = p }
        else { source.shape = MLNPolylineFeature(coordinates:spots,count:UInt(spots.count)) }
    }
    private func draw() {
        guard let trip, map?.style?.source(withIdentifier:"rider") != nil else { return }
        put("shop",[trip.from].compactMap { $0 }); put("home",[trip.to].compactMap { $0 })
        let rim = trip.rim.map(\.spot)
        (map?.style?.source(withIdentifier:"area") as? MLNShapeSource)?.shape = rim.isEmpty ? nil : MLNPolygonFeature(coordinates:rim,count:UInt(rim.count))
        if drawn < 1 && drawing == nil { drawing = CACurrentMediaTime()+0.2 }
        tick()
        if start != nil || drawn < 1 {
            guard link == nil else { return }
            // A weak step in between, so the link does not keep the map alive.
            link = CADisplayLink(target:Beat { [weak self] in self?.tick() },selector:#selector(Beat.fire))
            link?.preferredFrameRateRange = .init(minimum:20,maximum:60,preferred:30)
            link?.add(to:.main,forMode:.common)
        }
    }
    private func tick() {
        guard let trip else { return }
        let now = CACurrentMediaTime()
        if let s = start, let place = trip.place {
            let t = min(1,(now-s.at)/5)
            done = s.done != nil && trip.step != nil ? s.done!+(trip.step!-s.done!)*t : trip.step
            puck = done != nil && s.done != nil && !trip.path.isEmpty ? trip.path.at(done!) : mix(s.puck,place,t)
            if t == 1 { start = nil }
        }
        if let from = drawing {
            let t = Motion.calm ? 1 : min(1,max(0,(now-from)/0.7))
            drawn = t < 0.5 ? 4*t*t*t : 1-pow(2-2*t,3)/2
            if t == 1 { drawing = nil }
        }
        put("rider",[puck].compactMap { $0 })
        if trip.path.count > 1 {
            let here = trip.going ? done ?? 0 : 0, end = Double(trip.path.count-1)*drawn
            put("passed",trip.path.part(0,min(here,end)))
            put(trip.road ? "road" : "arc",trip.path.part(here,end)); put(trip.road ? "arc" : "road",[])
        } else { for id in ["passed","road","arc"] { put(id,[]) } }
        if start == nil && drawing == nil { stop() }
    }

    // MARK: Camera
    /// Keeps the next leg in view until someone moves the map, and again once they ask for it.
    func frame() {
        guard let map, let leg = trip?.leg, !leg.isEmpty, following else { return }
        let pad = UIEdgeInsets(top:inset.top+edge,left:inset.leading+edge,bottom:inset.bottom+edge,right:inset.trailing+edge)
        // Stays as it was while the keyboard leaves no room for it.
        guard map.bounds.height-pad.top-pad.bottom >= 72, map.bounds.width-pad.left-pad.right >= 72 else { return }
        // A little around each place, so one place alone still shows its streets.
        let lat = leg.map { $0[0] }, lng = leg.map { $0[1] }
        let around = MLNCoordinateBounds(sw:.init(latitude:lat.min()!-0.0012,longitude:lng.min()!-0.0012),ne:.init(latitude:lat.max()!+0.0012,longitude:lng.max()!+0.0012))
        let camera = map.cameraThatFitsCoordinateBounds(around,edgePadding:pad)
        map.setCamera(camera,withDuration:!framed || Motion.calm ? 0 : 0.9,animationTimingFunction:.init(name:.easeInEaseOut),edgePadding:pad)
        framed = true
    }
    func mapView(_ map: MLNMapView,regionWillChangeWith reason: MLNCameraChangeReason,animated: Bool) {
        if reason.byHand { left() }
    }
}
@MainActor private final class Beat {
    let run: () -> Void
    init(_ run: @escaping () -> Void) { self.run = run }
    @objc func fire() { run() }
}

/// A map with a sheet over it. The sheet rises as far as its content needs, up to half the screen, and drags open from there.
struct MapSheet<M: View, T: View, C: View, S: View>: View {
    /// What the sheet is about. Something new starts closed, so it never covers the map.
    let about: String
    @ViewBuilder let map: (EdgeInsets) -> M
    @ViewBuilder let top: T
    @ViewBuilder let controls: C
    @ViewBuilder let sheet: S
    @State private var tall = 0.0
    @State private var open = false
    /// How far a finger has lifted it.
    @State private var lift = 0.0
    private let handle = 24.0
    var body: some View {
        VStack(spacing:0) {
            GeometryReader { g in
                let half = (g.size.height+g.safeAreaInsets.top)*0.52
                let rest = tall == 0 ? half : min(half,tall+handle)
                let full = max(rest,min(g.size.height-8,tall+handle))
                let more = full > rest+1
                ZStack(alignment:.bottom) {
                    map(.init(top:g.safeAreaInsets.top+48,leading:0,bottom:rest+g.safeAreaInsets.bottom,trailing:0)).ignoresSafeArea()
                    top.padding(.horizontal,16).padding(.top,8).frame(maxWidth:.infinity,maxHeight:.infinity,alignment:.topTrailing)
                    VStack(spacing:0) {
                        Button { withAnimation(Motion.move) { open.toggle() } } label: {
                            Capsule().fill(more ? Color.line : .clear).frame(width:36,height:4).frame(maxWidth:.infinity).frame(height:handle).contentShape(Rectangle())
                        }.disabled(!more).accessibilityHidden(!more).accessibilityLabel(open ? "Show less" : "Show more")
                        ScrollView {
                            VStack(alignment:.leading,spacing:16) { sheet }.padding(.horizontal,16).padding(.bottom,16).frame(maxWidth:.infinity,alignment:.leading)
                                .onGeometryChange(for:Double.self) { $0.size.height } action: { tall = $0 }
                                // Pulling down on the open sheet lowers it again.
                                .onGeometryChange(for:Bool.self) { $0.frame(in:.scrollView).minY > 48 } action: { if $0 { withAnimation(Motion.move) { open = false } } }
                        }.scrollDisabled(!open).scrollIndicators(open ? .automatic : .hidden)
                    }
                    .frame(height:min(full,max(rest,(open ? full : rest)+lift)))
                    .frame(maxWidth:650)
                    .background { UnevenRoundedRectangle(topLeadingRadius:24,topTrailingRadius:24).fill(Color.surface).ignoresSafeArea(edges:.bottom).shadow(color:.black.opacity(0.16),radius:12,y:-2).mask { Rectangle().padding(.top,-40).ignoresSafeArea(edges:.bottom) } }
                    .gesture(DragGesture(minimumDistance:8,coordinateSpace:.global).onChanged { if more { lift = -$0.translation.height } }.onEnded { drag in
                        // Goes where the throw would land.
                        let to = (open ? full : rest)-drag.predictedEndTranslation.height
                        withAnimation(Motion.quick) { if more { open = to > (rest+full)/2 }; lift = 0 }
                    })
                    .animation(Motion.move,value:rest)
                }
            }
            if C.self != EmptyView.self { Dock { controls } }
        }
        .background(Color.surface.ignoresSafeArea())
        .onChange(of:about) { withAnimation(Motion.move) { open = false; lift = 0 } }
    }
}
