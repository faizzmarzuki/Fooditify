package my.foodify.rider

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.foodify.core.*
import my.foodify.core.R

/** Today and this week, then every trip with what it paid. */
@Composable fun Pay(m:Store,back:()->Unit,weeks:()->Unit){
    LaunchedEffect(m.asked){ while(true){ m.count();delay(60000) } }
    DisposableEffect(Unit){ onDispose { m.fewer() } }
    val scope=rememberCoroutineScope()
    val days=m.past?.groupBy { it.placed.toLocalDate() }
    val list=rememberLazyListState()
    Column(Modifier.fillMaxSize()){
    Bar("Trips and pay",back,list.canScrollBackward)
        LazyColumn(Modifier.weight(1f),list,contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            item("week"){ Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
                if(m.week==null){
                    if(m.missed){
                        Notice(R.drawable.no_connection,"No connection","Your trips and pay will show when you’re back online.")
                        Quiet("Try again",Modifier.fillMaxWidth()){ scope.launch { m.count() } }
                    } else Loading(5)
                } else {
                    Takings(m.week?.map { it.copy(total=it.pay) },false,"trip",R.drawable.trips_empty,"A trip counts once you deliver it.")
                    m.week?.takeIf { w-> w.any { it.total>0 } }?.let { w-> Panel {
                        Text("Cash you collected",style=Type.strong)
                        Row { Text("Today",Modifier.weight(1f));Money(w.last().total) }
                        Row { Text("This week",Modifier.weight(1f));Money(w.sumOf { it.total }) }
                        Text("This is separate from your pay.",color=palette.muted,style=Type.small)
                    } }
                    Item(R.drawable.ic_paper,"Weekly statements","Your pay, less the cash you kept",tap=weeks)
                    if(m.missed) Mark("No connection. This may be out of date.",false)
                }
            } }
            days?.forEach { (day,trips)->
                item(day.toString()){ Section(named(day,"EEEE, d MMM"),Modifier.padding(top=8.dp)) }
                items(trips,{it.id}){ t-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ Past(m,t) } }
            }
            if(days!=null) item("older"){ Older(m.older,m::more) }
        }
    }
}
@Composable private fun Past(m:Store,t:Trip){
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Photo(t.photo?:t.shop,Modifier.size(56.dp).clip(Soft))
        Column(Modifier.weight(1f)){
            // The amount drops to a second line when the text is large.
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text(m.shop(t.shop).name,Modifier.padding(end=12.dp),style=Type.strong)
                if(t.status=="Completed") Money(t.pay,style=Type.strong)
            }
            Text(listOfNotNull(clock(t.placed.toEpochSecond()),t.km?.let { "$it km" }).joinToString("  ·  "),color=palette.muted,style=Type.label)
            if(t.status!="Completed") Mark("Cancelled",false)
            else Text(if(t.cash==0) "Paid online" else "Collected ${rm(t.cash)} in cash",color=palette.muted,style=Type.label)
        }
    }
}
