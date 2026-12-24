package my.foodify.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File
import java.net.URL
import kotlin.math.*

private val photos=mapOf("burger" to R.drawable.burger,"pizza" to R.drawable.pizza,
    "sushi" to R.drawable.sushi,"curry" to R.drawable.curry,"bowl" to R.drawable.bowl,
    "cake" to R.drawable.cake,"coffee" to R.drawable.coffee,"fries" to R.drawable.fries,
    "salad" to R.drawable.salad,"rice" to R.drawable.rice,"pasta" to R.drawable.pasta,"ramen" to R.drawable.ramen)
private val fetched=object:LruCache<String,Bitmap>(32 shl 20){ override fun sizeOf(key:String,value:Bitmap)=value.byteCount }
/** A photo that ships with the app, or one a shop added, which is kept on the phone after the first look. */
@Composable fun Photo(id:String,modifier:Modifier)=key(id){ Picture(id,modifier) }
@Composable private fun Picture(id:String,modifier:Modifier){
    photos[id]?.let { return Image(painterResource(it),null,modifier,contentScale=ContentScale.Crop) }
    val folder=LocalContext.current.cacheDir
    val photo by produceState(fetched[id],id){
        while(value==null){
            value=withContext(Dispatchers.IO){ runCatching { fetch(folder,id) }.getOrNull() }?.also { fetched.put(id,it) }
            if(value==null) delay(5000)
        }
    }
    Box(modifier.background(palette.line)){ photo?.let { Image(it.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop) } }
}
private fun fetch(folder:File,id:String):Bitmap?{
    val file=File(folder,"photo-$id")
    if(!file.exists()){
        val c=URL(BASE+"photo/"+id).openConnection().apply { connectTimeout=4000;readTimeout=8000 }
        val part=File.createTempFile("photo",null,folder)
        try { c.getInputStream().use { from-> part.outputStream().use(from::copyTo) };part.renameTo(file) } finally { part.delete() }
    }
    return BitmapFactory.decodeFile(file.path)?:null.also { file.delete() }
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
/** Steam rising from the wok in shop_kitchen, which is drawn on an 800 by 600 page. */
@Composable fun Steam(){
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
