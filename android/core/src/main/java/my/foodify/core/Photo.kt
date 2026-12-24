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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.*
import java.io.File
import java.net.URL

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
    // One that is already here shows at once. One from the network fades in.
    val seen by animateFloatAsState(if(photo!=null) 1f else 0f,Motion.fade(),label="photo")
    Box(modifier.background(palette.line)){ photo?.let { Image(it.asImageBitmap(),null,Modifier.matchParentSize().graphicsLayer { alpha=seen },contentScale=ContentScale.Crop) } }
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
