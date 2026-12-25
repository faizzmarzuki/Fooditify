@file:OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
package my.foodify.rider

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import my.foodify.core.*
import my.foodify.core.R
import kotlin.math.*

class MainActivity:ComponentActivity(){
    private val m get()=(application as RiderApp).store
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        setContent { FoodifyTheme { Rider(m) } }
    }
    override fun onStart(){ super.onStart();m.show(true) }
    override fun onStop(){ super.onStop();m.show(false) }
}

/** Everything from waiting to the customer's door shares one map, which stays put while the sheet changes. */
@Composable private fun Rider(m:Store){
    val context=LocalContext.current
    // Android only lets this service start while the app is on screen.
    LaunchedEffect(m.visible,m.working){ if(m.visible && m.working) context.startForegroundService(Intent(context,ShiftService::class.java)) }
    val view=LocalView.current
    // Without a location offers only arrive while the app is open, so the screen stays on.
    val awake=m.online && !m.located
    DisposableEffect(awake){ view.keepScreenOn=awake;onDispose { view.keepScreenOn=false } }
    // The page over the map, such as me/papers. Going back drops its last part.
    var page by rememberSaveable { mutableStateOf("") }
    fun open(to:String){ m.error=null;page=to }
    fun back()=open(page.substringBeforeLast('/',""))
    // An order or a delivery always comes first.
    val first=m.delivered?.id?:m.trip?.id?:m.open.firstOrNull()?.id
    var met by rememberSaveable { mutableStateOf(first) }
    LaunchedEffect(first){ if(first!=met){ met=first;if(first!=null || page.startsWith("trouble")) page="" } }
    LaunchedEffect(m.key){ if(m.key=="") page="" }
    // Keeps the last trip while its pages fade out.
    var trip by remember { mutableStateOf(m.trip) }
    m.trip?.let { trip=it }
    val screen=when {
        m.key=="" -> "welcome"
        m.delivered!=null -> "done"
        page!="" && !(m.trip==null && page.startsWith("trouble")) -> page
        m.trip==null && m.shift?.cleared==false && !m.online -> "papers"
        else -> "map"
    }
    val touch=LocalHapticFeedback.current
    LaunchedEffect(m.error){ if(m.error!=null) touch.performHapticFeedback(HapticFeedbackType.Reject) }
    // The page shrinks a little under the back gesture.
    val slip=remember { Animatable(0f) }
    PredictiveBackHandler(page!=""){ steps->
        try { steps.collect { slip.snapTo(it.progress) };back() }
        finally { withContext(NonCancellable){ slip.animateTo(0f,Motion.quick()) } }
    }
    Surface(Modifier.fillMaxSize()){
        Column(Modifier.imePadding(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("No connection. Trying again…") }
            AnimatedContent(screen,(if(m.offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier).weight(1f)
                .graphicsLayer { val k=slip.value;scaleX=1-k*.1f;scaleY=scaleX;clip=k>0;shape=RoundedCornerShape(24.dp) },label="screen",
                transitionSpec={ val was=depth(initialState);val now=depth(targetState);if(was==now || minOf(was,now)<0) Motion.through() else Motion.drill(now>was) }){ s->
                if(s=="map") Work(m,::open)
                else Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ when(s){
                    "welcome" -> Welcome(m)
                    "done" -> { val t=remember { m.delivered };if(t!=null) Delivered(m,t){ m.delivered=null } }
                    "papers" -> Papers(m){ open("me") }
                    "pay" -> Pay(m,::back){ open("pay/weeks") }
                    "pay/weeks" -> Statement(m.api,true,::back)
                    "me" -> Account(m,::back,::open)
                    "me/papers" -> Papers(m,::back)
                    "me/battery" -> Battery(m,::back)
                    "me/help" -> HelpPage(m.api,"rider",::back)
                    "trouble" -> trip?.let { t-> Troubles(m,t,::back){ open("trouble/$it") } }
                    else -> trip?.let { t-> Trouble(m,t,s.substringAfter('/'),::back){ page="" } }
                } } }
            }
        }
    }
}
/** How far into the app a page is, or below zero when it stands on its own. */
private fun depth(screen:String)=when(screen){ "welcome","done" -> -1;"map","papers" -> 0;else -> 1+screen.count { it=='/' } }

/** Follows the finger and acts only when dragged to the end. Returns if released early or refused. */
@Composable private fun Slide(label:String,busy:Boolean,act:()->Unit){
    val at=remember { Animatable(0f) }
    val scope=rememberCoroutineScope()
    val touch=LocalHapticFeedback.current
    val ready by rememberUpdatedState(!busy)
    LaunchedEffect(busy){ if(!busy) at.animateTo(0f,Motion.move()) }
    // Felt once, where letting go will count.
    var past by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).clip(Round).background(palette.fill)
        // Stops the drag being taken for Android's back gesture.
        .systemGestureExclusion()
        .clearAndSetSemantics { contentDescription=label;role=Role.Button;if(busy) disabled();onClick { if(ready) act();true } }){
        val far=with(LocalDensity.current){ (maxWidth-64.dp).toPx() }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRoundRect(Mango,size=size.copy(width=at.value.coerceIn(0f,far)+size.height),cornerRadius=CornerRadius(16.dp.toPx()))
        }.draggable(rememberDraggableState { by-> 
            scope.launch { at.snapTo((at.value+by).coerceIn(0f,far)) }
            if((at.value>far*.8f)!=past){ past=!past;if(past) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
        },Orientation.Horizontal,
            enabled=!busy,onDragStopped={
                past=false
                if(at.value>far*.8f){
                    act()
                    at.animateTo(far,Motion.quick())
                } else at.animateTo(0f,Motion.move())
            })){
            BasicText(label,Modifier.align(Alignment.Center).padding(horizontal=72.dp).graphicsLayer { alpha=(1-at.value/far*1.6f).coerceIn(0f,1f) },
                style=Type.strong.copy(palette.ink,textAlign=TextAlign.Center),maxLines=2,autoSize=TextAutoSize.StepBased(minFontSize=12.sp,maxFontSize=16.sp))
            Box(Modifier.offset { IntOffset(at.value.coerceIn(0f,far).roundToInt(),0) }.size(64.dp),contentAlignment=Alignment.Center){
                if(busy) CircularProgressIndicator(Modifier.size(24.dp),OnMango,2.5.dp) else Glyph(R.drawable.ic_forward,OnMango)
            }
        }
    }
}

@Composable private fun Party(m:Store,t:Trip)=Together(m.api,t.id,"rider",t.status,people(m,t),t.rated,t.messages,report=false)

/** What the sheet is about. */
private data class Job(val name:String,val offer:Offer?=null,val trip:Trip?=null,val brief:Alert?=null)
@Composable private fun Work(m:Store,open:(String)->Unit){
    val ask=rememberLauncherForActivityResult(RequestMultiplePermissions()){ m.check() }
    val touch=LocalHapticFeedback.current
    val offer=m.open.firstOrNull()
    LaunchedEffect(offer?.id){ if(offer!=null) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
    // Keeps the last trip while this page fades out after the delivery.
    var last by remember { mutableStateOf(m.trip) }
    m.trip?.let { last=it }
    val t=m.trip?:last.takeIf { m.delivered!=null }
    // The server has said yes to an offer or a pickup.
    val stage=t?.let { it.id+it.carrying }
    var felt by rememberSaveable { mutableStateOf(stage) }
    LaunchedEffect(stage){ if(stage!=felt){ felt=stage;if(stage!=null) touch.performHapticFeedback(HapticFeedbackType.Confirm) } }
    val brief=m.brief
    val job=when {
        t!=null -> Job(if(t.carrying) "deliver" else "collect",trip=t)
        brief!=null -> Job("brief",brief=brief)
        offer!=null -> Job("offer"+offer.id,offer)
        else -> Job(if(m.online) "online" else "offline")
    }
    var code by rememberSaveable(t?.id){ mutableStateOf("") }
    val seen=job.offer
    // Before accepting, the map shows only roughly where the door is.
    MapSheet({ LiveMap(t?.from?:seen?.from,t?.to,Modifier.fillMaxSize(),m.here,m.shift?.walks==true,t?.path.orEmpty(),t?.road==true,going=t?.carrying==true,inset=it,area=seen?.area) },{
        Tool(R.drawable.ic_person,"Account",Modifier.align(Alignment.TopStart),floats=true){ open("me") }
    },{
        Problem(m.error)
        AnimatedContent(job,contentKey={it.name+(it.trip?.status=="Ready")},label="controls",transitionSpec={Motion.through()}){ j-> Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            when {
                j.offer!=null -> {
                    Slide("Slide to accept",m.busy){ m.accept(j.offer) }
                    Row {
                        Plain("Go offline",Modifier.weight(1f),enabled=!m.busy){ m.online(false) }
                        Plain(if(m.open.size>1) "Pass · ${m.open.size-1} more" else "Pass",Modifier.weight(1f),enabled=!m.busy){ m.pass(j.offer) }
                    }
                }
                j.brief!=null -> Quiet("OK",Modifier.fillMaxWidth()){ m.brief=null }
                j.name=="deliver" -> Finish(m,j.trip!!)
                j.name=="collect" -> {
                    if(!WindowInsets.isImeVisible) Directions(m,j.trip!!,Modifier.fillMaxWidth()) // Typing needs the room.
                    if(j.trip!!.status=="Ready"){
                        Entry("4-digit pickup code",code,Type.title.copy(letterSpacing=8.sp),KeyboardOptions(keyboardType=KeyboardType.NumberPassword)){ code=it.filter(Char::isDigit).take(4) }
                        Big("Collect order",code.length==4,m.busy){ m.collect(j.trip,code) }
                    } else Mark("Still cooking. We’ll tell you when it’s packed.",null)
                }
                j.name=="online" -> {
                    Quiet("Go offline",Modifier.fillMaxWidth(),enabled=!m.busy){ m.online(false) }
                    // Last, where Pass was, so a second tap on Pass never takes them offline.
                    if(m.skipped>0) Quiet("Show ${m.skipped} passed "+if(m.skipped==1) "order" else "orders",Modifier.fillMaxWidth()){ m.review() }
                }
                else -> Slide("Slide to go online",m.busy){
                    if(!m.located || !m.notified) ask.launch(PLACE+NEWS)
                    m.online(true)
                }
            }
        } }
    }){
        AnimatedContent(job,contentKey={it.name},label="sheet",transitionSpec={Motion.through()}){ j-> Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
            when {
                j.offer!=null -> OfferSheet(m,j.offer)
                j.brief!=null -> Column(Modifier.semantics { liveRegion=LiveRegionMode.Assertive }){ Title(j.brief.title,j.brief.detail) }
                j.name=="collect" -> Collect(m,j.trip!!,open)
                j.name=="deliver" -> Deliver(m,j.trip!!,open)
                else -> Waiting(m,j.name=="online",open)
            }
        } }
    }
}
@Composable private fun Waiting(m:Store,online:Boolean,open:(String)->Unit){
    Title(if(online) "Looking for orders" else "Hi, "+m.shift?.name.orEmpty(),when {
        m.working -> "You can use other apps. We’ll alert you to new orders."
        online -> "Keep Foodify open. New orders appear here."
        else -> "Go online when you’re ready to deliver."
    })
    if(online && (m.lost!=null || !m.notified)) Group { Senses(m,true) }
    Group {
        // Only while a document needs something.
        m.shift?.takeIf { it.missing.isNotEmpty() || it.papers.values.any(Paper::soon) }?.let { Item(R.drawable.ic_paper,"Documents",it.papersNow()){ open("me/papers") } }
        Item(R.drawable.ic_pay,"Trips and pay"){ open("pay") }
    }
    Text("Your location is shared while you’re online, even in other apps. The shop sees it once you accept an order, and the customer only while you carry their food.",
        color=palette.muted,style=Type.small)
}
@Composable private fun OfferSheet(m:Store,o:Offer){
    val shop=m.shop(o.shop)
    Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Assertive},verticalArrangement=Arrangement.spacedBy(12.dp)){
        Column {
            Text("New order. You earn",color=palette.muted)
            Money(o.pay,style=Type.display)
        }
        if(o.away!=null || o.km!=null) FlowRow(horizontalArrangement=Arrangement.spacedBy(24.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            for((far,what) in listOf(o.away to "from you to the shop",o.km to "from the shop to the door")) if(far!=null) Column {
                Text("$far km",style=Type.title)
                Text(what,color=palette.muted,style=Type.label)
            }
        }
        if(o.cash>0) Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){ Glyph(R.drawable.ic_pay);Text("Collect ${rm(o.cash)} in cash",style=Type.strong) }
        else Mark("Paid online",true,style=Type.strong)
    }
    HorizontalDivider()
    Place(o.photo?:o.shop,shop.name,shop.area)
    Mark(if(o.status=="Ready") "Packed and ready" else "Still cooking",if(o.status=="Ready") true else null)
    Text(o.summary,color=palette.muted)
}
@Composable private fun Place(photo:String,name:String,detail:String){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Photo(photo,Modifier.size(56.dp).clip(Soft))
        Column {
            Text(name,style=Type.strong)
            Text(detail,color=palette.muted)
        }
    }
}
private fun number(t:Trip)="Order #"+t.id.take(8)
/** Turn by turn belongs to the phone's own map app. */
private fun Context.go(m:Store,to:String){
    runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(to,",")))) }.onFailure { m.error="No map app is installed." }
}

@Composable private fun Directions(m:Store,t:Trip,modifier:Modifier){
    val context=LocalContext.current
    val shop=m.shop(t.shop)
    Quiet("Directions",modifier.heightIn(min=56.dp),R.drawable.ic_navigate){
        context.go(m,if(t.carrying) t.to?.joinToString(",")?:t.address else "${shop.name}, ${shop.area}") // The pin, not the address, is the door.
    }
}
@Composable private fun Collect(m:Store,t:Trip,open:(String)->Unit){
    val shop=m.shop(t.shop)
    val ready=t.status=="Ready"
    var ask by remember { mutableStateOf(false) }
    Title(if(ready) "Collect from ${shop.name}" else "Head to ${shop.name}",if(ready) "Packed and ready. Ask the shop for the pickup code." else shop.area)
    Party(m,t)
    HorizontalDivider()
    Place(t.photo?:t.shop,number(t),t.summary)
    Column { Text("Then deliver to",color=palette.muted);Text(t.address,style=Type.strong) }
    Group {
        Item(R.drawable.ic_flag,"Problem","Shop closed, breakdown or accident"){ open("trouble") }
        Item(R.drawable.ic_close,"Hand this order back",danger=true){ if(!m.busy) ask=true }
    }
    Report(m.api,t.id,people(m,t))
    if(ask) Confirm("Hand this order back?","Another rider can then take it.","Hand back","Keep order",close={ask=false}){ m.handBack(t) }
}
@Composable private fun Deliver(m:Store,t:Trip,open:(String)->Unit){
    if(t.problem!=null) Panel {
        Mark("Help is on the way",null,Modifier.semantics { liveRegion=LiveRegionMode.Polite },Type.strong)
        Text(if(t.problem=="unreachable") "Foodify will tell you what to do with the food. If the customer answers, deliver as usual." else "Foodify will call you. Keep the food with you if you can.")
    }
    val photo=m.proof
    if(photo!=null) remember(photo){ BitmapFactory.decodeByteArray(photo,0,photo.size)?.asImageBitmap() }
        ?.let { Image(it,"Your photo of the food at the door",Modifier.fillMaxWidth().height(200.dp).clip(Round),contentScale=ContentScale.Crop) }
    Title("Deliver to ${t.name}",t.address)
    if(t.leave) Row(Modifier.fillMaxWidth().background(palette.fill,Soft).padding(12.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically){
        Glyph(R.drawable.ic_home)
        Column { Text("Leave at the door",style=Type.head);Text("Put the food down and take a photo of it.") }
    }
    if(t.note!="") Text("“${t.note}”",Modifier.fillMaxWidth().background(palette.fill,Soft).padding(12.dp),style=Type.strong)
    if(t.cash>0) Column(Modifier.semantics(mergeDescendants=true){}){
        Text("Collect in cash",color=palette.muted)
        Money(t.cash,style=Type.display)
    } else Mark("Paid online",true,style=Type.strong)
    HorizontalDivider()
    Party(m,t)
    Item(R.drawable.ic_flag,"Problem","Can’t reach the customer, breakdown or accident"){ open("trouble") }
    Place(t.photo?:t.shop,number(t),t.summary)
    Report(m.api,t.id,people(m,t))
}
/** The last step at the door. Food left there needs a photo first. */
@Composable private fun Finish(m:Store,t:Trip){
    val snap=camera(m){ m.snap(it) }
    val must=t.leave && m.proof==null
    if(m.unsent){
        Mark(if(m.busy) "Sending…" else "Not sent yet. It’s saved here and goes by itself once you have signal.",null,Modifier.semantics { liveRegion=LiveRegionMode.Polite },Type.strong)
        return Quiet("Try now",Modifier.fillMaxWidth().heightIn(min=56.dp),enabled=!m.busy){ m.deliver(t) }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Directions(m,t,Modifier.weight(1f))
        if(!must) Quiet(if(m.proof==null) "Add a photo" else "Retake",Modifier.weight(1f).heightIn(min=56.dp),R.drawable.ic_camera,!m.busy,snap)
    }
    if(must) Big("Take a photo at the door",busy=m.busy,tap=snap) else Slide("Slide when delivered",m.busy){ m.deliver(t) }
}
@Composable private fun Delivered(m:Store,t:Trip,next:()->Unit){
    val touch=LocalHapticFeedback.current
    LaunchedEffect(Unit){ touch.performHapticFeedback(HapticFeedbackType.Confirm) }
    Page({ Big("Find the next order",tap=next) }){
        Tick()
        Title("Delivered","Nice work. The customer can no longer see your location.")
        Column {
            Text("You earned",color=palette.muted)
            Money(t.pay,style=Type.display)
        }
        if(t.cash>0) Row { Text("Cash you collected",Modifier.weight(1f));Money(t.cash,style=Type.strong) }
        HorizontalDivider()
        Party(m,t)
        Report(m.api,t.id,people(m,t))
    }
}
