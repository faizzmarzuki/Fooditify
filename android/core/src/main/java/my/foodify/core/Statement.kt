package my.foodify.core

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Its Monday to its Sunday: 21 – 27 Dec, or 28 Dec – 3 Jan 2027. */
private val Week.dates:String get(){
    val from=LocalDate.parse(week);val to=from.plusDays(6)
    fun say(d:LocalDate,pattern:String)=d.format(DateTimeFormatter.ofPattern(pattern,Locale.ENGLISH))
    return say(from,if(from.month==to.month) "d" else "d MMM")+" – "+say(to,if(to.year==LocalDate.now().year) "d MMM" else "d MMM yyyy")
}
private fun Week.count(rider:Boolean)=(if(rider) "trip" else "order").let { if(orders==1) "1 $it" else "$orders ${it}s" }

/** What Foodify owes a shop or a rider for each week, or what they owe Foodify. Tap a week for the sum behind it. */
@Composable fun Statement(api:Api,rider:Boolean,back:()->Unit){
    var weeks by remember { mutableStateOf<List<Week>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) } // Empty when there is no connection.
    // This week keeps counting while the page is open.
    LaunchedEffect(Unit){ while(true){
        try { weeks=api.request<List<Week>>("weeks");problem=null;delay(60000) }
        catch(e:CancellationException){ throw e }
        catch(e:Exception){ problem=(e as? Rejected)?.message.orEmpty();delay(5000) }
    } }
    var open by rememberSaveable { mutableStateOf("") }
    fun leave(){ if(open=="") back() else open="" }
    BackHandler(onBack=::leave)
    Whole { AnimatedContent(open,label="week",transitionSpec={Motion.drill(targetState!="")}){ day->
        val all=weeks
        val chosen=all?.find { it.week==day }
        Page(back=::leave,title=chosen?.dates?:"Weekly statements"){
        if(all!=null && chosen!=null){ Sum(chosen,rider,chosen==all.first());return@Page }
        Text(if(rider) "What your trips come to each week, Monday to Sunday." else "What your sales come to each week, Monday to Sunday.",color=palette.muted)
        if(all==null){
            when(val p=problem){
                null -> Loading(5)
                "" -> Notice(R.drawable.no_connection,"No connection","Your statements will show when you’re back online.")
                else -> Notice(R.drawable.something_wrong,"Something went wrong",p)
            }
            return@Page
        }
        val now=all.first()
        Panel(Modifier.clip(Round).clickable(onClickLabel="Show the sum"){ open=now.week }){
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(if(now.due<0) "This week so far, you owe Foodify" else "This week so far",color=palette.muted)
                    Rolling(rm(abs(now.due)),style=Type.display)
                    Text(now.count(rider)+"  ·  "+now.dates,color=palette.muted)
                }
                Glyph(R.drawable.ic_more,palette.muted,20.dp)
            }
            Mark("Still counting until Sunday night",null)
        }
        val past=all.drop(1).filter { it.orders>0 }
        Section("Earlier weeks",Modifier.padding(top=8.dp))
        if(past.isEmpty()) Text(if(rider) "Weeks with trips will show here once they end." else "Weeks with orders will show here once they end.",color=palette.muted)
        else Group { past.forEach { w->
            FlowRow(Modifier.grouped().clickable(role=Role.Button,onClickLabel="Show the sum"){ open=w.week }.heightIn(min=60.dp).padding(16.dp,12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Column(Modifier.padding(end=12.dp)){ Text(w.dates,style=Type.strong);Text(w.count(rider),color=palette.muted,style=Type.small) }
                    Column(horizontalAlignment=Alignment.End){
                        Money(abs(w.due),style=Type.strong)
                        if(w.due<0) Text("You owe Foodify",style=Type.small)
                        Paid(w)
                    }
            }
        } }
    } } }
}
@Composable private fun Paid(w:Week)=if(w.settled) Mark("Paid",true,style=Type.small) else Mark(if(w.due==0) "Nothing to pay" else "Not paid yet",null,style=Type.small)

@Composable private fun Sum(w:Week,rider:Boolean,counting:Boolean){
    Text(w.count(rider)+if(counting) ", still counting until Sunday night" else "",color=palette.muted)
    if(!counting) Paid(w)
    if(rider) Line("Pay for your trips",w.pay,"What each offer said before you took it.")
    else {
        Line("Food sold",w.food,"At the prices on your menu.")
        Line("Commission",-w.commission,"What Foodify keeps from the food.")
        Line("Delivery fees you earned",w.fee,"For orders you brought to the door yourself.")
    }
    Line(if(rider) "Cash you collected" else "Cash you already have",-w.cash,if(rider) "Customers paid you this at the door." else "Customers paid you this directly.")
    HorizontalDivider()
    Line(if(w.due<0) "You owe Foodify" else if(w.settled) "Foodify paid you" else if(counting) "Foodify owes you so far" else "Foodify owes you",abs(w.due),
        if(w.due<0) "You took more in cash than you earned, so the difference goes to Foodify." else null,Type.head)
}
@Composable private fun Line(name:String,sen:Int,why:String?,style:androidx.compose.ui.text.TextStyle=Type.body)=Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){}){
    // The amount drops to a second line when the text is large.
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){ Text(name,Modifier.padding(end=12.dp),style=style);Money(sen,style=style) }
    if(why!=null) Text(why,color=palette.muted,style=Type.small)
}
