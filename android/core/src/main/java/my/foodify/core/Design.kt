@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package my.foodify.core

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

/** Brand colors. Values and contrast rules are in MILESTONE.md. */
class Palette(val ink:Color,val muted:Color,val surface:Color,val cream:Color,val line:Color,val sambal:Color,val pandan:Color)
val Mango=Color(0xFFFFB81C)
/** Text on mango in both themes. White on mango is unreadable. */
val OnMango=Color(0xFF2E1F00)
private val Day=Palette(OnMango,Color(0xFF6E5C40),Color.White,Color(0xFFFFF6E0),Color(0xFFEADFC8),Color(0xFFD7371B),Color(0xFF1B7F47))
private val Night=Palette(Color(0xFFFFF3D6),Color(0xFFC9B793),Color(0xFF1D1505),Color(0xFF2C210C),Color(0xFF4A3A1B),Color(0xFFFF7A5C),Color(0xFF5CC98A))
val palette:Palette @Composable @ReadOnlyComposable get()=if(isSystemInDarkTheme()) Night else Day

/** Shared springs, matching Motion in ios/Core. */
object Motion {
    fun <T> snap()=spring<T>(.8f,440f)
    fun <T> settle()=spring<T>(.85f,195f)
    fun <T> pop()=spring<T>(.6f,158f)
}
val Round=RoundedCornerShape(20.dp)

@Composable fun FoodifyTheme(content:@Composable ()->Unit){
    val p=palette
    val base=if(isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialExpressiveTheme(motionScheme=MotionScheme.expressive(),content=content,colorScheme=base.copy(
        primary=Mango,onPrimary=OnMango,primaryContainer=Mango,onPrimaryContainer=OnMango,
        secondary=p.ink,onSecondary=p.surface,secondaryContainer=Mango,onSecondaryContainer=OnMango,
        tertiary=p.pandan,onTertiary=p.surface,tertiaryContainer=p.cream,onTertiaryContainer=p.ink,
        error=p.sambal,onError=p.surface,errorContainer=p.cream,onErrorContainer=p.sambal,
        background=p.surface,onBackground=p.ink,surface=p.surface,onSurface=p.ink,
        surfaceVariant=p.cream,onSurfaceVariant=p.muted,surfaceTint=p.ink,surfaceBright=p.surface,surfaceDim=p.cream,
        surfaceContainerLowest=p.surface,surfaceContainerLow=p.surface,surfaceContainer=p.cream,
        surfaceContainerHigh=p.cream,surfaceContainerHighest=p.line,outline=p.muted,outlineVariant=p.line,
        inverseSurface=p.ink,inverseOnSurface=p.surface,inversePrimary=Mango))
}
@Composable fun Wordmark(modifier:Modifier){
    Image(painterResource(if(isSystemInDarkTheme()) R.drawable.foodify_light else R.drawable.foodify),"Foodify",modifier)
}
@Composable fun Heading(s:String){
    Text(s,fontSize=28.sp,fontWeight=FontWeight.ExtraBold,color=palette.ink,lineHeight=34.sp)
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().animateContentSize(Motion.settle()).background(palette.cream,Round).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}
/** A tap that shrinks its card slightly under the finger. */
@Composable fun Modifier.press(tap:()->Unit):Modifier {
    val touch=remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if(down) .96f else 1f,Motion.snap(),label="press")
    return graphicsLayer { scaleX=scale;scaleY=scale }.clickable(touch,null,onClick=tap)
}
/** Brings a row in after the ones above it, unless it has already been seen. */
@Composable fun Modifier.settle(order:Int,seen:Boolean):Modifier {
    val at=remember { Animatable(if(seen) 1f else 0f) }
    LaunchedEffect(Unit){ delay(order.coerceAtMost(5)*60L);at.animateTo(1f,Motion.settle()) }
    return graphicsLayer { alpha=at.value.coerceIn(0f,1f);translationY=(1-at.value)*28.dp.toPx() }
}
/** Fills an empty or failed screen. */
@Composable fun Notice(@DrawableRes art:Int,title:String,detail:String){
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
        Image(painterResource(art),null,Modifier.widthIn(max=300.dp).fillMaxWidth().aspectRatio(4/3f))
        Text(title,fontSize=20.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        Text(detail,color=palette.muted,textAlign=TextAlign.Center)
    }
}
/** First screen of an app whose own screens are not built yet. */
@Composable fun Welcome(@DrawableRes art:Int,title:String,detail:String){
    val scale=remember { Animatable(.85f) }
    LaunchedEffect(Unit){ scale.animateTo(1f,Motion.pop()) }
    Surface(Modifier.fillMaxSize()){
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterVertically)){
            Wordmark(Modifier.size(150.dp,58.dp))
            Image(painterResource(art),null,Modifier.widthIn(max=420.dp).fillMaxWidth().aspectRatio(4/3f)
                .graphicsLayer { scaleX=scale.value;scaleY=scale.value })
            Heading(title)
            Text(detail,color=palette.muted,textAlign=TextAlign.Center)
        }
    }
}
