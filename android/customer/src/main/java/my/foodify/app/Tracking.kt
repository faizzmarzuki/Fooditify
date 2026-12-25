package my.foodify.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import my.foodify.core.*
import my.foodify.core.R

/** One order, live. A delivery is a map for as long as there is something to follow. */
@Composable internal fun Tracking(m:Store,o:Order,reorder:()->Unit){
    val touch=LocalHapticFeedback.current
    val context=LocalContext.current
    var last by remember { mutableStateOf(o.status) }
    // Only right after the server says so, while they are looking.
    var arrived by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf(false) }
    LaunchedEffect(o.status){
        if(o.status!=last) touch.performHapticFeedback(if(o.status=="Cancelled") HapticFeedbackType.Reject else HapticFeedbackType.Confirm)
        arrived=last=="Unpaid" && o.paid || arrived && o.status=="Received"
        last=o.status
        if(Build.VERSION.SDK_INT>=33 && !m.local.asked && o.active && o.status!="Unpaid" && !allowed(context)) offer=true
    }
    AnimatedContent(if(o.status=="Unpaid") 0 else if(o.active && !o.pickup && o.from!=null) 1 else 2,label="map",transitionSpec={Motion.through()}){ now->
        if(now==1) Box { MapSheet({ LiveMap(o.from,o.to,Modifier.fillMaxSize(),o.lat?.let { listOf(it,o.lng!!) },o.riderKind=="walker",o.path,o.road,o.step,o.status=="On the way",it) },
            { Tool(R.drawable.ic_back,"Orders",floats=true){ m.back() } },
            // The one thing to do now. Otherwise there is nothing to press but Cancel.
            if(o.problem=="unreachable" && o.riderPhone!="") {{ Big("Call ${o.riderName?:"your rider"}"){ runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+o.riderPhone))) } } }} else null){ Sheet(m,o,arrived) }
            Shade(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),Modifier.align(Alignment.BottomCenter),true,palette.low) }
        else Box(Modifier.widthIn(max=650.dp).navigationBarsPadding()){
            if(now==0) Unpaid(m,o)
            else Page(if(o.active) null else {{ Big("Order again",!m.busy,tap=reorder) }},{ m.back() }){
                Art(when(o.status){ "Completed"->R.drawable.order_delivered;"Cancelled"->R.drawable.order_cancelled;"Preparing"->R.drawable.shop_kitchen;else->R.drawable.shop_open },
                    Modifier.fillMaxWidth().height(200.dp))
                Sheet(m,o,arrived)
            }
        }
    }
    if(offer) OfferNotes(m){ offer=false }
}
@Composable private fun Sheet(m:Store,o:Order,arrived:Boolean){
    val shop=m.shops.find { it.id==o.shop }
    val name=shop?.name?:o.shop
    AnimatedVisibility(arrived,enter=expandVertically(Motion.move())+fadeIn(Motion.fade()),exit=shrinkVertically(Motion.move())+fadeOut(Motion.fade())){
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            Tick()
            Column { Text("Payment received",style=Type.head);Text("${rm(o.total)}, ${m.named(o.method)}",color=palette.muted) }
        }
    }
    if(o.active && o.problem!=null) Row(Modifier.fillMaxWidth().background(palette.fill,Round).padding(16.dp).semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Assertive},horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Glyph(if(o.problem=="unreachable") R.drawable.ic_call else R.drawable.ic_flag,palette.danger)
        Column(Modifier.weight(1f)){
            if(o.problem=="unreachable"){ Text("Your rider can’t reach you",style=Type.strong);Text("Pick up the phone.") }
            else { Text("Your rider needs help",style=Type.strong);Text("Foodify is sorting it out, so your food may be late. Follow it here.") }
        }
    }
    AnimatedContent(o,contentKey={it.status+it.near},label="status",transitionSpec={Motion.through()}){ shown->
        val (title,detail)=headline(shown,name,shop?.area.orEmpty())
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},verticalArrangement=Arrangement.spacedBy(4.dp)){
            // The time is what people look for, so it is the largest thing on the page.
            if(shown.arrive!=null && !shown.near){
                Text(title,style=Type.strong)
                Rolling("About "+clock(shown.arrive!!),style=Type.display)
            } else Text(title,style=Type.title)
            Text(detail,color=palette.muted)
        }
    }
    if(o.active){
        val now=o.stages.indexOf(o.status)
        Column(Modifier.semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(8.dp)){
            Steps(o.stages.size,now)
            Text("Step ${now+1} of ${o.stages.size}",style=Type.small,color=palette.muted)
        }
        if(o.status=="Received") o.until?.let { until-> left(until).let { Mark(if(it>0) "${short(it)} left for $name to answer. After that it cancels by itself." else "$name didn’t answer in time. We’re cancelling it for you.",null) } }
    }
    if(o.proof) Proof(m,o)
    val people=listOfNotNull(o.riderName?.let { Person("rider",it,o.riderPhone,o.riderKind=="walker") },Person("staff",name,o.shopPhone))
    Together(m.api,o.id,"buyer",o.status,people,o.rated,o.messages,report=false)
    HorizontalDivider()
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Photo(shop?.art?:o.shop,Modifier.size(56.dp).clip(Soft))
        Column(Modifier.weight(1f)){
            Text("Order #"+o.id.take(8),style=Type.strong)
            Text(o.summary,color=palette.muted)
            Text(o.placed,color=palette.muted,style=Type.small)
        }
    }
    val done=o.status=="Completed"
    if(o.status!="Cancelled") Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(o.fee!=null && (done || o.paid)){
            Cost("Food",o.food)
            if(!o.pickup) Cost("Delivery",o.fee!!)
            if(o.discount>0) Cost("Discount",-o.discount)
        }
        Cost(if(o.method!="cash") "Paid with ${m.named(o.method)}" else if(done) "Paid in cash" else if(o.pickup) "Cash at pickup" else "Cash at the door",o.total,Type.strong)
        if(o.leave && !done) Mark(if(o.riderName!=null) "${o.riderName} will leave it at your door and take a photo" else "We’ll leave it at your door",null)
    }
    o.refund?.let { r-> Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Cost("Refund",r.sen,Type.strong)
        Mark(if(r.done) "Sent. "+o.wait else "On its way back to you, the same way you paid.",if(r.done) true else null)
    } }
    var ask by remember { mutableStateOf(false) }
    Problem(m.error)
    if(o.status=="Received") Item(R.drawable.ic_close,"Cancel order",danger=true){ if(!m.busy) ask=true }
    if(ask && o.status=="Received") Confirm("Cancel this order?","The shop hasn’t accepted it yet"+(if(o.paid) ". We send ${rm(o.total)} back the way you paid." else ", so there is nothing to pay."),"Cancel order","Keep order",close={ask=false}){ m.send(o) }
    Report(m.api,o.id,people)
}
/** The food where the rider left it. */
@Composable private fun Proof(m:Store,o:Order){
    var photo by remember(o.id){ mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(o.id,again){
        failed=false
        try { photo=m.proof(o)?.asImageBitmap();failed=photo==null } catch(e:CancellationException){ throw e } catch(_:Exception){ failed=true }
    }
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        Section("At your door")
        if(failed){
            Mark("We couldn’t load the photo your rider took.",false)
            Quiet("Try again"){ again++ }
        } else Box(Modifier.fillMaxWidth().aspectRatio(4/3f).clip(Round).background(palette.fill)){
            photo?.let { Image(it,"Your food at the door",Modifier.matchParentSize(),contentScale=ContentScale.Crop) }
        }
    }
}
/** How an order stands, in a few words and a sentence. Also used by notifications. */
internal fun headline(o:Order,shop:String,area:String)=when(o.status){
    "Unpaid" -> "Waiting for payment" to "Your order goes to $shop once it’s paid."
    "Received" -> "Order sent" to "Waiting for $shop to accept it."
    "Preparing" -> "Cooking now" to "$shop is making your food."+(o.due?.takeIf { it>System.currentTimeMillis()/1000 }?.let { " Ready around ${clock(it)}." }.orEmpty())
    "Ready" -> if(o.pickup) "Ready to collect" to "Show order #${o.id.take(8)} at $shop"+(if(area=="") "." else ", $area.")
        else "Packed and ready" to (o.riderName?.let { "$it is collecting your food." }?:"Waiting for a rider.")
    "On the way" -> (o.riderName?:shop).let { who->
        if(o.near) "Your rider is almost there" to (if(o.leave) "$who will leave your food at the door." else if(o.method=="cash") "Meet $who at the door with ${rm(o.total)}." else "Meet $who at the door.")
        else "On the way" to "$who is bringing your food."
    }
    "Completed" -> "Enjoy your food" to (if(o.pickup) "Your order was collected." else if(o.leave) "Your order is at your door." else "Your order was delivered.")
    else -> "Order cancelled" to (o.reason?.let { it.trimEnd('.')+". " }.orEmpty()+
        if(o.refund!=null || o.paid) "Your money goes back the way you paid." else if(o.method=="cash") "There is nothing to pay." else "You weren’t charged.")
}
/** The status in a list, where Unpaid needs saying in words. */
internal val Order.state get()=if(status=="Unpaid") "Waiting for payment" else status
