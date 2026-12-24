import SwiftUI
import MapKit

extension Content {
    /// One order, live. Every scene follows the status the server reports.
    func tracking(_ o: Order) -> some View {
        let shop = m.shops.first { $0.id == o.shop }
        let name = shop?.name ?? o.shop
        let stages = o.stages
        let now = stages.firstIndex(of:o.status) ?? 0
        let (title,detail) = headline(o,name,shop?.area ?? "")
        return ScrollView {
            VStack(alignment:.leading,spacing:18) {
                Button("‹ Orders") { go(3) }.frame(minHeight:44)
                VStack(alignment:.leading,spacing:6) {
                    Text(title).font(.largeTitle.bold())
                    Text(detail).foregroundStyle(Color.muted)
                }.id(o.status).transition(.opacity).accessibilityElement(children:.combine)
                Scene(order:o).id(o.status).transition(calm ? .opacity : .scale(scale:0.9).combined(with:.opacity))
                if o.status != "Cancelled" {
                    VStack(alignment:.leading,spacing:8) {
                        HStack(spacing:4) {
                            ForEach(stages.indices,id:\.self) { k in
                                Capsule().fill(Color.line).overlay {
                                    Capsule().fill(Color.pandan).scaleEffect(x:k <= now ? 1 : 0,anchor:.leading)
                                }.frame(height:7).clipShape(Capsule())
                            }
                        }.accessibilityHidden(true)
                        Text("Step \(now+1) of \(stages.count) · \(o.status)").font(.subheadline).foregroundStyle(Color.muted)
                    }
                }
                VStack(alignment:.leading,spacing:12) {
                    HStack(spacing:12) {
                        Photo(id:o.shop).frame(width:68,height:60).clipShape(RoundedRectangle(cornerRadius:15))
                        VStack(alignment:.leading,spacing:4) {
                            Text(name).font(.headline)
                            Text("#\(o.id.prefix(8))").font(.caption)
                        }
                    }
                    if let rider = o.riderName { Label("Rider: "+rider,systemImage:"person.fill") }
                    Text(o.summary)
                    Text((o.pickup ? "Pickup" : "Delivery")+" · "+rm(o.total)).bold()
                    actions(o)
                }.frame(maxWidth:.infinity,alignment:.leading).panel().disabled(m.busy)
            }.padding(18).frame(maxWidth:650).frame(maxWidth:.infinity)
            .animation(calm ? .easeOut(duration:0.2) : Motion.settle,value:o.status)
        }
        .refreshable { await m.refresh() }
        .background(Color.surface.ignoresSafeArea())
        .sensoryFeedback(trigger:o.status) { _,new in new == "Completed" ? .success : .impact }
    }
    private func headline(_ o: Order,_ shop: String,_ area: String) -> (String,String) {
        switch o.status {
        case "Received": ("Order sent","Waiting for \(shop) to accept it.")
        case "Preparing": ("Cooking now","\(shop) is making your food.")
        case "Ready": o.pickup ? ("Ready to collect","Show order #\(o.id.prefix(8)) at \(shop), \(area).")
            : ("Packed and ready",o.riderName.map { "\($0) is collecting your food." } ?? "Waiting for a rider.")
        case "On the way": ("On the way","\(o.riderName ?? shop) is bringing your food.")
        case "Completed": ("Enjoy your food",o.pickup ? "Your order was collected." : "Your order was delivered.")
        default: ("Order cancelled","There is nothing to pay.")
        }
    }
}

private struct Scene: View {
    let order: Order
    var body: some View {
        Group {
            switch order.status {
            case "Received": Drift { Art(name:"shop-open") }
            case "Preparing": Art(name:"shop-kitchen").overlay { Steam() }
            case "Ready": Drift { Art(name:order.pickup ? "shop-open" : "rider-pickup") }
            case "On the way":
                if let lat = order.lat, let lng = order.lng { RiderMap(place:.init(latitude:lat,longitude:lng)) }
                else { Ride() }
            case "Completed": Art(name:"order-delivered")
            default: Art(name:"order-cancelled")
            }
        }.frame(maxWidth:.infinity).frame(height:270)
    }
}

/// Runs a looping drawing. It stands still with reduced motion.
private struct Loop<V: View>: View {
    @ViewBuilder let draw: (Double) -> V
    @State private var start = Date.now
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        TimelineView(.animation(paused:calm)) { t in draw(calm ? 0 : t.date.timeIntervalSince(start)) }
    }
}

private struct Drift<V: View>: View {
    @ViewBuilder let art: V
    var body: some View { Loop { t in art.offset(y:sin(t*1.6)*4) } }
}

/// Steam rising from the wok in shop-kitchen, which is drawn on an 800 by 600 page.
private struct Steam: View {
    var body: some View {
        Loop { t in
            Canvas { page, size in
                let unit = min(size.width/800,size.height/600)
                page.translateBy(x:(size.width-800*unit)/2,y:(size.height-600*unit)/2)
                page.scaleBy(x:unit,y:unit)
                for k in 0..<4 {
                    let life = (t/2.4+Double(k)/4).truncatingRemainder(dividingBy:1)
                    let x = 214+Double(k)*20+sin(life*6+Double(k))*7, y = 300-life*130
                    var wisp = Path()
                    wisp.move(to:.init(x:x,y:y))
                    wisp.addCurve(to:.init(x:x,y:y-46),control1:.init(x:x-14,y:y-16),control2:.init(x:x+14,y:y-28))
                    page.opacity = sin(life * .pi)*0.8
                    page.stroke(wisp,with:.color(.white),style:.init(lineWidth:7,lineCap:.round))
                }
            }
        }.accessibilityHidden(true)
    }
}

/// The scooter from ride-scooter and ride-wheel, drawn on a 340 by 300 page.
private struct Scooter: View {
    var gone = 0.0, bob = 0.0
    var body: some View {
        GeometryReader { g in
            let unit = g.size.width/340
            ForEach([108.0,294.0],id:\.self) { x in
                Art(name:"ride-wheel").rotationEffect(.radians(gone/33))
                    .frame(width:66*unit,height:66*unit).position(x:x*unit,y:259*unit)
            }
            Art(name:"ride-scooter").offset(y:bob*unit)
        }.aspectRatio(340/300,contentMode:.fit)
    }
}

/// Shown when the rider has not shared a position. It is a scene, not a map.
private struct Ride: View {
    var body: some View {
        GeometryReader { g in
            let ground = g.size.height-34, wide = ground*0.8*800/260, scooter = min(210,g.size.width*0.55)
            // Road units per point, so the wheels roll at the speed the road passes.
            let unit = 340/scooter
            Loop { t in
                let gone = t*130
                ZStack(alignment:.topLeading) {
                    ForEach(0..<Int(g.size.width/wide)+2,id:\.self) { k in
                        Art(name:"ride-street").frame(width:wide,height:ground*0.8)
                            .offset(x:Double(k)*wide-(gone*0.45).truncatingRemainder(dividingBy:wide),y:ground*0.2)
                    }
                    Color(hex:0x523700).frame(height:34).offset(y:ground)
                    ForEach(0..<Int(g.size.width/70)+2,id:\.self) { k in
                        Capsule().fill(Color.mango).frame(width:38,height:4)
                            .offset(x:Double(k)*70-gone.truncatingRemainder(dividingBy:70),y:ground+20)
                    }
                    Scooter(gone:gone*unit,bob:sin(t*9)*2)
                        .frame(width:scooter).offset(x:(g.size.width-scooter)/2,y:ground+12-scooter*300/340)
                }
            }
        }
        .background(Color(hex:0xFFF6E0)).clipShape(RoundedRectangle(cornerRadius:22)).accessibilityHidden(true)
    }
}

/// Keeps the rider in the middle and glides the map between reported positions.
private struct RiderMap: View {
    let place: CLLocationCoordinate2D
    @State private var camera: MapCameraPosition
    @State private var last = Date.now
    @State private var left = false
    @Environment(\.accessibilityReduceMotion) private var calm
    init(place: CLLocationCoordinate2D) {
        self.place = place
        _camera = State(initialValue:Self.view(place))
    }
    static func view(_ p: CLLocationCoordinate2D) -> MapCameraPosition {
        .region(.init(center:p,latitudinalMeters:900,longitudinalMeters:900))
    }
    var body: some View {
        Map(position:$camera,interactionModes:[]).mapStyle(.standard(pointsOfInterest:.excludingAll))
            .overlay {
                Scooter().frame(width:64).padding(12).background(Color(hex:0xFFF6E0),in:Circle())
                    .overlay { Circle().stroke(Color.mango,lineWidth:4) }
                    .scaleEffect(x:left ? -1 : 1).shadow(radius:5,y:3)
            }
            .clipShape(RoundedRectangle(cornerRadius:22))
            .accessibilityElement(children:.ignore).accessibilityLabel("Map following your rider")
            .onChange(of:[place.latitude,place.longitude]) { old,new in
                // Take as long as the last gap between positions, so the rider keeps moving until the next one.
                let gap = min(10,max(1,Date.now.timeIntervalSince(last)))
                last = .now
                if abs(new[1]-old[1]) > 0.00002 { left = new[1] < old[1] }
                let far = MKMapPoint(place).distance(to:.init(.init(latitude:old[0],longitude:old[1]))) > 3000
                withAnimation(calm || far ? nil : .linear(duration:gap)) { camera=Self.view(place) }
            }
    }
}
