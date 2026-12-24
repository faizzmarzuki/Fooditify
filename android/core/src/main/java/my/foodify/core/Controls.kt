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
