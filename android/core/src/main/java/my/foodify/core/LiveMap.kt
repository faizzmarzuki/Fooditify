@file:OptIn(ExperimentalMaterial3Api::class)
package my.foodify.core

import android.content.Context
import android.graphics.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.*
import org.maplibre.android.geometry.*
import org.maplibre.android.maps.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*
import org.maplibre.geojson.Point
import kotlin.math.*

private fun mix(a:List<Double>,b:List<Double>,t:Double)=listOf(a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t)
/** The place on a path at a point number plus part of the way to the next. */
private fun List<List<Double>>.at(n:Double):List<Double>{ val k=n.toInt().coerceIn(0,lastIndex);return if(k==lastIndex) last() else mix(this[k],this[k+1],n-k) }
private fun List<List<Double>>.part(from:Double,to:Double)=if(to<=from) emptyList() else listOf(at(from))+subList(from.toInt()+1,ceil(to).toInt().coerceIn(from.toInt()+1,size))+listOf(at(to))
private val List<Double>.point get()=Point.fromLngLat(this[1],this[0])
private fun Style.draw(id:String,places:List<List<Double>>)=getSourceAs<GeoJsonSource>(id)!!.setGeoJson(when(places.size){
    0->FeatureCollection.fromFeatures(emptyList())
    1->FeatureCollection.fromFeature(Feature.fromGeometry(places[0].point))
    else->FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(places.map { it.point })))
})

/** A ring about 700 m around a place. */
private fun ring(mid:List<Double>)=(0..48).map { k-> val turn=k*PI/24;listOf(mid[0]+.0063*sin(turn),mid[1]+.0063*cos(turn)/cos(Math.toRadians(mid[0]))) }

/**
 * Foodify's own map: the shop, the customer's door, whoever carries the food and the line between them. Places are [lat, lng].
 * The pins and the line are drawn on the phone, so they still show when the streets cannot load.
 */
@Composable fun LiveMap(from:List<Double>?,to:List<Double>?,modifier:Modifier=Modifier,rider:List<Double>?=null,walks:Boolean=false,
    path:List<List<Double>> = emptyList(),road:Boolean=false,step:Double?=null,
    /** The food is on its way, so what is left of the line matters more than the shop. */
    going:Boolean=false,
    /** Space covered by a sheet or buttons, which the pins stay clear of. */
    inset:PaddingValues=PaddingValues(),
    /** A still picture inside a card lets the page scroll under the finger. */
    still:Boolean=false,
    /** Roughly where the door is, for someone who may not know the exact place yet. */
    area:List<Double>?=null){
    val context=LocalContext.current
    val (view,map)=streets(!still)
    var size by remember { mutableStateOf(IntSize.Zero) }
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(map){ map?.addOnCameraMoveStartedListener { why-> if(why==MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) following=false } }
    val ink=palette.ink.toArgb();val paper=palette.surface.toArgb()
    val style=styled(map,walks){ dress(context,ink,paper,walks) }

    // The rider glides for about the gap between two positions, so they keep moving until the next one.
    val place=if(step!=null && path.isNotEmpty()) path.at(step) else rider
    var puck by remember { mutableStateOf(place) }
    var done by remember { mutableStateOf(step) }
    LaunchedEffect(place){
        val old=puck;val was=done
        if(old==null || place==null){ puck=place;done=step }
        else animate(0f,1f,animationSpec=tween(5000,easing=LinearEasing)){ t,_->
            done=if(was!=null && step!=null) was+(step-was)*t else step
            puck=done?.let { path.at(it) }?:mix(old,place,t.toDouble())
        }
    }
    val drawn=remember(path){ Animatable(0f) }
    LaunchedEffect(style,path){ if(style!=null) drawn.animateTo(1f,tween(700,200,FastOutSlowInEasing)) }
    LaunchedEffect(style,from,to,path,going){
        val s=style?:return@LaunchedEffect
        s.draw("shop",listOfNotNull(from));s.draw("home",listOfNotNull(to))
        snapshotFlow { Triple(puck,done,drawn.value) }.collect { (at,passed,part)->
            s.draw("rider",listOfNotNull(at))
            if(path.isEmpty()) return@collect listOf("passed","road","arc").forEach { s.draw(it,emptyList()) }
            val here=if(going) passed?:0.0 else 0.0
            val end=path.lastIndex*part.toDouble()
            s.draw("passed",path.part(0.0,minOf(here,end)))
            s.draw(if(road) "road" else "arc",path.part(here,end))
        }
    }

    LaunchedEffect(style,area){
        style?.getSourceAs<GeoJsonSource>("area")?.setGeoJson(FeatureCollection.fromFeatures(
            listOfNotNull(area?.let { Feature.fromGeometry(Polygon.fromLngLats(listOf(ring(it).map { p-> p.point }))) })))
    }

    // Keeps the next leg in view until someone moves the map, and again once they ask for it.
    val leg=if(going && place!=null && to!=null) listOf(place,to) else if(place!=null && from!=null) listOf(place,from) else listOfNotNull(from,to,place)+path
    val seen=leg+area?.let(::ring).orEmpty()
    var framed by remember { mutableStateOf(false) }
    // Somewhere new to go is worth moving the map for.
    LaunchedEffect(from,to,going,area){ following=true }
    val density=LocalDensity.current
    val way=LocalLayoutDirection.current
    LaunchedEffect(map,seen,size,following,inset){
        val m=map?:return@LaunchedEffect
        if(seen.isEmpty() || size==IntSize.Zero || !following) return@LaunchedEffect
        // A little around each place, so one place alone still shows its streets.
        val around=LatLngBounds.Builder().includes(seen.flatMap { (y,x)-> listOf(LatLng(y-.0012,x-.0012),LatLng(y+.0012,x+.0012)) }).build()
        fun px(d:Dp)=with(density){ d.roundToPx() }
        val edge=if(still) 28.dp else 44.dp
        // Stays as it was while the keyboard leaves no room for it.
        if(size.height-px(inset.calculateTopPadding()+inset.calculateBottomPadding()+edge*2)<px(72.dp)) return@LaunchedEffect
        val frame=CameraUpdateFactory.newLatLngBounds(around,px(inset.calculateLeftPadding(way)+edge),px(inset.calculateTopPadding()+edge),
            px(inset.calculateRightPadding(way)+edge),px(inset.calculateBottomPadding()+edge))
        if(framed) m.easeCamera(frame,900) else m.moveCamera(frame)
        framed=true
    }
    Box(modifier.background(palette.fill).onSizeChanged { size=it }){
        AndroidView({ view },Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().semantics { contentDescription=(if(from==null && to!=null) "Map of your door" else "Map of this delivery")+
            if(area!=null) ". The shaded circle is the rough area of the door." else "" })
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(inset).padding(12.dp,8.dp),verticalAlignment=Alignment.Bottom){
            Credits(Modifier.weight(1f).wrapContentWidth(Alignment.Start))
            AnimatedVisibility(!following,enter=fadeIn(Motion.fade())+scaleIn(Motion.quick(),.8f),exit=fadeOut(Motion.fade())+scaleOut(Motion.quick(),.8f)){
                Tool(R.drawable.ic_locate,"Show the delivery",floats=true){ following=true }
            }
        }
    }
}
/** The map's view, alive for as long as its screen, and the map once it is ready. */
@Composable private fun streets(moves:Boolean,close:Double=17.0):Pair<MapView,MapLibreMap?>{
    val context=LocalContext.current
    val view=remember {
        MapLibre.getInstance(context)
        // Kuala Lumpur, until there is a place to look at.
        MapView(context,MapLibreMapOptions.createFromAttributes(context).camera(CameraPosition.Builder().target(LatLng(3.145,101.7)).zoom(12.0).build()).textureMode(true).logoEnabled(false).attributionEnabled(false).compassEnabled(false)
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false).scrollGesturesEnabled(moves).zoomGesturesEnabled(moves).doubleTapGesturesEnabled(moves)
            .quickZoomGesturesEnabled(moves).maxZoomPreference(close))
    }
    // Its own words are the map library's, so each map here says what it shows.
    LaunchedEffect(view){ view.importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    val life=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life,view){
        var at=Lifecycle.State.INITIALIZED
        // A new observer is first told every step the screen has already taken.
        val follow=LifecycleEventObserver { _,event->
            when(event){
                Lifecycle.Event.ON_CREATE -> view.onCreate(null)
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                Lifecycle.Event.ON_DESTROY -> view.onDestroy()
                else -> {}
            }
            at=event.targetState
        }
        life.addObserver(follow)
        onDispose {
            life.removeObserver(follow)
            if(at.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if(at.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            if(at.isAtLeast(Lifecycle.State.CREATED)) view.onDestroy()
        }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    DisposableEffect(view){
        var gone=false
        view.getMapAsync { if(!gone) map=it }
        onDispose { gone=true }
    }
    return view to map
}
/** Puts on Foodify's style, and again when the phone turns dark or the key changes. Null until it shows. */
@Composable private fun styled(map:MapLibreMap?,key:Any?=null,dress:Style.()->Unit={}):Style?{
    val context=LocalContext.current
    val dark=isSystemInDarkTheme()
    var style by remember { mutableStateOf<Style?>(null) }
    DisposableEffect(map,dark,key){
        var gone=false
        style=null
        val json=context.assets.open(if(dark) "map_dark.json" else "map_light.json").bufferedReader().use { it.readText() }
        map?.setStyle(Style.Builder().fromJson(json)){ s-> if(!gone){ s.dress();style=s } }
        onDispose { gone=true }
    }
    return style
}
@Composable private fun Credits(modifier:Modifier){
    val links=LocalUriHandler.current
    Text("OpenFreeMap © OpenMapTiles\nData from OpenStreetMap",modifier.clickable(onClickLabel="Map credits"){ links.openUri("https://www.openstreetmap.org/copyright") }
        .background(palette.surface.copy(alpha=.7f),RoundedCornerShape(4.dp)).padding(horizontal=4.dp),
        color=palette.muted,fontSize=10.sp,lineHeight=12.sp)
}

private fun Style.dress(context:Context,ink:Int,paper:Int,walks:Boolean){
    listOf("area","passed","arc","road","shop","home","rider").forEach { addSource(GeoJsonSource(it)) }
    addImage("shop",pin(context,R.drawable.ic_shop,paper,ink,ink,34))
    addImage("home",pin(context,R.drawable.ic_home,ink,paper,paper,34))
    addImage("rider",pin(context,if(walks) R.drawable.ic_walker else R.drawable.ic_rider,Mango.toArgb(),OnMango.toArgb(),Color.WHITE,44))
    fun line(id:String,source:String,color:Int,width:Float,vararg more:PropertyValue<*>)=
        // Under the street names, so they stay readable.
        addLayerBelow(LineLayer(id,source).withProperties(lineColor(color),lineWidth(width),lineCap("round"),lineJoin("round"),*more),"street-name")
    addLayerBelow(FillLayer("area","area").withProperties(fillColor(ink),fillOpacity(.12f)),"street-name")
    line("rim","area",ink,1.5f,lineOpacity(.45f))
    line("passed","passed",ink,5f,lineOpacity(.25f))
    line("edge","road",paper,9f)
    line("road","road",ink,5f)
    // Dots, because this line is not the way to drive.
    line("arc","arc",ink,4f,lineDasharray(arrayOf(0f,2f)))
    listOf("shop","home","rider").forEach { addLayer(SymbolLayer(it,it).withProperties(iconImage(it),iconAllowOverlap(true),iconIgnorePlacement(true))) }
}
private fun pin(context:Context,icon:Int,fill:Int,ink:Int,ring:Int,size:Int):Bitmap{
    val dp=context.resources.displayMetrics.density
    val soft=5*dp
    val wide=size*dp
    val image=Bitmap.createBitmap((wide+2*soft).toInt(),(wide+2*soft).toInt(),Bitmap.Config.ARGB_8888)
    val mid=image.width/2f
    Canvas(image).apply {
        drawCircle(mid,mid,wide/2,Paint(Paint.ANTI_ALIAS_FLAG).apply { color=ring;setShadowLayer(3*dp,0f,1.5f*dp,0x55000000) })
        drawCircle(mid,mid,wide/2-2*dp,Paint(Paint.ANTI_ALIAS_FLAG).apply { color=fill })
        val half=wide*.29f
        context.getDrawable(icon)!!.mutate().apply { setTint(ink);setBounds((mid-half).toInt(),(mid-half).toInt(),(mid+half).toInt(),(mid+half).toInt()) }.draw(this)
    }
    return image
}

/**
 * A map that moves under a pin in its middle, for pointing at a place exactly. It shows [at] until someone moves it.
 * Then it says where the pin is each time it rests, or null while it is too far out to point at one door.
 */
@Composable fun PinMap(at:List<Double>?,modifier:Modifier=Modifier,inset:PaddingValues=PaddingValues(),placed:(List<Double>?)->Unit){
    val (view,map)=streets(true,19.0)
    styled(map)
    var size by remember { mutableStateOf(IntSize.Zero) }
    var moving by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    val tell by rememberUpdatedState(placed)
    LaunchedEffect(map){
        map?.addOnCameraMoveStartedListener { why-> if(why==MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE){ moving=true;touched=true } }
        map?.addOnCameraIdleListener { if(touched){
            moving=false
            val seen=map.cameraPosition
            tell(seen.target?.takeIf { seen.zoom>=15 }?.let { listOf(it.latitude,it.longitude) })
        } }
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(map,at){
        if(map==null) return@LaunchedEffect
        if(at!=null && !touched) CameraUpdateFactory.newLatLngZoom(LatLng(at[0],at[1]),16.5).let { if(shown) map.easeCamera(it,900) else map.moveCamera(it) }
        shown=true
    }
    // For those who can't drag the map.
    fun act(label:String,to:MapLibreMap.()->CameraUpdate)=CustomAccessibilityAction(label){
        touched=true
        map?.run { easeCamera(to(),300) }
        map!=null
    }
    /** Moves the pin by a quarter of what is in view. */
    fun nudge(label:String,x:Int,y:Int)=act(label){ CameraUpdateFactory.newLatLng(projection.fromScreenLocation(PointF(size.width*(.5f+x*.25f),size.height*(.5f+y*.25f)))) }
    val lift by animateDpAsState(if(moving) 10.dp else 0.dp,Motion.quick(),label="lift")
    Box(modifier.background(palette.fill).onSizeChanged { size=it }){
        AndroidView({ view },Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().semantics {
            contentDescription="Map with your pin in the middle"
            customActions=listOf(act("Zoom in"){ CameraUpdateFactory.zoomBy(1.0) },nudge("Move the pin up",0,-1),nudge("Move the pin down",0,1),nudge("Move the pin left",-1,0),nudge("Move the pin right",1,0))
        })
        // The dot stays on the exact spot while the pin lifts off it.
        Box(Modifier.align(Alignment.Center).size(8.dp,4.dp).background(palette.ink.copy(alpha=.4f),CircleShape))
        Column(Modifier.align(Alignment.Center).offset { IntOffset(0,(-28.dp-lift).roundToPx()) },horizontalAlignment=Alignment.CenterHorizontally){
            Surface(Modifier.size(44.dp),CircleShape,palette.ink,palette.surface,shadowElevation=6.dp,border=BorderStroke(2.dp,palette.surface)){ Box(contentAlignment=Alignment.Center){ Glyph(R.drawable.ic_home) } }
            Box(Modifier.size(3.dp,12.dp).background(palette.ink,RoundedCornerShape(bottomStart=2.dp,bottomEnd=2.dp)))
        }
        Credits(Modifier.align(Alignment.BottomStart).padding(inset).padding(12.dp,8.dp))
    }
}

/** A map with a sheet over it. The sheet rises as far as its content needs, up to half the screen, and drags open from there. */
@Composable fun MapSheet(map:@Composable (PaddingValues)->Unit,top:@Composable BoxScope.()->Unit={},controls:(@Composable ColumnScope.()->Unit)?=null,sheet:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().background(palette.surface)){
        BoxWithConstraints(Modifier.weight(1f)){
            val half=maxHeight*.52f
            val density=LocalDensity.current
            var tall by remember { mutableIntStateOf(0) }
            val under=if(controls==null) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
            val peek by animateDpAsState(if(tall==0) half else minOf(half,with(density){ tall.toDp() }+HANDLE+under),Motion.move(),label="peek")
            val state=rememberBottomSheetScaffoldState()
            val scroll=rememberScrollState()
            BottomSheetScaffold({
                // Always a touch taller than its resting height. At the same height the sheet counts as open, and the next content would cover the map.
                Column(Modifier.fillMaxWidth().heightIn(min=(peek-HANDLE+1.dp).coerceAtLeast(0.dp)).verticalScroll(scroll)){
                    Column(Modifier.onSizeChanged { tall=it.height }.padding(16.dp,0.dp,16.dp,16.dp),verticalArrangement=Arrangement.spacedBy(16.dp),content=sheet)
                    Spacer(Modifier.height(under))
                }
            },Modifier.fillMaxSize(),state,peek,sheetShape=RoundedCornerShape(24.dp,24.dp),containerColor=palette.surface,sheetContainerColor=palette.low,sheetContentColor=palette.ink,
                sheetTonalElevation=0.dp,sheetShadowElevation=12.dp,sheetDragHandle={
                    Box(Modifier.fillMaxWidth().height(HANDLE),Alignment.Center){ Box(Modifier.size(36.dp,4.dp).background(palette.muted.copy(alpha=.5f),RoundedCornerShape(2.dp))) }
                }){
                // Settles with the sheet, not at every step of its animation.
                map(PaddingValues(top=WindowInsets.statusBars.asPaddingValues().calculateTopPadding()+56.dp,bottom=if(tall==0) half else minOf(half,with(density){ tall.toDp() }+HANDLE+under)))
                Box(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp,8.dp),content=top)
            }
        }
        if(controls!=null) Column(Modifier.background(palette.low).navigationBarsPadding()){ Dock(true,controls) }
    }
}
private val HANDLE=24.dp
