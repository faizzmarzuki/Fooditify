package my.foodify.core

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.math.*

/** One picture from design/illustrations in motion. build.py writes the same file for both apps, ArtMotion.swift plays it on iOS.
 *  It holds still layers inside a tree of named parts. Layers are painted once, after that only the parts move. */
@Serializable internal class ArtScene(val w:Float,val h:Float,val parts:Map<String,ArtPart>,val `in`:List<ArtNode>)
@Serializable internal class ArtPart(val at:List<Float>,val tile:Float,val moves:List<ArtMove>)
/** A part, a clip, a still layer or one shape: whichever keys the file has. */
@Serializable internal class ArtNode(val part:String?=null,val clip:String?=null,val box:List<Float>?=null,val still:List<ArtNode>?=null,
    val `in`:List<ArtNode> =emptyList(),val d:String="",val f:String?=null,val s:String?=null,val w:Float=0f,val o:Float=1f)
@Serializable internal class ArtMove(val of:String,val start:Float,val every:Float,val times:List<Float>,val to:List<Float>,val ease:String){
    /** The change from the still picture at a moment. Before its start a move holds its first value. */
    fun value(clock:Double):Float{
        var t=max(0.0,clock-start)
        if(every>0) t%=every
        val next=times.indexOfFirst { it>t }
        if(next<0) return to.last()
        if(next==0) return to[0]
        val x=((t-times[next-1])/(times[next]-times[next-1])).toFloat()
        return to[next-1]+(to[next]-to[next-1])*when(ease[next]){
            'o'->1-(1-x).pow(3)
            'i'->x*x
            'b'->1+2.7f*(x-1).pow(3)+1.7f*(x-1).pow(2)
            'l'->x
            else->x*x*(3-2*x)
        }
    }
}
private val files=Json { ignoreUnknownKeys=true }

/** The scene painted for one size, in pixels. */
private class ArtStage(private val scene:ArtScene,size:IntSize){
    private class Layer(val image:Bitmap,val x:Float,val y:Float)
    private class Item(val layer:Layer?,val clip:Path?,val part:Int,val tile:Float,val kids:List<Item>)
    private val scale=min(size.width/scene.w,size.height/scene.h)
    private val names=scene.parts.keys.toList()
    private val parts=names.map { scene.parts.getValue(it) }
    private var pose=FloatArray(parts.size*6)
    private var old=FloatArray(parts.size*6)
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val items=scene.`in`.map(::item)
    init { move(0.0) }

    private fun path(d:String)=PathParser().parsePathString(d).toPath().asAndroidPath()
    private fun item(n:ArtNode):Item=Item(n.still?.let { layer(n.box!!,it) },n.clip?.let { path(it).apply { transform(Matrix().apply { setScale(scale,scale) }) } },
        names.indexOf(n.part),(scene.parts[n.part]?.tile ?: 0f)*scale,n.`in`.map(::item))
    /** In whole pixels, so a layer at rest is as sharp as the still picture. */
    private fun layer(box:List<Float>,nodes:List<ArtNode>):Layer{
        val x=floor(box[0]*scale);val y=floor(box[1]*scale)
        val image=Bitmap.createBitmap((ceil((box[0]+box[2])*scale)-x).toInt(),(ceil((box[1]+box[3])*scale)-y).toInt(),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image).apply { translate(-x,-y);scale(scale,scale) }
        val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND }
        fun draw(n:ArtNode){
            if(n.clip!=null){ canvas.save();canvas.clipPath(path(n.clip));n.`in`.forEach(::draw);canvas.restore();return }
            val shape=path(n.d)
            fun ink(color:String,style:Paint.Style){ brush.color=Color.parseColor(color);brush.alpha=(n.o*255).roundToInt();brush.style=style;brush.strokeWidth=n.w;canvas.drawPath(shape,brush) }
            n.f?.let { ink(it,Paint.Style.FILL) }
            n.s?.let { ink(it,Paint.Style.STROKE) }
        }
        nodes.forEach(::draw)
        image.prepareToDraw()
        return Layer(image,x,y)
    }
    /** Says whether anything changed. At rest there is nothing to redraw. */
    fun move(clock:Double):Boolean{
        old=pose.also { pose=old }
        parts.forEachIndexed { i,p->
            val at=i*6
            for(k in 0..5) pose[at+k]=if(k<3) 0f else 1f
            p.moves.forEach { m-> pose[at+when(m.of){ "x"->0;"y"->1;"r"->2;"sx"->3;"sy"->4;else->5 }]+=m.value(clock) }
        }
        return !pose.contentEquals(old)
    }
    /** Passing streets are wider than the picture. Other scenes may drop things in from above it. */
    private val wide=parts.any { it.tile>0 }
    fun draw(canvas:Canvas){
        canvas.save()
        if(wide) canvas.clipRect(0f,0f,scene.w*scale,scene.h*scale)
        items.forEach { draw(it,canvas,1f) }
        canvas.restore()
    }
    private fun draw(item:Item,canvas:Canvas,alpha:Float){
        item.layer?.let { paint.alpha=(alpha*255).roundToInt();canvas.drawBitmap(it.image,it.x,it.y,paint);return }
        var a=alpha
        canvas.save()
        item.clip?.let { canvas.clipPath(it) }
        if(item.part>=0){
            val i=item.part*6;val x=parts[item.part].at[0]*scale;val y=parts[item.part].at[1]*scale
            // shortcut: a part fades layer by layer, so overlaps show through for a moment. Use saveLayer if a long fade needs it.
            a*=pose[i+5].coerceIn(0f,1f)
            canvas.translate(x+pose[i]*scale,y+pose[i+1]*scale);canvas.rotate(pose[i+2])
            canvas.scale(pose[i+3].coerceAtLeast(.001f),pose[i+4].coerceAtLeast(.001f));canvas.translate(-x,-y)
        }
        if(a>0){
            item.kids.forEach { draw(it,canvas,a) }
            if(item.tile>0){ canvas.translate(item.tile,0f);item.kids.forEach { draw(it,canvas,a) } }
        }
        canvas.restore()
    }
}

/** Stands in for the still picture's painter, so the layout is the same. Only the drawing step reads the frame. */
private class ArtPainter(override val intrinsicSize:Size):Painter(){
    var stage by mutableStateOf<ArtStage?>(null)
    var frame by mutableIntStateOf(0)
    override fun DrawScope.onDraw(){ frame;stage?.draw(drawContext.canvas.nativeCanvas) }
}
/** The moving picture, or the still one when animations are off on the phone or there is no motion file. */
@Composable internal fun ArtMotion(@DrawableRes art:Int,modifier:Modifier=Modifier)=key(art){
    val context=LocalContext.current;val density=LocalDensity.current.density
    val name=remember { "art/${context.resources.getResourceEntryName(art).replace('_','-')}.json" }
    var moving by remember { mutableStateOf(if(ValueAnimator.areAnimatorsEnabled()) context.shape(name) else null) }
    val shape=moving
    if(shape==null) Image(painterResource(art),null,modifier) else {
        val painter=remember { ArtPainter(shape*density) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        var seen by remember { mutableStateOf(true) }
        val clock=remember { DoubleArray(1) }
        LaunchedEffect(size){
            if(size.width==0 || size.height==0) return@LaunchedEffect
            val made=withContext(Dispatchers.Default){ runCatching { ArtStage(files.decodeFromString(context.assets.open(name).bufferedReader().use { it.readText() }),size) } }
            made.onSuccess { it.move(clock[0]);painter.stage=it }.onFailure { moving=null }
        }
        // The frame clock stops by itself in the background. This stops it off screen too.
        LaunchedEffect(painter.stage,seen){
            val stage=painter.stage?.takeIf { seen } ?: return@LaunchedEffect
            var last=withFrameNanos { it }
            while(true) withFrameNanos { now->
                clock[0]+=min((now-last)/1e9,.05);last=now // A pause or a slow moment never skips a movement.
                if(stage.move(clock[0])) painter.frame++
            }
        }
        Image(painter,null,modifier.graphicsLayer {}.onSizeChanged { size=it }.onGloballyPositioned { seen=!it.boundsInWindow().isEmpty })
    }
}
/** Width and height open every motion file. Reading only those keeps the drawing itself off the main thread. */
private fun Context.shape(name:String)=try {
    val start=assets.open(name).use { file-> ByteArray(40).let { String(it,0,file.read(it)) } }
    Regex("""\{"w":(\d+),"h":(\d+),""").find(start)?.destructured?.let { (w,h)-> Size(320f,320f*h.toFloat()/w.toFloat()) }
} catch(_:IOException){ null }
