package my.foodify.core

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import kotlin.math.*

private val photos=mapOf("burger" to R.drawable.burger,"pizza" to R.drawable.pizza,
    "sushi" to R.drawable.sushi,"curry" to R.drawable.curry,"bowl" to R.drawable.bowl,
    "cake" to R.drawable.cake,"coffee" to R.drawable.coffee,"fries" to R.drawable.fries,
    "salad" to R.drawable.salad,"rice" to R.drawable.rice,"pasta" to R.drawable.pasta,"ramen" to R.drawable.ramen)
@Composable fun Photo(id:String,modifier:Modifier){
    Image(painterResource(photos.getValue(id)),null,modifier,contentScale=ContentScale.Crop)
}
@Composable fun Art(@DrawableRes art:Int,modifier:Modifier=Modifier){
    Image(painterResource(art),null,modifier.fillMaxSize())
}
/** Loops from 0 to 1. The system stops it when animations are turned off. */
@Composable fun loop(ms:Int)=rememberInfiniteTransition(label="loop")
    .animateFloat(0f,1f,infiniteRepeatable(tween(ms,easing=LinearEasing)),label="loop")
fun wave(t:Float)=sin(t*2*PI).toFloat()

@Composable fun Drift(@DrawableRes art:Int){
    val t=loop(3900)
    Art(art,Modifier.graphicsLayer { translationY=wave(t.value)*4.dp.toPx() })
}
/** A scene, not a map: the road passes and the wheels roll at the same speed. */
@Composable fun Ride(){
    // One loop is a whole number of streets, road marks and wheel turns, so it never jumps.
    val t=loop(24000)
    BoxWithConstraints(Modifier.fillMaxSize().clip(Round).background(Color(0xFFFFF6E0))){
        val road=34.dp
        val high=(maxHeight-road)*.8f
        val wide=high*(800/260f)
        val bike=min(210f,maxWidth.value*.55f).dp
        val marks=70.dp
        val far=marks*44
        val unit=bike/340
        repeat((maxWidth/wide).toInt()+2){ k->
            Image(painterResource(R.drawable.ride_street),null,Modifier.align(Alignment.BottomStart)
                .wrapContentSize(Alignment.BottomStart,unbounded=true).size(wide,high)
                .graphicsLayer { translationX=(wide*k-wide*((t.value*2)%1)).toPx();translationY=-road.toPx() },contentScale=ContentScale.FillBounds)
        }
        Canvas(Modifier.fillMaxWidth().height(road).align(Alignment.BottomStart)){
            drawRect(Color(0xFF523700))
            val step=marks.toPx()
            val gone=(far.toPx()*t.value)%step
            repeat((size.width/step).toInt()+2){ k->
                drawRoundRect(Mango,Offset(k*step-gone,20.dp.toPx()),Size(38.dp.toPx(),4.dp.toPx()),CornerRadius(2.dp.toPx()))
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).offset(y=-(road-12.dp)).size(bike,bike*(300/340f))){
            val turns=(far/(unit*33*2*PI.toFloat())).roundToInt()
            listOf(75,261).forEach { x->
                Image(painterResource(R.drawable.ride_wheel),null,Modifier.offset(unit*x,unit*226).size(unit*66)
                    .graphicsLayer { rotationZ=360*turns*t.value })
            }
            Image(painterResource(R.drawable.ride_scooter),null,Modifier.fillMaxSize().graphicsLayer { translationY=wave(t.value*34)*unit.toPx()*2 })
        }
    }
}
