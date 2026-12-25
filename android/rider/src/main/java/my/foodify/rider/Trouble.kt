package my.foodify.rider

import android.content.*
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.ui.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import my.foodify.core.*
import my.foodify.core.R

/** Something that stops a delivery, and what to do about it first. */
private class Snag(val title:String,@DrawableRes val art:Int,val first:String)
private fun snag(kind:String,walks:Boolean)=when(kind){
    "closed" -> Snag("The shop is closed",R.drawable.shop_closed,"Call them first. Someone may still be inside.")
    "unreachable" -> Snag("I can’t reach the customer",R.drawable.customer_unreachable,"Call and message them, then wait 10 minutes at the door.")
    "breakdown" -> Snag(if(walks) "I can’t go on" else "My bike broke down",R.drawable.rider_breakdown,"Get yourself somewhere safe, away from the traffic.")
    else -> Snag("I had an accident",R.drawable.something_wrong,"Look after yourself first. If anyone is hurt, call 999. The food can wait.")
}
private const val WAIT=600000L

fun people(m:Store,t:Trip)=listOf(Person("buyer",t.name.ifBlank { "Your customer" },t.phone),Person("staff",m.shop(t.shop).name,t.shopPhone))
fun Context.dial(m:Store,number:String){ runCatching { startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:$number"))) }.onFailure { m.error="This device can’t make calls." } }

/** What can go wrong at this point of the delivery. */
@Composable fun Troubles(m:Store,t:Trip,back:()->Unit,open:(String)->Unit)=Page(back=back,title="What happened?"){
    Text("We’ll show you what to do first.",color=palette.muted)
    Group { (if(t.carrying) listOf("unreachable","breakdown","accident") else listOf("closed","breakdown","accident")).forEach { k->
        Item(when(k){ "closed"->R.drawable.ic_shop;"unreachable"->R.drawable.ic_person;"breakdown"->if(m.shift?.walks==true) R.drawable.ic_walker else R.drawable.ic_rider;else->R.drawable.ic_flag },
            snag(k,m.shift?.walks==true).title){ open(k) }
    } }
}
/** First what helps right now, then the button that tells Foodify. */
@Composable fun Trouble(m:Store,t:Trip,kind:String,back:()->Unit,done:()->Unit){
    val context=LocalContext.current
    val s=snag(kind,m.shift?.walks==true)
    var note by rememberSaveable { mutableStateOf("") }
    var chat by rememberSaveable { mutableStateOf(false) }
    val left=if(kind=="unreachable") wait(m.since) else 0L
    fun tell()=m.trouble(t,kind,note,done)
    Page({
        Problem(m.error)
        when {
            kind=="accident" -> {
                Big("Call 999"){ context.dial(m,"999") }
                Quiet("I’m safe, tell Foodify",Modifier.fillMaxWidth(),enabled=!m.busy){ tell() }
            }
            left>0 && m.since==0L -> {
                Big("I’m at the door, start 10 minutes"){ m.arrive() }
                Plain("I already waited",Modifier.fillMaxWidth()){ m.arrive(WAIT) }
            }
            else -> Big(if(t.carrying) "Ask Foodify for help" else "Give this delivery back",left<=0,m.busy){ tell() }
        }
    },back,s.title){
        Art(s.art,Modifier.fillMaxWidth().height(160.dp))
        Text(s.first,style=Type.strong)
        if(left>0 && m.since>0) Column(Modifier.clearAndSetSemantics { contentDescription="Wait ${(left+59999)/60000} more minutes" }){
            Text("Time left to wait",color=palette.muted)
            Text("%d:%02d".format(left/60000,left/1000%60),style=Type.display.copy(fontFeatureSettings="tnum"))
        }
        // The shop before pickup, the customer after it.
        val p=people(m,t)[if(t.carrying) 0 else 1]
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(p.phone!="") Quiet("Call ${p.name}",icon=R.drawable.ic_call){ context.dial(m,p.phone) }
            Quiet(if(p.phone!="") "Message" else "Message ${p.name}",icon=R.drawable.ic_chat){ chat=true }
        }
        Text(when {
            !t.carrying -> "When you confirm, the delivery goes to someone else. Nothing counts against you."
            kind=="unreachable" -> "When you confirm, we tell you what to do with the food. The delivery stays with you until then."
            else -> "When you confirm, help is on the way. The delivery stays with you until we call."
        })
        Entry("What happened? (optional)",note,lines=4){ note=it.take(500) }
    }
    if(chat) Chat(m.api,t.id,"rider",people(m,t)){ chat=false }
}
/** Milliseconds of the ten minutes that are left, counting down once it has started. */
@Composable private fun wait(since:Long):Long{
    val touch=LocalHapticFeedback.current
    fun left()=if(since==0L) WAIT else (since+WAIT-System.currentTimeMillis()).coerceIn(0,WAIT)
    var now by remember(since){ mutableLongStateOf(left()) }
    LaunchedEffect(since){
        if(since==0L || now==0L) return@LaunchedEffect
        while(now>0){ delay(now%1000+1);now=left() }
        touch.performHapticFeedback(HapticFeedbackType.Confirm)
    }
    return now
}
