@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package my.foodify.core

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** Plain neutrals and one accent. Values, contrast and when to use each are in MILESTONE.md. */
class Palette(val ink:Color,val muted:Color,val surface:Color,
    /** Sheets, which lie over a page. */
    val low:Color,
    /** The navigation bar, groups of rows and chips. */
    val fill:Color,
    /** Dialogs, menus and search. Green text is too faint on it in light mode. */
    val high:Color,
    /** Second buttons and the selected tab. Only ink is readable on it. */
    val top:Color,
    val line:Color,val danger:Color,val good:Color)
val Mango=Color(0xFFFFB81C)
/** Text on mango in both themes. White on mango is unreadable. */
val OnMango=Color(0xFF1A1917)
private val Day=Palette(OnMango,Color(0xFF6B6862),Color.White,Color(0xFFFAF9F7),Color(0xFFF5F4F2),Color(0xFFEFEDE9),Color(0xFFE8E5E0),Color(0xFFE6E4E0),Color(0xFFC8321A),Color(0xFF1B7F47))
private val Night=Palette(Color(0xFFF5F4F2),Color(0xFFA8A49C),Color(0xFF141312),Color(0xFF1C1A18),Color(0xFF211F1D),Color(0xFF2B2926),Color(0xFF35322E),Color(0xFF35322E),Color(0xFFFF7A5C),Color(0xFF5CC98A))
val palette:Palette @Composable @ReadOnlyComposable get()=if(isSystemInDarkTheme()) Night else Day

/** Every size of text. */
object Type {
    private fun of(size:Int,line:Int,weight:FontWeight,space:Double=0.0)=TextStyle(fontSize=size.sp,lineHeight=line.sp,fontWeight=weight,letterSpacing=space.sp)
    val display=of(34,40,FontWeight.Bold,-.6)
    val title=of(24,30,FontWeight.Bold,-.3)
    val head=of(18,24,FontWeight.SemiBold,-.1)
    val body=of(16,24,FontWeight.Normal)
    val strong=of(16,24,FontWeight.SemiBold)
    val label=of(14,20,FontWeight.Medium)
    val small=of(13,20,FontWeight.Normal)
}
/** Material's standard springs, which settle without bouncing. Nothing loops, and nothing moves only to decorate. */
object Motion {
    /** Things that change place or size. */
    fun <T> move()=spring<T>(.9f,700f)
    /** Small controls under a finger. */
    fun <T> quick()=spring<T>(.9f,1400f)
    /** Colour and opacity. */
    fun <T> fade()=spring<T>(1f,1600f)
    /** The old content is gone before the new one shows, so the two never blur together. */
    fun through()=fadeIn(tween(210,90,LinearEasing)) togetherWith fadeOut(tween(90,easing=LinearEasing))
    /** Into a detail page from the right, and back out the same way. */
    fun drill(into:Boolean)=(slideInHorizontally(move()){ if(into) it else -it/4 } togetherWith slideOutHorizontally(move()){ if(into) -it/4 else it })
        .apply { targetContentZIndex=if(into) 1f else -1f }
}
/** Cards and photos. */
val Round=RoundedCornerShape(16.dp)
/** Things inside a card, and fields. */
val Soft=RoundedCornerShape(12.dp)

/** Every role Material's own controls may ask for, so none of them brings a size of its own. */
private val type=Typography(
    displayLarge=Type.display,displayMedium=Type.display,displaySmall=Type.display,headlineLarge=Type.display,headlineMedium=Type.title,headlineSmall=Type.title,
    titleLarge=Type.title,titleMedium=Type.head,titleSmall=Type.strong,bodyLarge=Type.body,bodyMedium=Type.body,bodySmall=Type.small,
    labelLarge=Type.strong,labelMedium=Type.label,labelSmall=Type.small,
    displayLargeEmphasized=Type.display,displayMediumEmphasized=Type.display,displaySmallEmphasized=Type.display,headlineLargeEmphasized=Type.display,
    headlineMediumEmphasized=Type.title,headlineSmallEmphasized=Type.title,titleLargeEmphasized=Type.title,titleMediumEmphasized=Type.head,titleSmallEmphasized=Type.strong,
    bodyLargeEmphasized=Type.body,bodyMediumEmphasized=Type.body,bodySmallEmphasized=Type.small,
    labelLargeEmphasized=Type.strong,labelMediumEmphasized=Type.label,labelSmallEmphasized=Type.small)

@Composable fun FoodifyTheme(content:@Composable ()->Unit){
    val p=palette
    val base=if(isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialExpressiveTheme(motionScheme=MotionScheme.standard(),content=content,
        shapes=Shapes(extraSmall=RoundedCornerShape(4.dp),small=RoundedCornerShape(8.dp),medium=Soft,large=Round,extraLarge=RoundedCornerShape(24.dp)),
        typography=type,
        colorScheme=base.copy(
        primary=Mango,onPrimary=OnMango,primaryContainer=Mango,onPrimaryContainer=OnMango,
        secondary=p.ink,onSecondary=p.surface,secondaryContainer=p.top,onSecondaryContainer=p.ink,
        tertiary=p.good,onTertiary=p.surface,tertiaryContainer=p.fill,onTertiaryContainer=p.ink,
        error=p.danger,onError=p.surface,errorContainer=p.fill,onErrorContainer=p.danger,
        background=p.surface,onBackground=p.ink,surface=p.surface,onSurface=p.ink,
        surfaceVariant=p.fill,onSurfaceVariant=p.muted,surfaceTint=p.ink,surfaceBright=p.surface,surfaceDim=p.fill,
        surfaceContainerLowest=p.surface,surfaceContainerLow=p.low,surfaceContainer=p.fill,
        surfaceContainerHigh=p.high,surfaceContainerHighest=p.top,outline=p.muted,outlineVariant=p.line,
        inverseSurface=p.ink,inverseOnSurface=p.surface,inversePrimary=Mango))
}
/** The app's mascot and name. Shop and rider replace core's logo.xml with their own. */
@Composable fun Wordmark(height:Dp,modifier:Modifier=Modifier){
    val logo=painterResource(R.drawable.logo)
    Image(logo,"Foodify",modifier.size(height*(logo.intrinsicSize.width/logo.intrinsicSize.height),height))
}
