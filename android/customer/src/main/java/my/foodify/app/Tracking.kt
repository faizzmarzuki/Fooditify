package my.foodify.app

import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import my.foodify.core.*
import my.foodify.core.R
import kotlin.math.*

/** One order, live. Every scene follows the status the server reports. */
@Composable internal fun Tracking(m:Store,o:Order,reorder:()->Unit){
    val shop=m.shops.find { it.id==o.shop }
    val name=shop?.name?:o.shop
    val now=o.stages.indexOf(o.status)
    val touch=LocalHapticFeedback.current
    var last by remember { mutableStateOf(o.status) }
    LaunchedEffect(o.status){
        if(o.status!=last) touch.performHapticFeedback(HapticFeedbackType.LongPress)
        last=o.status
    }
    Column(Modifier.widthIn(max=650.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)){
        TextButton({m.go(3)}){Text("‹ Orders",color=palette.ink)}
        AnimatedContent(o,contentKey={it.status},label="status",
            transitionSpec={(fadeIn(Motion.settle())+scaleIn(Motion.settle(),.92f)) togetherWith fadeOut(Motion.snap())}){ shown->
            val (title,detail)=headline(shown,name,shop?.area.orEmpty())
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite}){
                    Heading(title)
                    Text(detail,color=palette.muted)
                }
                Box(Modifier.fillMaxWidth().height(270.dp).padding(top=10.dp),contentAlignment=Alignment.Center){ Scene(shown) }
            }
        }
        if(o.status!="Cancelled"){
            Row(Modifier.clearAndSetSemantics {},horizontalArrangement=Arrangement.spacedBy(4.dp)){
                o.stages.indices.forEach { k->
                    val full by animateFloatAsState(if(k<=now) 1f else 0f,Motion.settle(),label="step")
                    val done=palette.pandan
                    Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(palette.line)
                        .drawBehind { drawRect(done,size=Size(size.width*full.coerceIn(0f,1f),size.height)) })
                }
            }
            Text("Step ${now+1} of ${o.stages.size} · ${o.status}",fontSize=14.sp,color=palette.muted)
        }
        if(o.lat!=null && o.lng!=null){
            val context=LocalContext.current
            // shortcut: opens the phone's own map app, embed a map once there is a Google Maps key
            OutlinedButton({
                val spot="${o.lat},${o.lng}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:$spot?q=$spot(Your+rider)"))) }
                    .onFailure { m.error="No map app is installed." }
            },Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("See rider on a map")}
        }
        Panel {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Photo(o.shop,Modifier.size(68.dp,60.dp).clip(RoundedCornerShape(15.dp)))
                Column {
                    Text(name,fontWeight=FontWeight.Bold)
                    Text("#"+o.id.take(8),fontSize=13.sp)
                }
            }
            o.riderName?.let { Text("Rider: $it") }
            Text(o.summary)
            Text((if(o.pickup) "Pickup" else "Delivery")+" · "+rm(o.total),fontWeight=FontWeight.Bold)
            Actions(m,o,reorder)
        }
    }
}
private fun headline(o:Order,shop:String,area:String)=when(o.status){
    "Received" -> "Order sent" to "Waiting for $shop to accept it."
    "Preparing" -> "Cooking now" to "$shop is making your food."
    "Ready" -> if(o.pickup) "Ready to collect" to "Show order #${o.id.take(8)} at $shop, $area."
        else "Packed and ready" to (o.riderName?.let { "$it is collecting your food." }?:"Waiting for a rider.")
    "On the way" -> "On the way" to "${o.riderName?:shop} is bringing your food."
    "Completed" -> "Enjoy your food" to (if(o.pickup) "Your order was collected." else "Your order was delivered.")
    else -> "Order cancelled" to "There is nothing to pay."
}
/** What the customer can still do with an order. */
@Composable internal fun Actions(m:Store,o:Order,reorder:()->Unit){
    if(o.status=="Received") TextButton({m.send(o)},enabled=!m.busy){Text("Cancel order",color=palette.sambal)}
    if(o.status=="Completed") Row {
        (1..5).forEach { n->
            IconButton({m.send(o,n)},Modifier.semantics { contentDescription="$n stars" },enabled=!m.busy){
                Text(if(n<=o.rating) "★" else "☆",Modifier.clearAndSetSemantics {},color=palette.sambal,fontSize=26.sp)
            }
        }
    }
    if(!o.active || m.tracking==null) OutlinedButton(reorder,enabled=!m.busy){Text("Order again")}
}

@Composable private fun Scene(o:Order){
    when(o.status){
        "Received" -> Drift(R.drawable.shop_open)
        "Preparing" -> Box { Art(R.drawable.shop_kitchen);Steam() }
        "Ready" -> Drift(if(o.pickup) R.drawable.shop_open else R.drawable.rider_pickup)
        "On the way" -> Ride()
        "Completed" -> Art(R.drawable.order_delivered)
        else -> Art(R.drawable.order_cancelled)
    }
}
/** Steam rising from the wok in shop_kitchen, which is drawn on an 800 by 600 page. */
@Composable private fun Steam(){
    val t=loop(2400)
    Canvas(Modifier.fillMaxSize()){
        val unit=min(size.width/800,size.height/600)
        translate((size.width-800*unit)/2,(size.height-600*unit)/2){
            scale(unit,unit,Offset.Zero){
                repeat(4){ k->
                    val life=(t.value+k/4f)%1
                    val x=214+k*20+sin(life*6+k)*7
                    val y=300-life*130
                    val wisp=Path().apply { moveTo(x,y);cubicTo(x-14,y-16,x+14,y-28,x,y-46) }
                    drawPath(wisp,Color.White,alpha=sin(life*PI).toFloat()*.8f,style=Stroke(7f,cap=StrokeCap.Round))
                }
            }
        }
    }
}
