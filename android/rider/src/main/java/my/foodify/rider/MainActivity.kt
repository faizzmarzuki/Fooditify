@file:OptIn(ExperimentalMaterial3Api::class)
package my.foodify.rider

import android.Manifest.permission.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.foodify.core.*
import my.foodify.core.R
import kotlin.math.*

class MainActivity:ComponentActivity(){
    private val m get()=(application as RiderApp).store
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
    var pay by rememberSaveable { mutableStateOf(false) }
    // An order or a delivery always comes first.
    val busy=m.key=="" || m.open.isNotEmpty() || m.trip!=null || m.delivered!=null
    LaunchedEffect(busy){ if(busy) pay=false }
    val screen=when {
        m.key=="" -> "key"
        m.delivered!=null -> "done"
        m.trip!=null -> "map"
        m.shift?.cleared==false && !m.online -> "papers"
        pay && !busy -> "pay"
        else -> "map"
    }
    Surface(Modifier.fillMaxSize()){
        Column(Modifier.imePadding(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("No connection. Trying again…") }
            AnimatedContent(screen,(if(m.offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier).weight(1f),label="screen",
                transitionSpec={ if("pay" in listOf(initialState,targetState)) Motion.drill(targetState=="pay") else Motion.through() }){ s->
                if(s=="map") Work(m){ pay=true }
                else Box(Modifier.fillMaxSize().safeDrawingPadding(),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ when(s){
                    "key" -> SignIn(m)
                    "done" -> { val t=remember { m.delivered };if(t!=null) Delivered(m,t){ m.delivered=null } }
                    "papers" -> Papers(m)
                    else -> Trips(m){ pay=false }
                } } }
            }
        }
    }
}

/** Follows the finger and acts only when dragged to the end. Returns if released early or refused. */
@Composable private fun Slide(label:String,busy:Boolean,act:()->Unit){
    val at=remember { Animatable(0f) }
    val scope=rememberCoroutineScope()
    val touch=LocalHapticFeedback.current
    val ready by rememberUpdatedState(!busy)
    LaunchedEffect(busy){ if(!busy) at.animateTo(0f,Motion.move()) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).clip(Round).background(palette.fill)
        // Stops the drag being taken for Android's back gesture.
        .systemGestureExclusion()
        .clearAndSetSemantics { contentDescription=label;role=Role.Button;if(busy) disabled();onClick { if(ready) act();true } }){
        val far=with(LocalDensity.current){ (maxWidth-64.dp).toPx() }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRoundRect(Mango,size=size.copy(width=at.value.coerceIn(0f,far)+size.height),cornerRadius=CornerRadius(16.dp.toPx()))
        }.draggable(rememberDraggableState { by-> scope.launch { at.snapTo((at.value+by).coerceIn(0f,far)) } },Orientation.Horizontal,
            enabled=!busy,onDragStopped={
                if(at.value>far*.8f){
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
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

@Composable private fun SignIn(m:Store){
    var key by rememberSaveable { mutableStateOf("") }
    Page({
        Problem(m.error)
        Big("Sign in",key.isNotBlank(),m.busy){ m.signIn(key) }
    }){
        Wordmark(Modifier.size(120.dp,46.dp))
        Art(R.drawable.rider_documents,Modifier.fillMaxWidth().height(200.dp))
        Title("Welcome, rider","Paste the rider key your Foodify admin gave you.")
        Entry("Rider key",key,keys=KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}

@Composable private fun Party(m:Store,t:Trip)=Together(m.api,t.id,"rider",t.status,
    listOf(Person("buyer",t.name.ifBlank { "Your customer" },t.phone),Person("staff",m.shop(t.shop).name,t.shopPhone)),t.rated,t.messages)

private val papers=mapOf("ic" to "MyKad","selfie" to "Photo of your face","licence" to "Driving licence","roadtax" to "Road tax","insurance" to "Insurance cover note")
/** Everything a rider or walker must send before going online. */
@Composable private fun Papers(m:Store){
    val me=m.shift?:return
    var phone by rememberSaveable(me.phone){ mutableStateOf(me.phone) }
    var doc by rememberSaveable { mutableStateOf("") }
    // A document that runs out needs its date before it is sent.
    var dated by remember { mutableStateOf<Uri?>(null) }
    val choose=rememberLauncherForActivityResult(PickVisualMedia()){ photo->
        if(photo!=null) if(doc in listOf("licence","roadtax","insurance")) dated=photo else m.paper(doc,photo,null)
    }
    val needed=if(me.kind=="walker") listOf("ic","selfie") else papers.keys.toList()
    Page({
        Problem(m.error)
        if(phone!=me.phone) Big("Save number",busy=m.busy){ m.phone(phone) }
        Plain("Sign out",Modifier.fillMaxWidth(),enabled=!m.busy){ m.signOut() }
    }){
        Title("Get ready to deliver","Foodify checks these before you can go online as a ${me.kind}.")
        Steps(needed.size+1,needed.count { it !in me.missing }+(if(me.phone!="") 1 else 0)-1)
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Section("Phone number")
            Text("Customers and shops can call it during a delivery.",color=palette.muted)
            Entry("Phone number",phone,keys=KeyboardOptions(keyboardType=KeyboardType.Phone)){ phone=it }
        }
        Column {
            Section("Documents",Modifier.padding(bottom=4.dp))
            needed.forEachIndexed { n,d->
                val p=me.papers[d]
                if(n>0) HorizontalDivider()
                // The button drops below when the text is large.
                FlowRow(Modifier.fillMaxWidth().padding(vertical=14.dp),Arrangement.SpaceBetween,Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.padding(end=8.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        Text(papers.getValue(d),style=Type.strong)
                        when {
                            p==null -> Text("Not sent yet",color=palette.muted,style=Type.label)
                            d !in me.missing -> Mark("Approved"+(p.until?.let { " until $it" }?:""),true)
                            p.state=="waiting" -> Mark("Being checked",null)
                            else -> Mark(if(p.state=="ok") "Expired, send a new one" else "Not accepted, send a clearer photo",false)
                        }
                    }
                    if(d in me.missing && p?.state!="waiting") Quiet(if(m.busy && doc==d) "Sending…" else "Add photo",icon=R.drawable.ic_camera,enabled=!m.busy){
                        doc=d;choose.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    }
                }
            }
        }
    }
    dated?.let { photo->
        val day=rememberDatePickerState()
        DatePickerDialog({dated=null},confirmButton={
            Plain("Send",enabled=day.selectedDateMillis!=null){
                m.paper(doc,photo,java.time.Instant.ofEpochMilli(day.selectedDateMillis!!).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString())
                dated=null
            }
        },dismissButton={ Plain("Cancel"){dated=null} }){
            DatePicker(day,title={Text("When does it expire?",Modifier.padding(24.dp,16.dp,24.dp,0.dp))})
        }
    }
}
@Composable private fun Trips(m:Store,back:()->Unit){
    BackHandler(onBack=back)
    LaunchedEffect(Unit){ while(true){ m.count();delay(60000) } }
    Page(back=back){
        Title("Trips and pay","What you earned from deliveries.")
        Takings(m.week?.map { it.copy(total=it.pay) },m.offline,"trip",R.drawable.rider_earnings,"A trip counts once you deliver it.")
        m.week?.takeIf { w-> w.any { it.orders>0 } }?.let { w-> Panel {
            Text("Cash you collected",style=Type.strong)
            Row { Text("Today",Modifier.weight(1f));Text(rm(w.last().total)) }
            Row { Text("This week",Modifier.weight(1f));Text(rm(w.sumOf { it.total })) }
            Text("This is separate from your pay.",color=palette.muted,style=Type.small)
        } }
    }
}

/** What the sheet is about. */
private data class Job(val name:String,val offer:Offer?=null,val trip:Trip?=null)
@Composable private fun Work(m:Store,pay:()->Unit){
    val context=LocalContext.current
    val ask=rememberLauncherForActivityResult(RequestMultiplePermissions()){ m.check() }
    val touch=LocalHapticFeedback.current
    val offer=m.open.firstOrNull()
    LaunchedEffect(offer?.id){ if(offer!=null) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
    // Keeps the last trip while this page fades out after the delivery.
    var last by remember { mutableStateOf(m.trip) }
    m.trip?.let { last=it }
    val t=m.trip?:last.takeIf { m.delivered!=null }
    val job=when {
        t!=null -> Job(if(t.carrying) "deliver" else "collect",trip=t)
        offer!=null -> Job("offer"+offer.id,offer)
        else -> Job(if(m.online) "online" else "offline")
    }
    var code by rememberSaveable(t?.id){ mutableStateOf("") }
    MapSheet({ LiveMap(t?.from?:offer?.from,t?.to,Modifier.fillMaxSize(),m.here,m.shift?.kind=="walker",t?.path.orEmpty(),t?.road==true,going=t?.carrying==true,inset=it) },{
        if(t!=null) Tool(R.drawable.ic_navigate,if(t.carrying) "Directions to the customer" else "Directions to the shop",Modifier.align(Alignment.TopEnd),floats=true){
            val shop=m.shop(t.shop)
            context.go(m,if(t.carrying) t.to?.joinToString(",")?:t.address else "${shop.name}, ${shop.area}") // The pin, not the address, is the door.
        }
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
                j.name=="deliver" -> Slide("Slide when delivered",m.busy){ m.deliver(j.trip!!) }
                j.name=="collect" -> if(j.trip!!.status=="Ready"){
                    Entry("4-digit pickup code",code,Type.title.copy(letterSpacing=8.sp),KeyboardOptions(keyboardType=KeyboardType.NumberPassword)){ code=it.filter(Char::isDigit).take(4) }
                    Big("Collect order",code.length==4,m.busy){ m.collect(j.trip,code) }
                } else Mark("Still cooking. We’ll tell you when it’s packed.",null)
                j.name=="online" -> {
                    if(m.skipped>0) Quiet("Show ${m.skipped} passed "+if(m.skipped==1) "order" else "orders",Modifier.fillMaxWidth()){ m.review() }
                    Quiet("Go offline",Modifier.fillMaxWidth(),enabled=!m.busy){ m.online(false) }
                }
                else -> Slide("Slide to go online",m.busy){
                    val wanted=arrayOf(ACCESS_FINE_LOCATION,ACCESS_COARSE_LOCATION)+
                        if(Build.VERSION.SDK_INT>=33) arrayOf(POST_NOTIFICATIONS) else emptyArray()
                    if(!m.located || !m.notified) ask.launch(wanted)
                    m.online(true)
                }
            }
        } }
    }){
        AnimatedContent(job,contentKey={it.name},label="sheet",transitionSpec={Motion.through()}){ j-> Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
            when {
                j.offer!=null -> OfferSheet(m,j.offer)
                j.name=="collect" -> Collect(m,j.trip!!)
                j.name=="deliver" -> Deliver(m,j.trip!!)
                else -> Waiting(m,j.name=="online",pay)
            }
        } }
    }
}
@Composable private fun Waiting(m:Store,online:Boolean,pay:()->Unit){
    val context=LocalContext.current
    Title(if(online) "Looking for orders" else "Hi, "+m.shift?.name.orEmpty(),when {
        m.working -> "You can use other apps. We’ll alert you to new orders."
        online -> "Keep Foodify open. New orders appear here."
        else -> "Go online when you’re ready to deliver."
    })
    if(online && !(m.located && m.notified)) Panel {
        Mark(if(!m.located) "Location is off" else "Notifications are off",false)
        Text(if(!m.located) "Customers can’t follow their food, and orders stop when you leave Foodify." else "You won’t hear new orders while using other apps.")
        Quiet("Turn on in Settings",Modifier.fillMaxWidth()){
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",context.packageName,null)))
        }
    }
    Column {
        Item(R.drawable.ic_pay,"Trips and pay",tap=pay)
        if(!online){ HorizontalDivider();Item(R.drawable.ic_out,"Sign out"){ if(!m.busy) m.signOut() } }
    }
    Text("Your location is shared while you’re online, even in other apps. The shop sees it once you accept an order, and the customer only while you carry their food.",
        color=palette.muted,style=Type.small)
}
@Composable private fun OfferSheet(m:Store,o:Offer){
    val shop=m.shop(o.shop)
    Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Assertive}){
        Text("New order",style=Type.strong)
        Text(rm(o.pay),style=Type.display)
        Text("You earn"+(o.km?.let { "  ·  $it km to the customer" }?:""),color=palette.muted)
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

@Composable private fun Collect(m:Store,t:Trip){
    val shop=m.shop(t.shop)
    val ready=t.status=="Ready"
    var ask by remember { mutableStateOf(false) }
    Title(if(ready) "Collect from ${shop.name}" else "Head to ${shop.name}",if(ready) "Packed and ready. Ask the shop for the pickup code." else shop.area)
    Party(m,t)
    HorizontalDivider()
    Place(t.photo?:t.shop,number(t),t.summary)
    Column { Text("Then deliver to",color=palette.muted);Text(t.address,style=Type.strong) }
    Item(R.drawable.ic_close,"Hand this order back",danger=true){ if(!m.busy) ask=true }
    if(ask) Confirm("Hand this order back?","Another rider can then take it.","Hand back","Keep order",close={ask=false}){ m.handBack(t) }
}
@Composable private fun Deliver(m:Store,t:Trip){
    Title("Deliver to ${t.name}",t.address)
    if(t.note!="") Text("“${t.note}”",Modifier.fillMaxWidth().background(palette.fill,Soft).padding(12.dp),style=Type.strong)
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("Collect in cash",Modifier.weight(1f))
        Text(rm(t.total),style=Type.title)
    }
    HorizontalDivider()
    Party(m,t)
    HorizontalDivider()
    Place(t.photo?:t.shop,number(t),t.summary)
}
@Composable private fun Delivered(m:Store,t:Trip,next:()->Unit){
    val touch=LocalHapticFeedback.current
    LaunchedEffect(Unit){ touch.performHapticFeedback(HapticFeedbackType.LongPress) }
    Page({ Big("Find the next order",tap=next) }){
        Tick()
        Title("Delivered","Nice work. The customer can no longer see your location.")
        Column {
            Text("You earned",color=palette.muted)
            Text(rm(t.pay),style=Type.display)
        }
        Row { Text("Cash you collected",Modifier.weight(1f));Text(rm(t.total),style=Type.strong) }
        HorizontalDivider()
        Party(m,t)
    }
}
