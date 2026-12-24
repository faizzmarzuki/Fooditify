package my.foodify.rider

import android.Manifest.permission.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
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

private data class Screen(val name:String,val trip:Trip?=null)

@Composable private fun Rider(m:Store){
    val context=LocalContext.current
    // Android only lets this service start while the app is on screen.
    LaunchedEffect(m.visible,m.working){ if(m.visible && m.working) context.startForegroundService(Intent(context,ShiftService::class.java)) }
    val view=LocalView.current
    // Without a location offers only arrive while the app is open, so the screen stays on.
    val awake=m.online && !m.located
    DisposableEffect(awake){ view.keepScreenOn=awake;onDispose { view.keepScreenOn=false } }
    val ask=rememberLauncherForActivityResult(RequestMultiplePermissions()){ m.check() }
    val trip=m.trip
    val screen=when {
        m.key=="" -> Screen("key")
        m.delivered!=null -> Screen("done",m.delivered)
        trip!=null -> Screen(if(trip.carrying) "deliver" else "collect",trip)
        else -> Screen("home")
    }
    Surface(Modifier.fillMaxSize()){
        Column(Modifier.safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Text("No connection. Trying again…",Modifier.fillMaxWidth().background(palette.cream).padding(12.dp)
                .semantics { liveRegion=LiveRegionMode.Polite },color=palette.sambal,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            AnimatedContent(screen,Modifier.weight(1f).widthIn(max=650.dp),contentKey={it.name},label="screen",transitionSpec={
                (slideInHorizontally(Motion.settle()){it/3}+fadeIn(Motion.settle())) togetherWith fadeOut(Motion.snap())
            }){ s->
                when(s.name){
                    "key" -> SignIn(m)
                    "done" -> Delivered(s.trip!!){ m.delivered=null }
                    "collect" -> Collect(m,s.trip!!)
                    "deliver" -> Deliver(m,s.trip!!)
                    else -> Home(m){
                        val wanted=arrayOf(ACCESS_FINE_LOCATION,ACCESS_COARSE_LOCATION)+
                            if(Build.VERSION.SDK_INT>=33) arrayOf(POST_NOTIFICATIONS) else emptyArray()
                        if(!m.located || !m.notified) ask.launch(wanted)
                        m.online(true)
                    }
                }
            }
        }
    }
}

/** Scrolls its content above controls that stay within reach of a thumb. */
@Composable private fun Page(controls:@Composable ColumnScope.()->Unit={},content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize()){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
        Column(Modifier.padding(18.dp,0.dp,18.dp,14.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=controls)
    }
}
@Composable private fun Title(title:String,detail:String){
    Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite}){
        Heading(title)
        Text(detail,color=palette.muted,fontSize=17.sp)
    }
}
/** The last failure, next to the control that caused it. It shakes once. */
@Composable private fun Problem(m:Store){
    val msg=m.error?:return
    val x=remember { Animatable(0f) }
    LaunchedEffect(m.fails){
        x.snapTo(0f)
        x.animateTo(0f,keyframes { durationMillis=380;-10f at 60;10f at 140;-7f at 220;5f at 300 })
    }
    Text(msg,Modifier.padding(top=10.dp).graphicsLayer { translationX=x.value.dp.toPx() }.semantics { liveRegion=LiveRegionMode.Assertive },
        color=palette.sambal,fontWeight=FontWeight.Bold)
}
@Composable private fun Big(label:String,enabled:Boolean=true,tap:()->Unit){
    Button(tap,Modifier.fillMaxWidth().heightIn(min=60.dp),enabled){Text(label,fontSize=18.sp,fontWeight=FontWeight.Bold)}
}
@Composable private fun Quiet(label:String,modifier:Modifier=Modifier,tap:()->Unit){
    OutlinedButton(tap,modifier.heightIn(min=52.dp)){Text(label,color=palette.ink,fontSize=16.sp)}
}
@Composable private fun Entry(label:String,value:String,style:TextStyle,keys:KeyboardOptions,change:(String)->Unit){
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},textStyle=style,keyboardOptions=keys,singleLine=true,
        shape=RoundedCornerShape(14.dp),colors=OutlinedTextFieldDefaults.colors(
            focusedLabelColor=palette.ink,focusedBorderColor=palette.ink,cursorColor=palette.ink))
}

/** Follows the finger and acts only when dragged to the end. Springs back if released early or refused. */
@Composable private fun Slide(label:String,busy:Boolean,act:()->Unit){
    val at=remember { Animatable(0f) }
    val scope=rememberCoroutineScope()
    val touch=LocalHapticFeedback.current
    val ready by rememberUpdatedState(!busy)
    LaunchedEffect(busy){ if(!busy) at.animateTo(0f,Motion.pop()) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(76.dp).clip(CircleShape).background(palette.line)
        // Stops the drag being taken for Android's back gesture.
        .systemGestureExclusion()
        .clearAndSetSemantics { contentDescription=label;role=Role.Button;if(busy) disabled();onClick { if(ready) act();true } }){
        val far=with(LocalDensity.current){ (maxWidth-76.dp).toPx() }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRoundRect(Mango,size=size.copy(width=at.value.coerceIn(0f,far)+size.height),
                cornerRadius=androidx.compose.ui.geometry.CornerRadius(size.height/2))
        }.draggable(rememberDraggableState { by-> scope.launch { at.snapTo((at.value+by).coerceIn(0f,far)) } },Orientation.Horizontal,
            enabled=!busy,onDragStopped={
                if(at.value>far*.8f){
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    act()
                    at.animateTo(far,Motion.snap())
                } else at.animateTo(0f,Motion.pop())
            })){
            BasicText(label,Modifier.align(Alignment.Center).padding(start=84.dp,end=20.dp)
                .graphicsLayer { alpha=(1-at.value/far*1.6f).coerceIn(0f,1f) },
                style=TextStyle(palette.ink,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center),maxLines=2,
                autoSize=TextAutoSize.StepBased(minFontSize=12.sp,maxFontSize=18.sp))
            Box(Modifier.offset { IntOffset(at.value.coerceIn(0f,far).roundToInt(),0) }.size(76.dp).padding(7.dp)
                .background(OnMango,CircleShape),contentAlignment=Alignment.Center){
                if(busy) CircularProgressIndicator(Modifier.size(28.dp),Mango,3.dp)
                else Icon(Icons.AutoMirrored.Filled.ArrowForward,null,tint=Mango)
            }
        }
    }
}

@Composable private fun SignIn(m:Store){
    var key by rememberSaveable { mutableStateOf("") }
    Page({
        Problem(m)
        Big(if(m.busy) "Checking…" else "Sign in",key.isNotBlank() && !m.busy){ m.signIn(key) }
    }){
        Wordmark(Modifier.size(150.dp,58.dp))
        Box(Modifier.fillMaxWidth().height(230.dp)){ Drift(R.drawable.rider_documents) }
        Title("Welcome, rider","Paste the rider key your Foodify admin gave you.")
        Entry("Rider key",key,LocalTextStyle.current,KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}

@Composable private fun Home(m:Store,start:()->Unit){
    val online=m.online
    val offer=m.open.firstOrNull()
    val context=LocalContext.current
    val touch=LocalHapticFeedback.current
    LaunchedEffect(offer?.id){ if(offer!=null) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
    Page({
        Problem(m)
        AnimatedContent(offer,contentKey={it?.id},label="offer",transitionSpec={
            (slideInVertically(Motion.settle()){it}+fadeIn(Motion.settle())) togetherWith (slideOutVertically(Motion.settle()){it}+fadeOut(Motion.snap()))
        }){ o->
            when {
                o!=null -> OfferCard(m,o)
                online -> Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                    if(m.skipped>0) Quiet("Show ${m.skipped} passed "+if(m.skipped==1) "order" else "orders",Modifier.fillMaxWidth()){ m.review() }
                    Quiet("Go offline",Modifier.fillMaxWidth()){ m.online(false) }
                }
                else -> Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Slide("Slide to go online",m.busy,start)
                    TextButton({m.signOut()},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Sign out",color=palette.muted)}
                }
            }
        }
    }){
        Row(verticalAlignment=Alignment.CenterVertically){
            Wordmark(Modifier.size(120.dp,46.dp))
            Spacer(Modifier.weight(1f))
            Text(if(online) "● Online" else "○ Offline",color=if(online) palette.pandan else palette.muted,fontWeight=FontWeight.Bold)
        }
        Title(when { offer!=null -> "New order"
            online -> "Looking for orders"
            else -> "Hi, "+m.shift?.name.orEmpty() },
            when { offer!=null -> "First rider to accept gets it."
            m.working -> "You can use other apps. We’ll alert you to new orders."
            online -> "Keep Foodify open. New orders appear here."
            else -> "Go online when you’re ready to deliver." })
        Box(Modifier.fillMaxWidth().height(if(offer!=null) 170.dp else 270.dp),contentAlignment=Alignment.Center){
            if(online) Radar()
            Drift(R.drawable.rider_waiting)
        }
        if(online && !(m.located && m.notified)) Panel {
            Text(if(!m.located) "Location is off. Customers can’t follow their food, and orders stop when you leave Foodify."
                else "Notifications are off, so you won’t hear new orders while using other apps.")
            Quiet("Turn on in Settings"){
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",context.packageName,null)))
            }
        } else Text("Your location is shared while you’re online, even in other apps. A customer sees it only while you carry their food.",
            color=palette.muted,fontSize=14.sp)
    }
}
/** Rings spreading from the rider while waiting. */
@Composable private fun Radar(){
    val t=loop(3600)
    val ring=palette.pandan
    Canvas(Modifier.fillMaxSize()){
        repeat(3){ k->
            val life=(t.value+k/3f)%1
            drawCircle(ring,size.height*(.2f+life*.42f),alpha=(1-life)*.45f,style=Stroke(3.dp.toPx()))
        }
    }
}
@Composable private fun OfferCard(m:Store,o:Offer){
    val shop=m.shop(o.shop)
    Column(Modifier.fillMaxWidth().shadow(10.dp,Round).background(palette.cream,Round).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)){
        Place(o.shop,shop.name,shop.area)
        Text(o.summary)
        Text(if(o.status=="Ready") "Packed and ready" else "Still cooking",color=palette.pandan,fontWeight=FontWeight.Bold)
        Slide("Slide to accept",m.busy){ m.accept(o) }
        Row {
            TextButton({m.online(false)},Modifier.weight(1f).heightIn(min=48.dp),enabled=!m.busy){
                Text("Go offline",color=palette.muted,fontSize=16.sp)
            }
            TextButton({m.pass(o)},Modifier.weight(1f).heightIn(min=48.dp),enabled=!m.busy){
                Text(if(m.open.size>1) "Pass · ${m.open.size-1} more" else "Pass",color=palette.ink,fontSize=16.sp)
            }
        }
    }
}
@Composable private fun Place(photo:String,name:String,detail:String){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Photo(photo,Modifier.size(72.dp,64.dp).clip(RoundedCornerShape(15.dp)))
        Column {
            Text(name,fontSize=19.sp,fontWeight=FontWeight.Bold)
            Text(detail,color=palette.muted)
        }
    }
}
@Composable private fun Scene(content:@Composable ()->Unit){ Box(Modifier.fillMaxWidth().height(220.dp)){ content() } }
private fun number(t:Trip)="Order #"+t.id.take(8)
// shortcut: hands over to the phone's own map app, embed a map once there is a maps key and shop addresses
private fun Context.go(m:Store,action:String,to:String){
    runCatching { startActivity(Intent(action,Uri.parse(to))) }
        .onFailure { m.error=if(action==Intent.ACTION_DIAL) "This device can’t make calls." else "No map app is installed." }
}

@Composable private fun Collect(m:Store,t:Trip){
    val shop=m.shop(t.shop)
    val ready=t.status=="Ready"
    val context=LocalContext.current
    var code by rememberSaveable(t.id){ mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    Page({
        Problem(m)
        if(ready) Big(if(m.busy) "Checking…" else "Collect order",code.length==4 && !m.busy){ m.collect(t,code) }
    }){
        Title(if(ready) "Collect from ${shop.name}" else "Head to ${shop.name}",
            if(ready) "Packed and ready. Ask the shop for the pickup code." else "Still cooking. We’ll tell you when it’s packed.")
        Scene { AnimatedContent(ready,label="scene"){ if(it) Drift(R.drawable.rider_pickup) else Ride() } }
        if(ready) Entry("4-digit pickup code",code,TextStyle(fontSize=30.sp,fontWeight=FontWeight.Bold,letterSpacing=10.sp,textAlign=TextAlign.Center),
            KeyboardOptions(keyboardType=KeyboardType.NumberPassword)){ code=it.filter(Char::isDigit).take(4) }
        Panel {
            Place(t.shop,shop.name,shop.area)
            Text(number(t)+"\n"+t.summary)
            Quiet("Directions to shop",Modifier.fillMaxWidth()){ context.go(m,Intent.ACTION_VIEW,"geo:0,0?q="+Uri.encode("${shop.name}, ${shop.area}")) }
        }
        Panel {
            Text("Then deliver to",color=palette.muted)
            Text(t.address,fontWeight=FontWeight.Bold)
        }
        TextButton({ask=true},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Hand this order back",color=palette.sambal)}
    }
    if(ask) AlertDialog({ask=false},title={Text("Hand this order back?")},text={Text("Another rider can then take it.")},
        confirmButton={TextButton({ask=false;m.handBack(t)}){Text("Hand back",color=palette.sambal)}},
        dismissButton={TextButton({ask=false}){Text("Keep order",color=palette.ink)}})
}
@Composable private fun Deliver(m:Store,t:Trip){
    val context=LocalContext.current
    Page({
        Problem(m)
        Slide("Slide when delivered",m.busy){ m.deliver(t) }
    }){
        Title("Deliver to ${t.name}",t.address)
        Scene { Ride() }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Quiet("Directions",Modifier.weight(1f)){ context.go(m,Intent.ACTION_VIEW,"geo:0,0?q="+Uri.encode(t.address)) }
            Quiet("Call",Modifier.weight(1f)){ context.go(m,Intent.ACTION_DIAL,"tel:"+t.phone) }
        }
        Panel {
            Text("Collect in cash",color=palette.muted)
            Text(rm(t.total),fontSize=32.sp,fontWeight=FontWeight.ExtraBold)
        }
        Panel {
            Text(number(t),fontWeight=FontWeight.Bold)
            Text(t.summary)
            if(t.note!="") Text("Note: "+t.note)
        }
    }
}
@Composable private fun Delivered(t:Trip,next:()->Unit){
    val touch=LocalHapticFeedback.current
    var shown by rememberSaveable { mutableStateOf(false) }
    val cash by animateIntAsState(if(shown) t.total else 0,tween(900,easing=FastOutSlowInEasing),label="cash")
    val scale by animateFloatAsState(if(shown) 1f else .8f,Motion.pop(),label="pop")
    LaunchedEffect(Unit){ if(!shown) touch.performHapticFeedback(HapticFeedbackType.LongPress);shown=true }
    Page({ Big("Find the next order",tap=next) }){
        Title("Delivered","Nice work. The customer can no longer see your location.")
        Box(Modifier.fillMaxWidth().height(270.dp).graphicsLayer { scaleX=scale;scaleY=scale }){ Art(R.drawable.doorstep_handover) }
        Panel {
            Text("Cash you collected",color=palette.muted)
            Text(rm(cash),Modifier.clearAndSetSemantics { contentDescription=rm(t.total) },fontSize=36.sp,fontWeight=FontWeight.ExtraBold)
        }
    }
}
