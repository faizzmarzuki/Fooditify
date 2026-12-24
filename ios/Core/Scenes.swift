import SwiftUI

/// Runs a looping drawing. It stands still with reduced motion.
struct Loop<V: View>: View {
    @ViewBuilder let draw: (Double) -> V
    @State private var start = Date.now
    @Environment(\.accessibilityReduceMotion) private var calm
    var body: some View {
        TimelineView(.animation(paused:calm)) { t in draw(calm ? 0 : t.date.timeIntervalSince(start)) }
    }
}

struct Drift<V: View>: View {
    @ViewBuilder let art: V
    var body: some View { Loop { t in art.offset(y:sin(t*1.6)*4) } }
}

/// The scooter from ride-scooter and ride-wheel, drawn on a 340 by 300 page.
struct Scooter: View {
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

/// A scene, not a map: the road passes and the wheels roll at the same speed.
struct Ride: View {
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

/// Steam rising from the wok in shop-kitchen, which is drawn on an 800 by 600 page.
struct Steam: View {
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
