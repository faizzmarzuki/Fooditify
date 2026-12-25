package my.foodify.app

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import my.foodify.core.*
import my.foodify.core.R

/** One order, live. A delivery is a map for as long as there is something to follow. */
@Composable internal fun Tracking(m:Store,o:Order,reorder:()->Unit){
    val touch=LocalHapticFeedback.current
    var last by remember { mutableStateOf(o.status) }
    LaunchedEffect(o.status){
        if(o.status!=last) touch.performHapticFeedback(HapticFeedbackType.LongPress)
        last=o.status
    }
    val back={ m.tracking=null }
    AnimatedContent(o.active && !o.pickup && o.from!=null,label="map",transitionSpec={Motion.through()}){ live->
        if(live) MapSheet({ LiveMap(o.from,o.to,Modifier.fillMaxSize(),o.lat?.let { listOf(it,o.lng!!) },o.riderKind=="walker",o.path,o.road,o.step,o.status=="On the way",it) },
            { Tool(R.drawable.ic_back,"Orders",floats=true,tap=back) }){ Sheet(m,o,reorder) }
        else Box(Modifier.widthIn(max=650.dp).statusBarsPadding().navigationBarsPadding()){ Page(back=back){
            Art(when(o.status){ "Completed"->R.drawable.order_delivered;"Cancelled"->R.drawable.order_cancelled;"Preparing"->R.drawable.shop_kitchen;else->R.drawable.shop_open },
                Modifier.fillMaxWidth().height(200.dp))
            Sheet(m,o,reorder)
        } }
    }
}
@Composable private fun Sheet(m:Store,o:Order,reorder:()->Unit){
    val shop=m.shops.find { it.id==o.shop }
    val name=shop?.name?:o.shop
    AnimatedContent(o,contentKey={it.status},label="status",transitionSpec={Motion.through()}){ shown->
        val (title,detail)=headline(shown,name,shop?.area.orEmpty())
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},verticalArrangement=Arrangement.spacedBy(4.dp)){
            // The time is what people look for, so it is the largest thing on the page.
            if(shown.arrive!=null){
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
    }
    Together(m.api,o.id,"buyer",o.status,listOfNotNull(o.riderName?.let { Person("rider",it,o.riderPhone,o.riderKind=="walker") },Person("staff",name,o.shopPhone)),o.rated,o.messages)
    HorizontalDivider()
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Photo(shop?.art?:o.shop,Modifier.size(56.dp).clip(Soft))
        Column(Modifier.weight(1f)){
            Text("Order #"+o.id.take(8),style=Type.strong)
            Text(o.summary,color=palette.muted)
            Text(o.placed,color=palette.muted,style=Type.small)
        }
    }
    Row { Text(if(o.pickup) "Cash at pickup" else "Cash at the door",Modifier.weight(1f));Text(rm(o.total),style=Type.strong) }
    var ask by remember { mutableStateOf(false) }
    if(o.status=="Received") Item(R.drawable.ic_close,"Cancel order",danger=true){ if(!m.busy) ask=true }
    if(ask && o.status=="Received") Confirm("Cancel this order?","The shop hasn’t accepted it yet, so there is nothing to pay.","Cancel order","Keep order",close={ask=false}){ m.send(o) }
    if(!o.active) Quiet("Order again",Modifier.fillMaxWidth(),enabled=!m.busy,tap=reorder)
}
private fun headline(o:Order,shop:String,area:String)=when(o.status){
    "Received" -> "Order sent" to "Waiting for $shop to accept it."
    "Preparing" -> "Cooking now" to "$shop is making your food."+(o.due?.takeIf { it>System.currentTimeMillis()/1000 }?.let { " Ready around ${clock(it)}." }.orEmpty())
    "Ready" -> if(o.pickup) "Ready to collect" to "Show order #${o.id.take(8)} at $shop, $area."
        else "Packed and ready" to (o.riderName?.let { "$it is collecting your food." }?:"Waiting for a rider.")
    "On the way" -> "On the way" to "${o.riderName?:shop} is bringing your food."
    "Completed" -> "Enjoy your food" to (if(o.pickup) "Your order was collected." else "Your order was delivered.")
    else -> "Order cancelled" to (o.reason?.let { "$shop declined it: $it. " }.orEmpty()+"There is nothing to pay.")
}
