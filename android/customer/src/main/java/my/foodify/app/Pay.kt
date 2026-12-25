@file:OptIn(ExperimentalMaterial3Api::class)
package my.foodify.app

import android.content.*
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.foodify.core.*
import my.foodify.core.R
import my.foodify.app.R as Own

private val Method.icon get()=when(id){ "cash"->R.drawable.ic_pay;"fpx"->Own.drawable.ic_bank;"wallet"->Own.drawable.ic_wallet;"duitnow"->Own.drawable.ic_qr;else->Own.drawable.ic_card }

/** Opens a payment page over the app, in the browser's own tab. These extras are all that androidx.browser would add. */
internal fun page(context:Context,url:String,bar:Int)=runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).putExtras(Bundle().apply {
        putBinder("android.support.customtabs.extra.SESSION",null)
        putInt("android.support.customtabs.extra.TOOLBAR_COLOR",bar)
    }))
}.isSuccess

/** A setting that is on or off, with the whole row to tap. */
@Composable internal fun Toggle(icon:Int,title:String,detail:String,on:Boolean,change:(Boolean)->Unit){
    val touch=LocalHapticFeedback.current
    Row(Modifier.grouped().toggleable(on,role=Role.Switch){ touch.performHapticFeedback(if(it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff);change(it) }
        .heightIn(min=60.dp).padding(16.dp,10.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
        Glyph(icon)
        Column(Modifier.weight(1f)){ Text(title,style=Type.strong);Text(detail,color=palette.muted,style=Type.label.copy(fontWeight=null)) }
        OnOff(on)
    }
}
/** How this order will be paid, at checkout. */
@Composable internal fun PayWith(m:Store){
    var open by remember { mutableStateOf(false) }
    Section("Pay with",Modifier.padding(top=8.dp))
    val way=m.way
    // Or the keyboard comes back over the main button once the sheet closes.
    val focus=LocalFocusManager.current
    if(way==null) Loading(1) else Group { Item(way.icon,way.name,way.detail.ifEmpty { null },end="Change"){ focus.clearFocus();open=true }
        if(!m.bag.pickup && way.id!="cash") Toggle(Own.drawable.ic_door,"Leave at my door","Your rider takes a photo of it there",m.bag.leave){ m.bag=m.bag.copy(leave=it) } }
    if(open) PaySheet(m,way?.id.orEmpty(),{ open=false }){ m.bag=m.bag.copy(method=it) }
}
@Composable internal fun PaySheet(m:Store,now:String,close:()->Unit,pick:(String)->Unit){
    val scope=rememberCoroutineScope()
    val touch=LocalHapticFeedback.current
    val sheet=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))
    LaunchedEffect(Unit){ m.methods() }
    ModalBottomSheet(close,sheetState=sheet){
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp,0.dp,16.dp,16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Art(R.drawable.payment,Modifier.fillMaxWidth().height(140.dp))
            Heading("Pay with")
            Group(Modifier.selectableGroup()){ m.ways.orEmpty().forEach { w->
                Row(Modifier.grouped().selectable(w.id==now,role=Role.RadioButton){
                    touch.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    pick(w.id)
                    scope.launch { sheet.hide() }.invokeOnCompletion { close() }
                }.heightIn(min=64.dp).padding(16.dp,10.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
                    Glyph(w.icon)
                    Column(Modifier.weight(1f)){ Text(w.name,style=Type.strong);if(w.detail!="") Text(w.detail,color=palette.muted,style=Type.label.copy(fontWeight=null)) }
                    RadioButton(w.id==now,null,colors=RadioButtonDefaults.colors(palette.ink))
                }
            } }
            if(m.fewer){
                Mark("We couldn’t load the other ways to pay.",false)
                Quiet("Try again",Modifier.fillMaxWidth()){ scope.launch { m.methods() } }
            } else Text("You pay on the bank’s or wallet’s own page. Foodify never sees your card number.",color=palette.muted,style=Type.small)
        }
    }
}

/** Seconds until a moment the server gave, counted down while it shows. */
@Composable internal fun left(until:Long):Int{
    fun now()=(until-System.currentTimeMillis()/1000).coerceAtLeast(0).toInt()
    val left by produceState(now(),until){ while(value>0){ delay(1000);value=now() } }
    return left
}
/** Whole minutes until the last one, so it isn't a stopwatch. */
internal fun short(left:Int)=if(left>=60) "${(left+59)/60} min" else "$left s"

/** An order that waits for its money. The shop can't see it yet. */
@Composable internal fun Unpaid(m:Store,o:Order){
    val failed=o.id in m.unpaid
    var other by remember { mutableStateOf(false) }
    var cash by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf(false) }
    val left=o.until?.let { left(it) }
    val name=m.shops.find { it.id==o.shop }?.name?:o.shop
    Page({
        Problem(m.error)
        Big(if(failed) "Try again" else "Continue to payment",left!=0,m.busy,rm(o.total)){ m.pay(o) }
        Quiet("Pay another way",Modifier.fillMaxWidth(),enabled=!m.busy && left!=0){ other=true }
    },{ m.back() }){
        Art(if(failed) R.drawable.payment_failed else R.drawable.payment_waiting,Modifier.fillMaxWidth().height(200.dp))
        if(left==0) Title("Time is up","This order wasn’t paid in time, so it closes by itself. You can order again.")
        else if(failed) Title("Not paid yet","We haven’t received your payment. If you did pay, it shows here within a minute. If you pay twice by mistake, we send the extra back.")
        else Title("Waiting for payment","Your order goes to $name as soon as it’s paid with ${m.named(m.trying(o))}.")
        if(left!=null && left>0) Mark("${short(left)} left to pay",null,style=Type.strong)
        HorizontalDivider()
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Photo(m.shops.find { it.id==o.shop }?.art?:o.shop,Modifier.size(56.dp).clip(Soft))
            Column(Modifier.weight(1f)){ Text(name,style=Type.strong);Text(o.summary,color=palette.muted) }
        }
        Group {
            Item(R.drawable.ic_pay,"Pay cash instead",if(o.pickup) "At the counter" else "To the rider, at your door"){ if(!m.busy) cash=true }
            Item(R.drawable.ic_close,"Cancel order",danger=true){ if(!m.busy) cancel=true }
        }
    }
    if(other) PaySheet(m,m.trying(o),{ other=false }){ m.pay(o,it) }
    if(cash) Confirm("Pay cash instead?","Your order goes to $name now. Have ${rm(o.total)} ready.","Pay cash","Go back",danger=false,close={ cash=false }){ m.pay(o,"cash") }
    if(cancel) Confirm("Cancel this order?","If a payment still arrives, we send it back.","Cancel order","Keep order",close={ cancel=false }){ m.send(o) }
}
