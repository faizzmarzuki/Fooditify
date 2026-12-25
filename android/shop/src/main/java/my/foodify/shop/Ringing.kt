@file:OptIn(ExperimentalLayoutApi::class)
package my.foodify.shop

import android.content.Context
import android.media.*
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import my.foodify.core.*
import my.foodify.core.R

/** The seconds a shop has to answer, set by the server, and how many of them are the urgent ones. */
private const val ANSWER=600
private const val LAST=120

/** The new order sound. The alarm channel still sounds when the phone is on silent. */
internal fun bell(context:Context)=MediaPlayer().apply {
    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    context.assets.openFd("ring.wav").use { setDataSource(it.fileDescriptor,it.startOffset,it.length) }
    prepare()
}
/** Rings and buzzes until every new order is answered, and once for a rider who is almost here. Each answer from the server is felt too. */
// shortcut: silent when the app is closed or the phone is locked, needs push notifications before a pilot
@Composable internal fun Ring(m:Store){
    val context=LocalContext.current
    val touch=LocalHapticFeedback.current
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(m.fails){ if(m.error!=null) touch.performHapticFeedback(HapticFeedbackType.Reject) }
    LaunchedEffect(m.moved){ if(m.moved) touch.performHapticFeedback(HapticFeedbackType.Confirm);m.moved=false }
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
        snapshotFlow { m.fresh.isNotEmpty() }.collectLatest { on->
            if(!on) return@collectLatest
            val bell=bell(context)
            try {
                while(true){
                    bell.start()
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    delay(3000)
                }
            } finally { bell.release() }
        }
    } }
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
        snapshotFlow { m.tickets.filter { it.close }.map { it.id+it.riderName } }.collect { near->
            // Not "any", so that every rider here is remembered.
            if(near.count(m.heard::add)==0) return@collect
            RingtoneManager.getRingtone(context,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
            touch.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    } }
}
/** A rider about to walk in for food that is still here. */
internal val Ticket.close get()=near && riderName!=null && (status=="Preparing" || status=="Ready")

@Composable internal fun clockNow()=produceState(System.currentTimeMillis()/1000){ while(true){ delay(1000);value=System.currentTimeMillis()/1000 } }
internal fun wait(s:Long)=s.coerceAtLeast(0).let { "%d:%02d".format(java.util.Locale.US,it/60,it%60) }
private fun spoken(s:Long)=if(s>=LAST) "${s/60} minutes left to answer" else "Less than ${s.coerceAtLeast(0)/60+1} minute${if(s<60) "" else "s"} left to answer"

/** The time left on a ticket. In the last two minutes it says what happens next, on a bar of its own. */
@Composable internal fun Left(left:Long){
    val late=left<LAST
    val ink=if(late) palette.surface else palette.ink
    Row(Modifier.fillMaxWidth().background(if(late) palette.danger else palette.fill,Soft).padding(16.dp,10.dp).clearAndSetSemantics { contentDescription=spoken(left);if(late) liveRegion=LiveRegionMode.Assertive },
        Arrangement.SpaceBetween,Alignment.CenterVertically){
        Column(Modifier.weight(1f).padding(end=12.dp)){
            Text(if(late) "Answer now" else "Answer in",color=ink,style=if(late) Type.head else Type.strong)
            if(late) Text("Or it cancels itself",color=ink)
        }
        Text(wait(left),color=ink,style=Type.display.copy(fontFeatureSettings="tnum"))
    }
}
/** One thing the kitchen has to notice. */
@Composable internal fun News(@DrawableRes icon:Int,text:String,back:Color=palette.fill,front:Color=palette.ink){
    Row(Modifier.fillMaxWidth().background(back,Soft).padding(12.dp).semantics(mergeDescendants=true){ liveRegion=LiveRegionMode.Polite },Arrangement.spacedBy(12.dp),Alignment.CenterVertically){
        Glyph(icon,front)
        Text(text,color=front,style=Type.strong)
    }
}
/** Whether there is cash to take, and who takes it. */
@Composable internal fun Owed(t:Ticket){
    val own=t.pickup || t.status=="On the way" && t.riderName==null
    if(t.owed==0) Mark("Paid online",true,style=Type.strong)
    else if(own && t.status!="Received") News(R.drawable.ic_pay,"Collect ${rm(t.owed)} in cash")
    else Text(if(own) "Collect ${rm(t.owed)} in cash" else "Cash. The rider collects ${rm(t.owed)}.",color=palette.muted)
}
/** What the kitchen needs to know about the door and the rider. */
@Composable internal fun Doing(t:Ticket){
    if(t.leave && t.live) News(R.drawable.ic_home,"Leave at the door")
    when {
        t.problem!=null && t.live -> News(R.drawable.ic_flag,when(t.problem){
            "unreachable"->"The customer isn’t answering the rider. Foodify is helping."
            "breakdown"->"The rider broke down. Foodify is helping."
            "accident"->"The rider had an accident. Foodify is helping."
            else->"The rider needs help. Foodify is on it."
        },palette.danger,palette.surface)
        t.close -> News(if(t.riderKind=="walker") R.drawable.ic_walker else R.drawable.ic_rider,"Rider is almost here",Mango,OnMango)
        t.norider && t.riderName==null -> News(R.drawable.ic_clock,if(t.status=="Ready") "No rider yet. You can deliver it yourself." else "No rider yet. You can deliver it yourself once it’s packed.")
    }
}
/** Orders that ended without the shop, and why. They stay until someone has read them. */
@Composable internal fun Gone(m:Store){
    m.gone.forEach { t-> Row(Modifier.fillMaxWidth().padding(16.dp,4.dp).background(palette.fill,Soft).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically){
        Mark(if(t.reason==null) "The customer cancelled ${t.number}." else if(t.until!=null && t.until<=System.currentTimeMillis()/1000+5) "Nobody answered ${t.number} in time, so it was cancelled. The customer has been told."
            else "Foodify cancelled ${t.number}. ${t.reason}.",false,Modifier.weight(1f).padding(vertical=12.dp).semantics { liveRegion=LiveRegionMode.Polite },Type.strong)
        IconButton({ m.gone=m.gone-t },Modifier.semantics { contentDescription="Close" }){ Glyph(R.drawable.ic_close) }
    } }
}

/** Prep time and the two answers, on the ticket and on the full screen. */
@Composable internal fun Answer(m:Store,t:Ticket,later:(()->Unit)?=null){
    var ask by remember { mutableStateOf(false) }
    var mins by rememberSaveable(t.id){ mutableIntStateOf(m.usual) }
    Text("Minutes until ready",style=Type.strong)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        listOf(10,15,20,30,45).forEach { n-> Box(Modifier.semantics(mergeDescendants=true){ contentDescription="$n minutes" }){ Chip("$n",mins==n,true){mins=n} } }
    }
    Big("Accept, ready in $mins minutes",busy=m.busy){ m.accept(t,mins) }
    // One above the other when the text is large.
    FlowRow(Modifier.fillMaxWidth()){
        Plain("Decline",Modifier.weight(1f),true,!m.busy){ask=true}
        if(later!=null) Plain("See all orders",Modifier.weight(1f),tap=later)
    }
    if(ask) AlertDialog({ask=false},title={Text("Decline ${t.number}?")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("The customer sees the reason you choose.",color=palette.muted)
            reasons.forEach { why-> Quiet(why,Modifier.fillMaxWidth()){ ask=false;m.decline(t,why) } }
        }
    },confirmButton={ Plain("Keep order"){ask=false} })
}
/** A new order takes the whole screen, whatever was open, until it is answered or put on the board. */
@Composable internal fun Ringing(m:Store){
    val now by clockNow()
    fun Ticket.turn()=if((until?:Long.MAX_VALUE)-now<LAST) "$id!" else id
    val t=m.fresh.find { it.turn() !in m.aside }?:return
    fun later(){ m.aside=m.aside+m.fresh.map { it.turn() } }
    Dialog(::later,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){ 
        // This window has its own status bar, whose clock would be white on white.
        val view=LocalView.current
        val dark=isSystemInDarkTheme()
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it,view).apply { isAppearanceLightStatusBars=!dark;isAppearanceLightNavigationBars=!dark } } }
        Surface(Modifier.fillMaxSize()){ key(t.id){
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ Page({
            Problem(m.error)
            Answer(m,t,::later)
        }){
            FlowRow(Modifier.fillMaxWidth(),Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
                Column {
                    Heading("New order")
                    Text(t.number+"  ·  "+(if(t.pickup) "Pickup" else "Delivery")+"  ·  "+t.name,color=palette.muted)
                }
                if(m.fresh.size>1) Text("${m.fresh.size-1} more waiting",style=Type.strong)
            }
            // With large text the ring would push the dishes off the screen.
            t.until?.let { if(LocalDensity.current.fontScale>1.5f) Left(it-now) else Countdown(it-now) }
            HorizontalDivider()
            Food(t)
            Doing(t)
            Owed(t)
        } } }
    } } }
}
/** Empties as the time to answer runs out. */
@Composable private fun Countdown(left:Long){
    val late=left<LAST
    val part by animateFloatAsState((left/ANSWER.toFloat()).coerceIn(0f,1f),tween(1000,easing=LinearEasing),label="left")
    val track=palette.line
    val ink=if(late) palette.danger else palette.ink
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription=spoken(left);if(late) liveRegion=LiveRegionMode.Assertive },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
        Box(Modifier.size(176.dp*LocalDensity.current.fontScale.coerceIn(1f,1.4f)).drawBehind {
            val pen=Stroke(10.dp.toPx(),cap=StrokeCap.Round)
            val box=Size(size.width-pen.width,size.height-pen.width)
            val at=Offset(pen.width/2,pen.width/2)
            drawArc(track,0f,360f,false,at,box,style=pen)
            drawArc(ink,-90f,360*part,false,at,box,style=pen)
        },contentAlignment=Alignment.Center){ Text(wait(left),color=ink,style=Type.display.copy(fontFeatureSettings="tnum"),maxLines=1) }
        Text(if(late) "Answer now, or it cancels itself" else "left to answer",color=if(late) palette.danger else palette.muted,style=if(late) Type.head else Type.body,textAlign=TextAlign.Center)
    }
}
