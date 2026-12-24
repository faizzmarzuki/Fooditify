package my.foodify.core

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** Scrolls its content above controls that stay within reach of a thumb. */
@Composable fun Page(controls:@Composable ColumnScope.()->Unit={},content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize()){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
        Column(Modifier.padding(18.dp,0.dp,18.dp,14.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=controls)
    }
}
@Composable fun Title(title:String,detail:String){
    Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite}){
        Heading(title)
        Text(detail,color=palette.muted,fontSize=17.sp)
    }
}
/** The last failure, next to the control that caused it. It shakes once. */
@Composable fun Problem(error:String?,fails:Int){
    val msg=error?:return
    val x=remember { Animatable(0f) }
    LaunchedEffect(fails){
        x.snapTo(0f)
        x.animateTo(0f,keyframes { durationMillis=380;-10f at 60;10f at 140;-7f at 220;5f at 300 })
    }
    Text(msg,Modifier.padding(top=10.dp).graphicsLayer { translationX=x.value.dp.toPx() }.semantics { liveRegion=LiveRegionMode.Assertive },
        color=palette.sambal,fontWeight=FontWeight.Bold)
}
@Composable fun Big(label:String,enabled:Boolean=true,tap:()->Unit){
    Button(tap,Modifier.fillMaxWidth().heightIn(min=60.dp),enabled){Text(label,fontSize=18.sp,fontWeight=FontWeight.Bold)}
}
/** Today and this week so far, from Monday. Null until the first answer. */
@Composable fun Takings(week:List<DayTotal>?,offline:Boolean,unit:String,art:Int,hint:String){
    fun count(n:Int)=if(n==1) "1 $unit" else "$n ${unit}s"
    if(week==null){
        if(offline) Notice(R.drawable.no_connection,"No connection","Your totals will show when you’re back online.")
        else Text("Adding it up…",color=palette.muted)
        return
    }
    Panel { Column(Modifier.semantics(mergeDescendants=true){}){
        Text("Today",fontSize=19.sp,fontWeight=FontWeight.Bold)
        Text(rm(week.last().total),fontSize=40.sp,fontWeight=FontWeight.ExtraBold,lineHeight=46.sp)
        Text(count(week.last().orders),color=palette.muted)
    } }
    if(week.all { it.orders==0 }) return Notice(art,"No ${unit}s yet this week",hint)
    Panel {
        Column(Modifier.semantics(mergeDescendants=true){}){
            Text("This week",fontSize=19.sp,fontWeight=FontWeight.Bold)
            Text(rm(week.sumOf { it.total })+"  ·  "+count(week.sumOf { it.orders }),fontSize=17.sp)
        }
        val most=week.maxOf { it.total }.coerceAtLeast(1)
        week.forEachIndexed { n,d-> Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(6.dp)){
            var grown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit){ grown=true }
            val size by animateFloatAsState(if(grown) d.total.toFloat()/most else 0f,Motion.settle(),label="day")
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text(if(n==week.lastIndex) days[n]+", today" else days[n],Modifier.padding(end=12.dp),fontWeight=if(n==week.lastIndex) FontWeight.Bold else null)
                Text(if(d.orders==0) "No ${unit}s" else rm(d.total)+"  ·  "+count(d.orders),color=if(d.orders==0) palette.muted else palette.ink)
            }
            if(d.total>0) Box(Modifier.fillMaxWidth(size.coerceIn(.01f,1f)).height(10.dp).background(Mango,RoundedCornerShape(topEnd=4.dp,bottomEnd=4.dp)))
        } }
    }
}
/** Each day and its times, which drop to a second line when the text is large. */
@Composable fun Daily(hours:List<List<String>?>)=hours.forEachIndexed { n,d->
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},horizontalArrangement=Arrangement.SpaceBetween){
        Text(days[n],Modifier.padding(end=12.dp));Text(span(d),color=if(d==null) palette.muted else palette.ink)
    }
}
@Composable fun Quiet(label:String,modifier:Modifier=Modifier,tap:()->Unit){
    OutlinedButton(tap,modifier.heightIn(min=52.dp)){Text(label,color=palette.ink,fontSize=16.sp)}
}
@Composable fun Entry(label:String,value:String,style:TextStyle,keys:KeyboardOptions,change:(String)->Unit){
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},textStyle=style,keyboardOptions=keys,singleLine=true,
        shape=RoundedCornerShape(14.dp),colors=OutlinedTextFieldDefaults.colors(
            focusedLabelColor=palette.ink,focusedBorderColor=palette.ink,cursorColor=palette.ink))
}
