package my.foodify.shop

import android.media.AudioManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import my.foodify.core.*
import my.foodify.core.R

/** The Shop tab: what customers see, the money, and this device. */
@Composable internal fun Settings(m:Store,at:LazyListState,open:(String)->Unit){
    val shop=m.shop?:return
    val context=LocalContext.current
    val today=java.time.LocalDate.now()
    var leaving by remember { mutableStateOf(false) }
    var quiet by remember { mutableStateOf(false) }
    val version=remember { context.packageManager.getPackageInfo(context.packageName,0).versionName }
    Column {
    Bar("Your shop",scrolled=at.canScrollBackward)
    LazyColumn(state=at,contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp)){ item { Column {
        Photo(shop.art,Modifier.fillMaxWidth().height(160.dp).clip(Round).clickable(onClickLabel="Change the photo"){ open("cover") }.semantics { contentDescription="Shop photo" })
        Column(Modifier.padding(top=16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Heading(shop.name)
            Text(shop.category+"  ·  "+shop.area,color=palette.muted)
            Doors(shop)
        }
        Pause(m,shop,Modifier.fillMaxWidth().padding(top=12.dp))
        Section("What customers see",Modifier.padding(top=24.dp,bottom=12.dp))
        Group {
            Item(R.drawable.ic_clock,"Opening hours",shop.hours?.let { "Today: "+span(it[today.dayOfWeek.value-1]) }?:"Not set"){ m.hours=shop.hours?:List(7){ listOf("10:00","22:00") };open("hours") }
            Item(R.drawable.ic_call,"Phone number",shop.phone.ifEmpty { "Not set" }){ open("phone") }
            Item(R.drawable.ic_verified,"Halal certificate",when {
                shop.claim?.refused==true -> "Not confirmed"
                shop.claim!=null -> "Being checked"
                shop.halal!=null -> if(shop.halal!!.until<today.toString()) "Expired" else "Until ${shop.halal!!.day}"
                else -> "Not added"
            }){ open("halal") }
            Item(R.drawable.ic_camera,"Shop photo","The big picture on your page"){ open("cover") }
        }
        Section("Money and orders",Modifier.padding(top=24.dp,bottom=12.dp))
        Group {
            Item(R.drawable.ic_chart,"Sales","Today and this week"){ open("sales") }
            Item(R.drawable.ic_history,"Past orders","Finished, declined and cancelled"){ open("past") }
            Item(R.drawable.ic_paper,"Statements","What Foodify owes you, week by week"){ open("statements") }
        }
        Section("This device",Modifier.padding(top=24.dp,bottom=12.dp))
        Group {
            Item(R.drawable.ic_play,"Play the new order sound","Check that you hear it across the kitchen"){
                val audio=context.getSystemService(AudioManager::class.java)
                quiet=audio.getStreamVolume(AudioManager.STREAM_ALARM)*2<audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                // Shows the phone's own volume slider, so it can be turned up right here.
                audio.adjustStreamVolume(AudioManager.STREAM_ALARM,AudioManager.ADJUST_SAME,AudioManager.FLAG_SHOW_UI)
                bell(context).apply { setOnCompletionListener { it.release() };start() }
            }
            Toggle("Keep the screen on",if(m.awake) "New orders only ring while Foodify is open" else "New orders can’t ring once the screen locks",m.awake){ m.awake(it) }
        }
        if(quiet) Mark("The alarm volume is low. Turn it up, then play the sound again.",false,Modifier.padding(16.dp,12.dp))
        Section("Foodify",Modifier.padding(top=24.dp,bottom=12.dp))
        Item(R.drawable.ic_chat,"Help"){ open("help") }
        Spacer(Modifier.height(24.dp))
        Item(R.drawable.ic_out,"Sign out",danger=true){ if(!m.busy) leaving=true }
        Text("Foodify Shop $version",Modifier.padding(top=16.dp),color=palette.muted,style=Type.small)
    } } }
    }
    if(leaving) Confirm("Sign out of this device?","New orders won’t ring here. You need your shop key to sign in again.","Sign out","Stay signed in",close={leaving=false}){ m.signOut() }
}
/** A page opened from the Shop tab. One opened from another page has both names, such as sales.statements, and goes back to it. */
@Composable internal fun ShopPage(m:Store,page:String,open:(String?)->Unit){
    fun leave(){ m.cover=null;m.hours=null;m.fewer();open(page.substringBeforeLast('.',"").ifEmpty { null }) }
    Leave(leave=::leave)
    when(page.substringAfterLast('.')){
        "sales" -> Sales(m,open,::leave)
        "statements" -> Statement(m.api,false,::leave)
        "past" -> Past(m,::leave)
        "cover" -> Cover(m,::leave)
        "phone" -> Phone(m,::leave)
        "hours" -> { val h=m.hours?:remember { m.hours };if(h!=null) Week(m,h,::leave) }
        "help" -> HelpPage(m.api,"shop",::leave)
        else -> Halal(m,::leave)
    }
}
